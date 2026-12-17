#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
材智通 演示/模拟数据生成器 —— 全部通过 REST API 写入(而非直接写库), 以同时验证业务逻辑。

用法:
    python3 deploy/seed/seed.py --base-url https://localhost:8443 --insecure --admin admin --password Admin@123
常用参数:
    --out-count 600      历史领用笔数(约)
    --days 90            历史跨度(天)
    --random-seed 2026   随机种子(相同种子 → 相同数据形态)
    --skip-history       仅生成基础资料与入库
    --output deploy/seed/expected_fund_summary.csv

可重复执行:
    * 用户/类目/材料/供应商/项目/学期 先查询后创建(按 用户名/名称/编码/项目号 判重), 重复执行不会产生重复主数据;
    * 入库、领用、归还、报废属于业务流水, 每次执行都会追加。期望汇总 CSV 只统计 **本次执行** 成功的请求,
      因此在已有流水的库上做对账请用 verify_report.py 的 --from 参数限定时间窗口(脚本会把本次运行开始时间写进 CSV 尾注),
      或在空库上执行一次 seed 再对账。

关于“过去 90 天的历史领用”:
    领用接口以服务器当前时间记账, 无法通过 API 回填历史时间。脚本按 90 天的时间线顺序生成领用序列
    (业务含义上的“模拟历史”), 并把模拟日期写入 remark (形如 [模拟日期 2026-09-01]);
    若需要趋势图呈现 90 天分布, 可在 seed 完成后执行同目录的 backdate.sql (仅改 create_time/created_at, 金额不变)。

只使用 Python 标准库 (urllib)。所有响应格式 {code, message, data}, code==0 为成功。
"""
from __future__ import annotations

import argparse
import csv
import datetime as dt
import json
import random
import ssl
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from collections import defaultdict
from decimal import ROUND_HALF_UP, Decimal
from pathlib import Path

API_PREFIX = "/api/v1"
DEFAULT_USER_PASSWORD = "Czt@2026"
HERE = Path(__file__).resolve().parent


# ===================================================================== HTTP 客户端
class ApiError(Exception):
    def __init__(self, status: int, code: int | None, message: str, path: str):
        super().__init__(f"HTTP {status} code={code} {message} ({path})")
        self.status, self.code, self.message, self.path = status, code, message, path


class Api:
    def __init__(self, base_url: str, insecure: bool, timeout: float = 30.0, verbose: bool = False):
        self.base = base_url.rstrip("/")
        self.timeout = timeout
        self.verbose = verbose
        self.ctx = ssl.create_default_context()
        if insecure:
            self.ctx.check_hostname = False
            self.ctx.verify_mode = ssl.CERT_NONE
        self.token: str | None = None
        self.stats = defaultdict(int)

    def clone(self) -> "Api":
        a = Api.__new__(Api)
        a.__dict__.update(self.__dict__)
        a.token = None
        return a

    def request(self, method: str, path: str, body=None, params: dict | None = None,
                headers: dict | None = None, retries: int = 2):
        url = self.base + API_PREFIX + path
        if params:
            q = {k: v for k, v in params.items() if v is not None}
            url += ("&" if "?" in url else "?") + urllib.parse.urlencode(q, doseq=True)
        data = None
        hdrs = {"Accept": "application/json"}
        if body is not None:
            data = json.dumps(body, ensure_ascii=False).encode("utf-8")
            hdrs["Content-Type"] = "application/json; charset=utf-8"
        if self.token:
            hdrs["Authorization"] = f"Bearer {self.token}"
        if headers:
            hdrs.update(headers)
        for attempt in range(retries + 1):
            req = urllib.request.Request(url, data=data, method=method, headers=hdrs)
            try:
                with urllib.request.urlopen(req, timeout=self.timeout, context=self.ctx) as resp:
                    raw = resp.read()
                    status = resp.status
            except urllib.error.HTTPError as e:
                raw, status = e.read(), e.code
            except (urllib.error.URLError, TimeoutError, ConnectionError) as e:
                if attempt < retries:
                    time.sleep(1.5 * (attempt + 1))
                    continue
                raise ApiError(0, None, f"网络错误: {e}", path) from e
            self.stats[f"{method} {status}"] += 1
            try:
                payload = json.loads(raw.decode("utf-8")) if raw else {}
            except ValueError:
                payload = {"code": None, "message": raw[:200].decode("utf-8", "replace")}
            code = payload.get("code") if isinstance(payload, dict) else None
            if status >= 500 and attempt < retries:
                time.sleep(1.0 * (attempt + 1))
                continue
            if status >= 400 or code not in (0, None):
                raise ApiError(status, code, str(payload.get("message", "")), path)
            if self.verbose:
                print(f"  {method} {path} -> {status}", file=sys.stderr)
            return payload.get("data") if isinstance(payload, dict) else payload
        raise ApiError(0, None, "重试耗尽", path)

    def get(self, path, **params):
        return self.request("GET", path, params=params)

    def post(self, path, body=None, headers=None):
        return self.request("POST", path, body=body if body is not None else {}, headers=headers)

    def put(self, path, body=None):
        return self.request("PUT", path, body=body if body is not None else {})

    def login(self, username: str, password: str) -> dict:
        data = self.request("POST", "/auth/login", body={"username": username, "password": password})
        self.token = data["accessToken"]
        return data["user"]


def records(page) -> list:
    if page is None:
        return []
    if isinstance(page, list):
        return page
    return page.get("records", [])


def money(x) -> Decimal:
    return Decimal(str(x)).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)


# ===================================================================== 演示数据定义
SURNAMES = "王李张刘陈杨赵黄周吴徐孙胡朱高林何郭马罗梁宋郑谢韩唐冯于董萧程曹袁邓许傅沈曾彭吕苏卢蒋蔡贾丁魏薛叶阎余潘杜戴夏钟汪田任姜范方石姚谭廖邹熊金陆郝孔白崔康毛邱秦江史顾侯邵孟龙万段雷钱汤尹黎易常武乔贺赖龚文"
GIVEN = ["子涵", "浩然", "雨桐", "梓轩", "欣怡", "宇航", "思远", "佳琪", "俊杰", "诗涵", "明哲", "雅婷", "晨阳", "可欣",
         "一鸣", "若曦", "嘉豪", "梦瑶", "天佑", "静怡", "志强", "心悦", "博文", "芷若", "泽宇", "婉清", "皓轩", "语嫣",
         "文博", "梓萱", "振宇", "晓彤"]

STAFF = [
    # username, name, role, dept, email
    ("labadmin1", "周建国", "LAB_ADMIN", "材料科学与工程学院 实验中心", "labadmin1@lab.local"),
    ("labadmin2", "林晓燕", "LAB_ADMIN", "材料科学与工程学院 实验中心", "labadmin2@lab.local"),
    ("teacher1", "陈立华", "TEACHER", "材料科学与工程学院 无机材料系", "teacher1@lab.local"),
    ("teacher2", "王思源", "TEACHER", "材料科学与工程学院 电子材料系", "teacher2@lab.local"),
    ("purchaser1", "赵采薇", "PURCHASER", "材料科学与工程学院 资产管理办公室", "purchaser1@lab.local"),
]

SUPPLIERS = [
    {"name": "国药集团化学试剂有限公司", "contact": "孙经理", "phone": "021-63210000", "email": "sales@sinoreagent.example", "address": "上海市黄浦区宁波路 52 号"},
    {"name": "上海阿拉丁生化科技股份有限公司", "contact": "李经理", "phone": "021-50323700", "email": "order@aladdin.example", "address": "上海市浦东新区"},
    {"name": "深圳市立创电子商务有限公司", "contact": "黄经理", "phone": "0755-83210000", "email": "b2b@szlcsc.example", "address": "深圳市福田区"},
    {"name": "北京欣维尔玻璃仪器有限公司", "contact": "张经理", "phone": "010-68120000", "email": "sales@xinweier.example", "address": "北京市海淀区"},
    {"name": "得力集团有限公司(校园采购)", "contact": "吴经理", "phone": "0574-87650000", "email": "edu@deli.example", "address": "浙江省宁海县"},
]

# 4 大类 10 子类: (大类, 大类编码, 单位, 安全库存, [(子类, 子类编码, 单位, 安全库存)])
CATEGORIES = [
    ("化学试剂", "CHEM", "瓶", 5, [("有机溶剂", "CHEM-ORG", "瓶", 6), ("无机试剂", "CHEM-INO", "瓶", 5)]),
    ("电子元器件", "ELEC", "个", 50, [("电阻", "ELEC-R", "个", 200), ("电容", "ELEC-C", "个", 200), ("芯片", "ELEC-IC", "片", 20)]),
    ("实验耗材", "CONS", "个", 20, [("玻璃器皿", "CONS-GLASS", "个", 20), ("手套口罩", "CONS-PPE", "盒", 10)]),
    ("工具", "TOOL", "把", 3, [("手动工具", "TOOL-HAND", "把", 3), ("测量仪表", "TOOL-METER", "台", 2), ("焊接工具", "TOOL-SOLDER", "把", 3)]),
]

# 材料: (子类名, 名称, 品牌, 型号, 规格, 单位, 单价, 安全库存, 是否危化品, 有效期月数(None=无), 供应商序号)
ITEMS = [
    # 有机溶剂
    ("有机溶剂", "无水乙醇", "国药", "10009218", "AR 500mL", "瓶", 18.50, 10, True, 36, 0),
    ("有机溶剂", "丙酮", "国药", "10000418", "AR 500mL", "瓶", 22.00, 8, True, 36, 0),
    ("有机溶剂", "甲醇", "国药", "10014118", "AR 500mL", "瓶", 16.80, 8, True, 36, 0),
    ("有机溶剂", "乙酸乙酯", "国药", "10009318", "AR 500mL", "瓶", 24.00, 6, True, 36, 0),
    ("有机溶剂", "二氯甲烷", "阿拉丁", "D116150", "AR 500mL", "瓶", 32.00, 5, True, 24, 1),
    ("有机溶剂", "N,N-二甲基甲酰胺", "阿拉丁", "D112005", "AR 500mL", "瓶", 45.00, 4, True, 24, 1),
    ("有机溶剂", "正己烷", "国药", "10011718", "AR 500mL", "瓶", 28.00, 5, True, 36, 0),
    ("有机溶剂", "异丙醇", "国药", "80109218", "AR 500mL", "瓶", 21.00, 6, True, 36, 0),
    # 无机试剂
    ("无机试剂", "氯化钠", "国药", "10019318", "AR 500g", "瓶", 12.00, 6, False, 60, 0),
    ("无机试剂", "氢氧化钠", "国药", "10019718", "AR 500g", "瓶", 15.50, 6, True, 36, 0),
    ("无机试剂", "浓盐酸", "国药", "10011018", "AR 36%~38% 500mL", "瓶", 19.00, 5, True, 24, 0),
    ("无机试剂", "硝酸银", "阿拉丁", "S116265", "AR 25g", "瓶", 168.00, 2, True, 36, 1),
    ("无机试剂", "硫酸铜(五水)", "国药", "10008218", "AR 500g", "瓶", 26.00, 4, False, 60, 0),
    ("无机试剂", "碳酸钙", "国药", "10005718", "AR 500g", "瓶", 14.00, 4, False, 60, 0),
    ("无机试剂", "高锰酸钾", "国药", "10017318", "AR 500g", "瓶", 38.00, 3, True, 36, 0),
    ("无机试剂", "二氧化钛(纳米)", "阿拉丁", "T104936", "P25 100g", "瓶", 98.00, 2, False, 60, 1),
    # 电阻
    ("电阻", "贴片电阻 10kΩ", "国巨", "RC0603FR-0710KL", "0603 1% 100只/包", "包", 2.50, 20, False, None, 2),
    ("电阻", "贴片电阻 1kΩ", "国巨", "RC0603FR-071KL", "0603 1% 100只/包", "包", 2.50, 20, False, None, 2),
    ("电阻", "金属膜电阻 220Ω", "风华", "MF-0.25W-220R", "1/4W 1% 100只/包", "包", 4.00, 15, False, None, 2),
    ("电阻", "精密可调电阻 10kΩ", "BOURNS", "3296W-1-103LF", "多圈", "个", 3.80, 30, False, None, 2),
    ("电阻", "热敏电阻 NTC 10K", "村田", "NCP18XH103F03RB", "0603 B=3380", "个", 0.60, 50, False, None, 2),
    # 电容
    ("电容", "贴片电容 100nF", "三星", "CL10B104KB8NNNC", "0603 50V X7R 100只/包", "包", 3.00, 20, False, None, 2),
    ("电容", "电解电容 100uF", "NICHICON", "UVR1E101MDD", "25V 6.3×11", "个", 0.45, 100, False, None, 2),
    ("电容", "钽电容 10uF", "KEMET", "T491A106K016AT", "16V A 型", "个", 1.20, 50, False, None, 2),
    ("电容", "瓷片电容 22pF", "风华", "CC1-22pF-50V", "50V 100只/包", "包", 2.00, 15, False, None, 2),
    ("电容", "薄膜电容 1uF", "WIMA", "MKS2-1uF-63V", "63V", "个", 2.60, 30, False, None, 2),
    # 芯片
    ("芯片", "STM32F103C8T6 微控制器", "ST", "STM32F103C8T6", "LQFP-48", "片", 12.80, 20, False, None, 2),
    ("芯片", "ESP32-WROOM-32E 模组", "乐鑫", "ESP32-WROOM-32E", "4MB Flash", "片", 19.50, 15, False, None, 2),
    ("芯片", "LM358 运算放大器", "TI", "LM358DR", "SOIC-8", "片", 0.80, 50, False, None, 2),
    ("芯片", "NE555 定时器", "TI", "NE555DR", "SOIC-8", "片", 0.70, 50, False, None, 2),
    ("芯片", "AMS1117-3.3 稳压器", "AMS", "AMS1117-3.3", "SOT-223", "片", 0.50, 50, False, None, 2),
    ("芯片", "CH340C USB 转串口", "沁恒", "CH340C", "SOP-16", "片", 2.20, 30, False, None, 2),
    ("芯片", "DS18B20 温度传感器", "Maxim", "DS18B20+", "TO-92", "片", 6.50, 20, False, None, 2),
    ("芯片", "Arduino UNO R3 开发板", "Arduino", "A000066", "ATmega328P", "块", 168.00, 5, False, None, 2),
    # 玻璃器皿
    ("玻璃器皿", "烧杯 250mL", "蜀牛", "GG-17-250", "高硼硅 250mL", "个", 6.50, 30, False, None, 3),
    ("玻璃器皿", "烧杯 500mL", "蜀牛", "GG-17-500", "高硼硅 500mL", "个", 9.80, 20, False, None, 3),
    ("玻璃器皿", "锥形瓶 250mL", "蜀牛", "GG-17-Z250", "高硼硅 250mL", "个", 8.50, 20, False, None, 3),
    ("玻璃器皿", "容量瓶 100mL", "欣维尔", "A-100", "A 级 带塞", "个", 18.00, 10, False, None, 3),
    ("玻璃器皿", "量筒 100mL", "欣维尔", "LT-100", "A 级", "个", 15.00, 10, False, None, 3),
    ("玻璃器皿", "移液管 10mL", "欣维尔", "YY-10", "A 级 单标线", "支", 12.00, 10, False, None, 3),
    ("玻璃器皿", "培养皿 90mm", "蜀牛", "PYM-90", "高硼硅 10套/包", "包", 35.00, 5, False, None, 3),
    ("玻璃器皿", "载玻片", "世泰", "7101", "25.4×76.2mm 50片/盒", "盒", 8.00, 10, False, None, 3),
    # 手套口罩
    ("手套口罩", "丁腈手套 M 码", "英科", "NG-M-100", "100只/盒 无粉", "盒", 32.00, 15, False, 36, 4),
    ("手套口罩", "丁腈手套 L 码", "英科", "NG-L-100", "100只/盒 无粉", "盒", 32.00, 15, False, 36, 4),
    ("手套口罩", "乳胶手套 M 码", "蓝帆", "LG-M-100", "100只/盒", "盒", 26.00, 10, False, 36, 4),
    ("手套口罩", "医用外科口罩", "稳健", "YY0469", "50只/盒", "盒", 18.00, 10, False, 24, 4),
    ("手套口罩", "KN95 防护口罩", "3M", "9501+", "50只/盒", "盒", 95.00, 5, False, 36, 4),
    ("手套口罩", "防护眼镜", "3M", "1621AF", "防雾", "副", 28.00, 10, False, None, 4),
    # 手动工具
    ("手动工具", "精密螺丝刀套装", "世达", "09326", "32 件", "套", 68.00, 3, False, None, 4),
    ("手动工具", "斜口钳 5 寸", "世达", "70221", "5 寸", "把", 35.00, 5, False, None, 4),
    ("手动工具", "尖嘴钳 6 寸", "世达", "70101", "6 寸", "把", 32.00, 5, False, None, 4),
    ("手动工具", "防静电镊子", "宝工", "TZ-101", "ESD-15", "把", 12.00, 10, False, None, 4),
    ("手动工具", "剥线钳", "绿林", "LL-208", "0.2~6mm²", "把", 42.00, 3, False, None, 4),
    # 测量仪表
    ("测量仪表", "数字万用表", "优利德", "UT61E+", "22000 计数", "台", 368.00, 2, False, None, 4),
    ("测量仪表", "电子游标卡尺", "得力", "DL91150", "0~150mm", "把", 89.00, 3, False, None, 4),
    ("测量仪表", "pH 试纸", "上海三爱思", "1-14", "80 条/本", "本", 3.50, 20, False, 36, 0),
    # 焊接工具
    ("焊接工具", "恒温电烙铁", "白光", "FX-888D", "65W", "台", 420.00, 2, False, None, 4),
    ("焊接工具", "无铅焊锡丝", "千住", "M705", "0.8mm 100g", "卷", 65.00, 5, False, None, 2),
    ("焊接工具", "助焊膏", "阿尔法", "RMA-223", "10cc", "支", 18.00, 5, False, 24, 2),
    ("焊接工具", "吸锡带", "Goot", "CP-2015", "2.0mm 1.5m", "卷", 12.00, 10, False, None, 2),
]

# 项目: 3 门课程 + 3 个科研项目; owner=教师用户名
PROJECTS = [
    {"projectNo": "KC-MSE2101", "name": "无机化学实验", "type": "TEACHING", "courseCode": "MSE2101",
     "owner": "teacher1", "budgetAmount": 30000, "fundCode": "JX-2026-0101", "focus": ["有机溶剂", "无机试剂", "玻璃器皿", "手套口罩", "测量仪表"]},
    {"projectNo": "KC-EE2205", "name": "电子技术综合实践", "type": "TEACHING", "courseCode": "EE2205",
     "owner": "teacher2", "budgetAmount": 25000, "fundCode": "JX-2026-0205", "focus": ["电阻", "电容", "芯片", "焊接工具", "手动工具"]},
    {"projectNo": "KC-MSE3302", "name": "材料分析测试实验", "type": "TEACHING", "courseCode": "MSE3302",
     "owner": "teacher1", "budgetAmount": 20000, "fundCode": "JX-2026-0302", "focus": ["无机试剂", "玻璃器皿", "手套口罩", "测量仪表"]},
    {"projectNo": "KY-NSFC-52272001", "name": "国自然面上: 纳米 TiO₂ 光催化材料", "type": "RESEARCH", "courseCode": None,
     "owner": "teacher1", "budgetAmount": 120000, "fundCode": "KY-NSFC-52272001", "focus": ["有机溶剂", "无机试剂", "玻璃器皿", "手套口罩"]},
    {"projectNo": "KY-HX-2026018", "name": "横向: 智能温湿度监测终端研发", "type": "RESEARCH", "courseCode": None,
     "owner": "teacher2", "budgetAmount": 80000, "fundCode": "KY-HX-2026018", "focus": ["芯片", "电阻", "电容", "焊接工具"]},
    {"projectNo": "KY-XJ-2026007", "name": "校级教改: 智慧实验室管理模式研究", "type": "RESEARCH", "courseCode": None,
     "owner": "teacher2", "budgetAmount": 50000, "fundCode": "KY-XJ-2026007", "focus": ["手动工具", "测量仪表", "手套口罩", "玻璃器皿"]},
]

USAGES = {
    "有机溶剂": ["清洗玻璃器皿", "萃取实验", "样品溶解", "薄膜旋涂前驱液配制"],
    "无机试剂": ["标准溶液配制", "滴定分析", "沉淀反应实验", "催化剂制备"],
    "电阻": ["分压电路焊接", "传感器调理电路", "课程设计 PCB 装配"],
    "电容": ["电源滤波电路", "RC 振荡实验", "课程设计 PCB 装配"],
    "芯片": ["单片机最小系统", "物联网节点原型", "运放电路实验", "串口通信调试"],
    "玻璃器皿": ["日常实验损耗补充", "溶液配制", "样品分装"],
    "手套口罩": ["实验个人防护", "危化品操作防护"],
    "手动工具": ["设备维护", "电路装配", "样机拆装"],
    "测量仪表": ["电路测量", "尺寸测量", "溶液 pH 检测"],
    "焊接工具": ["电路板焊接", "元器件返修"],
}


# ===================================================================== 生成流程
class Seeder:
    def __init__(self, args):
        self.args = args
        self.rng = random.Random(args.random_seed)
        self.admin = Api(args.base_url, args.insecure, verbose=args.verbose)
        self.started_at = dt.datetime.now().astimezone()
        self.users: dict[str, dict] = {}         # username -> UserVO
        self.tokens: dict[str, Api] = {}         # username -> 已登录客户端
        self.cat_ids: dict[str, int] = {}        # 子类/大类名 -> id
        self.items: list[dict] = []              # ItemVO + _sub
        self.supplier_ids: list[int] = []
        self.projects: dict[str, dict] = {}      # projectNo -> ProjectVO + focus
        self.semester_code: str | None = None
        # 期望汇总(只统计本次成功的请求)
        self.exp = defaultdict(lambda: {"out": Decimal("0"), "ret": Decimal("0"), "txn": 0, "docs": 0})
        self.out_txns: list[dict] = []           # 可归还候选: TxnVO + 领用人
        self.counters = defaultdict(int)
        self.problems: list[str] = []

    # ------------------------------------------------------------- 工具
    def log(self, msg: str):
        print(f"[{dt.datetime.now():%H:%M:%S}] {msg}", flush=True)

    def warn(self, msg: str):
        self.problems.append(msg)
        print(f"  ⚠ {msg}", file=sys.stderr, flush=True)

    def client_for(self, username: str, password: str = DEFAULT_USER_PASSWORD) -> Api:
        if username not in self.tokens:
            c = self.admin.clone()
            c.login(username, password)
            self.tokens[username] = c
        return self.tokens[username]

    # ------------------------------------------------------------- 1 登录
    def login_admin(self):
        self.log(f"登录管理员 {self.args.admin} @ {self.args.base_url}")
        me = self.admin.login(self.args.admin, self.args.password)
        self.tokens[self.args.admin] = self.admin
        self.log(f"  当前用户: {me.get('name')} ({me.get('role')})")

    # ------------------------------------------------------------- 2 用户
    def ensure_user(self, username, name, role, **extra) -> dict:
        page = self.admin.get("/users", keyword=username, page=1, size=50)
        for u in records(page):
            if u.get("username") == username:
                self.users[username] = u
                return u
        body = {"username": username, "password": DEFAULT_USER_PASSWORD, "name": name, "role": role}
        body.update({k: v for k, v in extra.items() if v is not None})
        u = self.admin.post("/users", body)
        self.counters["users_created"] += 1
        self.users[username] = u
        return u

    def seed_users(self):
        self.log("创建用户: 2 实验员 / 2 教师 / 1 采购员 / 30 学生 (初始密码 Czt@2026)")
        for username, name, role, dept, email in STAFF:
            self.ensure_user(username, name, role, dept=dept, email=email, phone=f"138{self.rng.randint(10000000, 99999999)}")
        names_rng = random.Random(self.args.random_seed + 7)
        used = set()
        for i in range(1, self.args.students + 1):
            while True:
                nm = names_rng.choice(SURNAMES) + names_rng.choice(GIVEN)
                if nm not in used:
                    used.add(nm)
                    break
            grade = 2023 + (i % 3)
            self.ensure_user(f"stu{i:03d}", nm, "STUDENT",
                             studentNo=f"{grade}31{i:04d}", dept=f"材料科学与工程学院 {grade} 级",
                             email=f"stu{i:03d}@stu.lab.local", monthlyQuota=None)
        self.log(f"  用户就绪 {len(self.users)} 个 (新建 {self.counters['users_created']})")

    # ------------------------------------------------------------- 3 学期
    def seed_semester(self):
        today = dt.date.today()
        # 秋季学期: 9/1 ~ 次年 1/20; 春季学期: 2/20 ~ 7/10
        if today.month >= 8 or today.month == 1:
            y = today.year if today.month >= 8 else today.year - 1
            code, name = f"{y}-{y + 1}-1", f"{y}-{y + 1} 学年第一学期"
            start, end = dt.date(y, 9, 1), dt.date(y + 1, 1, 20)
        else:
            y = today.year - 1
            code, name = f"{y}-{y + 1}-2", f"{y}-{y + 1} 学年第二学期"
            start, end = dt.date(y + 1, 2, 20), dt.date(y + 1, 7, 10)
        # 90 天历史可能跨入上学期, 把开始日期前移, 保证模拟历史都落在当前学期(便于汇总核对)
        hist_start = today - dt.timedelta(days=self.args.days)
        if hist_start < start:
            start = hist_start
        existing = self.admin.get("/semesters") or []
        for s in existing:
            if s.get("code") == code:
                self.semester_code = code
                if not s.get("isCurrent"):
                    self.admin.put(f"/semesters/{s['id']}", {"code": code, "name": s["name"], "startDate": s["startDate"],
                                                            "endDate": s["endDate"], "isCurrent": True})
                self.log(f"学期已存在: {code}")
                return
        self.admin.post("/semesters", {"code": code, "name": name, "startDate": start.isoformat(),
                                       "endDate": end.isoformat(), "isCurrent": True})
        self.semester_code = code
        self.log(f"创建学期 {code} ({start} ~ {end}) 并设为当前学期")

    # ------------------------------------------------------------- 4 类目
    def seed_categories(self):
        self.log("创建类目树: 4 大类 / 10 子类")
        tree = self.admin.get("/categories/tree") or []
        by_name: dict[tuple[int, str], dict] = {}

        def walk(nodes):
            for n in nodes:
                by_name[(n.get("parentId", 0), n["name"])] = n
                walk(n.get("children") or [])
        walk(tree)
        for big, code, unit, safe, subs in CATEGORIES:
            node = by_name.get((0, big))
            if not node:
                node = self.admin.post("/categories", {"parentId": 0, "name": big, "code": code, "unit": unit,
                                                       "safeStock": safe, "sort": len(self.cat_ids)})
                self.counters["categories_created"] += 1
            self.cat_ids[big] = node["id"]
            for idx, (sub, scode, sunit, ssafe) in enumerate(subs):
                sn = by_name.get((node["id"], sub))
                if not sn:
                    sn = self.admin.post("/categories", {"parentId": node["id"], "name": sub, "code": scode,
                                                         "unit": sunit, "safeStock": ssafe, "sort": idx})
                    self.counters["categories_created"] += 1
                self.cat_ids[sub] = sn["id"]
        self.log(f"  类目就绪 {len(self.cat_ids)} 个 (新建 {self.counters['categories_created']})")

    # ------------------------------------------------------------- 5 供应商
    def seed_suppliers(self):
        self.log("创建供应商 (以采购员身份)")
        api = self.client_for("purchaser1")
        for s in SUPPLIERS:
            found = [r for r in records(api.get("/suppliers", keyword=s["name"], page=1, size=20)) if r.get("name") == s["name"]]
            if found:
                self.supplier_ids.append(found[0]["id"])
            else:
                self.supplier_ids.append(api.post("/suppliers", s)["id"])
                self.counters["suppliers_created"] += 1
        self.log(f"  供应商就绪 {len(self.supplier_ids)} 个")

    # ------------------------------------------------------------- 6 材料
    def seed_items(self):
        self.log(f"创建材料 {len(ITEMS)} 种 (以实验员身份)")
        api = self.client_for("labadmin1")
        locations = {"化学试剂": "A", "电子元器件": "B", "实验耗材": "C", "工具": "D"}
        sub_to_big = {sub: big for big, _, _, _, subs in CATEGORIES for sub, *_ in subs}
        for idx, (sub, name, brand, model, spec, unit, price, safe, haz, life, sup) in enumerate(ITEMS):
            # 以 名称+型号 判重
            existing = [r for r in records(api.get("/items", keyword=model, page=1, size=50))
                        if r.get("name") == name and (r.get("model") or "") == model]
            loc = f"{locations[sub_to_big[sub]]}-{(idx % 6) + 1:02d}-{(idx % 4) + 1}"
            body = {"categoryId": self.cat_ids[sub], "name": name, "brand": brand, "model": model, "spec": spec,
                    "unit": unit, "unitPrice": price, "safeStock": safe, "location": loc,
                    "supplierId": self.supplier_ids[sup], "hazardous": haz, "enabled": True,
                    "ext": {"shelfLifeMonths": life} if life else {}}
            item = existing[0] if existing else api.post("/items", body)
            if not existing:
                self.counters["items_created"] += 1
            item["_sub"] = sub
            item["_life"] = life
            item["_safe"] = safe
            item["_price"] = price
            self.items.append(item)
        self.log(f"  材料就绪 {len(self.items)} 种 (新建 {self.counters['items_created']})")

    # ------------------------------------------------------------- 7 项目
    def seed_projects(self):
        self.log("创建项目: 3 门课程 + 3 个科研项目")
        today = dt.date.today()
        for p in PROJECTS:
            owner = self.users.get(p["owner"])
            api = self.client_for(p["owner"])
            found = [r for r in records(api.get("/projects", keyword=p["projectNo"], page=1, size=20))
                     if r.get("projectNo") == p["projectNo"]]
            if found:
                vo = found[0]
            else:
                vo = api.post("/projects", {
                    "projectNo": p["projectNo"], "name": p["name"], "type": p["type"], "courseCode": p["courseCode"],
                    "ownerId": owner["id"] if owner else None, "budgetAmount": p["budgetAmount"],
                    "fundCode": p["fundCode"], "startDate": (today - dt.timedelta(days=120)).isoformat(),
                    "endDate": (today + dt.timedelta(days=365)).isoformat(), "enabled": True})
                self.counters["projects_created"] += 1
            vo["_focus"] = p["focus"]
            vo["_course"] = p["courseCode"]
            self.projects[p["projectNo"]] = vo
        self.log(f"  项目就绪 {len(self.projects)} 个")

    # ------------------------------------------------------------- 8 入库
    def seed_inbound(self):
        self.log("入库: 每种材料 1~2 个批次 (含即将过期批次), 部分材料刻意少量入库以触发低库存预警")
        api_lab = self.client_for("labadmin1")
        api_pur = self.client_for("purchaser1")
        today = dt.date.today()
        # 刻意低库存的材料(入库量 < 安全库存, 后续领用会使其更低) —— 约 8 种
        low_idx = set(self.rng.sample(range(len(self.items)), k=min(8, len(self.items))))
        lines_by_supplier: dict[int, list] = defaultdict(list)
        for i, it in enumerate(self.items):
            safe = Decimal(str(it["_safe"]))
            price = it["_price"]
            n_batches = 2 if self.rng.random() < 0.45 else 1
            for b in range(n_batches):
                if i in low_idx:
                    qty = max(1, int(safe * Decimal("0.6")))
                else:
                    # 足够支撑 90 天领用: 安全库存 × 6~10 倍
                    qty = int(safe * self.rng.randint(6, 10)) + self.rng.randint(0, 5)
                prod = expire = None
                if it["_life"]:
                    prod = today - dt.timedelta(days=self.rng.randint(60, 400))
                    expire = prod + dt.timedelta(days=30 * it["_life"])
                    # 约 12% 批次设置为 7~25 天内到期 → 临期预警
                    if self.rng.random() < 0.12:
                        expire = today + dt.timedelta(days=self.rng.randint(7, 25))
                    if expire <= today:
                        expire = today + dt.timedelta(days=self.rng.randint(60, 400))
                unit_price = round(price * self.rng.uniform(0.95, 1.05), 2) if b > 0 else price
                line = {"itemId": it["id"], "qty": qty, "unitPrice": unit_price,
                        "productionDate": prod.isoformat() if prod else None,
                        "expireDate": expire.isoformat() if expire else None,
                        "location": it.get("location")}
                lines_by_supplier[it.get("supplierId") or self.supplier_ids[0]].append(
                    {k: v for k, v in line.items() if v is not None})
        n_docs = 0
        for sid, lines in lines_by_supplier.items():
            # 每张入库单 ≤ 12 行, 交替使用实验员/采购员
            for k in range(0, len(lines), 12):
                api = api_lab if (n_docs % 2 == 0) else api_pur
                api.post("/stock/inbound", {"supplierId": sid, "source": "MANUAL",
                                            "remark": "演示数据: 期初入库", "lines": lines[k:k + 12]})
                n_docs += 1
        self.counters["inbound_docs"] = n_docs
        self.low_item_ids = {self.items[i]["id"] for i in low_idx}
        self.log(f"  入库单 {n_docs} 张")

    # ------------------------------------------------------------- 9 历史领用
    def _refresh_stock(self) -> dict[int, Decimal]:
        api = self.client_for("labadmin1")
        stock = {}
        page = 1
        while True:
            pg = api.get("/items", page=page, size=200)
            for r in records(pg):
                stock[r["id"]] = Decimal(str(r.get("totalStock", 0)))
            if not pg or page * 200 >= (pg.get("total") or 0):
                break
            page += 1
        return stock

    def _set_config(self, key: str, value: str) -> str | None:
        """修改系统参数, 返回旧值 (失败返回 None)。"""
        try:
            cur = {c["configKey"]: c.get("configValue") for c in (self.admin.get("/system/configs") or [])}
            self.admin.put(f"/system/configs/{key}", {"value": value})
            return cur.get(key)
        except ApiError as e:
            self.warn(f"修改系统参数 {key} 失败: {e}")
            return None

    def seed_history(self):
        # 模拟的 90 天历史实际都在“本月”发生(服务器时间), 为避免触发学生月度限额(4002),
        # 生成期间临时调高默认限额, 结束后恢复原值。
        old_quota = self._set_config("stock.monthly.quota.default", "1000000")
        try:
            self._seed_history()
        finally:
            if old_quota is not None:
                self._set_config("stock.monthly.quota.default", old_quota)
                self.log(f"  已恢复 stock.monthly.quota.default = {old_quota}")

    def _seed_history(self):
        target = self.args.out_count
        self.log(f"模拟过去 {self.args.days} 天的历史领用 ≈{target} 条 (学生身份) + 部分归还 + 少量报废")
        students = [u for u in self.users if u.startswith("stu")]
        stock = self._refresh_stock()
        items_by_sub: dict[str, list] = defaultdict(list)
        for it in self.items:
            items_by_sub[it["_sub"]].append(it)
        today = dt.date.today()
        # 按天分布: 工作日多, 周末少
        days = [today - dt.timedelta(days=d) for d in range(self.args.days, 0, -1)]
        weights = [1.0 if d.weekday() < 5 else 0.25 for d in days]
        sim_dates = sorted(self.rng.choices(days, weights=weights, k=target))
        proj_list = list(self.projects.values())
        ok = fail = pending = 0
        t0 = time.time()
        for n, sim_date in enumerate(sim_dates, 1):
            stu = self.rng.choice(students)
            proj = self.rng.choices(proj_list, weights=[3, 3, 2, 2, 2, 1][:len(proj_list)])[0]
            sub = self.rng.choice(proj["_focus"])
            cands = [it for it in items_by_sub.get(sub, []) if stock.get(it["id"], 0) > 0]
            if not cands:
                continue
            n_lines = 1 if self.rng.random() < 0.75 else 2
            chosen = self.rng.sample(cands, k=min(n_lines, len(cands)))
            lines = []
            for it in chosen:
                avail = stock.get(it["id"], Decimal(0))
                price = Decimal(str(it["_price"]))
                # 单价高的少领; 控制单张金额大多 < 审批阈值(500), 少数超过以产生待审批单
                max_q = 5 if price < 5 else (3 if price < 50 else (2 if price < 200 else 1))
                q = Decimal(self.rng.randint(1, max_q))
                if it["id"] in getattr(self, "low_item_ids", set()):
                    q = Decimal(1)
                q = min(q, avail)
                if q <= 0:
                    continue
                lines.append({"itemId": it["id"], "qty": float(q)})
            if not lines:
                continue
            usage = self.rng.choice(USAGES.get(sub, ["实验使用"]))
            body = {"projectNo": proj["projectNo"], "usage": usage, "source": self.rng.choice(["SCAN", "SCAN", "MANUAL"]),
                    "semesterCode": self.semester_code, "remark": f"[模拟日期 {sim_date.isoformat()}]", "lines": lines}
            if proj.get("_course"):
                body["courseCode"] = proj["_course"]
            api = self.client_for(stu)
            try:
                chk = api.post("/stock/outbound/check", body)
                if chk and chk.get("ok") is False:
                    self.counters["outbound_precheck_rejected"] += 1
                    continue
                doc = api.post("/stock/outbound", body, headers={"Idempotency-Key": str(uuid.uuid5(
                    uuid.NAMESPACE_URL, f"seed-{self.started_at.isoformat()}-{n}"))})
            except ApiError as e:
                fail += 1
                if e.code in (4001, 4002, 4003):
                    self.counters[f"outbound_biz_{e.code}"] += 1
                else:
                    self.warn(f"领用失败 {e}")
                continue
            status = doc.get("status")
            if status == "PENDING_APPROVAL":
                pending += 1
                self.pending_docs.append((doc, proj))
                continue
            ok += 1
            self._record_out(doc, stu, proj)
            for t in doc.get("lines") or []:
                stock[t["itemId"]] = stock.get(t["itemId"], Decimal(0)) - Decimal(str(t["qty"]))
            if n % 50 == 0:
                rate = n / max(time.time() - t0, 0.001)
                self.log(f"  进度 {n}/{target}  成功 {ok}  待审批 {pending}  失败 {fail}  ({rate:.1f} 单/秒)")
        self.seed_approvals()
        self.counters["outbound_ok"] = ok
        self.counters["outbound_pending"] = pending
        self.counters["outbound_failed"] = fail
        self.log(f"  领用完成: 成功 {ok}, 待审批 {pending}, 业务拒绝/失败 {fail}")

    def _record_out(self, doc: dict, username: str, proj: dict):
        pno = doc.get("projectNo") or proj["projectNo"]
        e = self.exp[pno]
        e["docs"] += 1
        for t in doc.get("lines") or []:
            if t.get("txnType", "OUT") != "OUT":
                continue
            amt = money(t["amount"]) if t.get("amount") is not None else money(Decimal(str(t["qty"])) * Decimal(str(t["unitPrice"])))
            e["out"] += amt
            e["txn"] += 1
            self.out_txns.append({"id": t["id"], "qty": Decimal(str(t["qty"])), "unitPrice": Decimal(str(t["unitPrice"])),
                                  "user": username, "projectNo": pno, "itemId": t["itemId"]})

    # ------------------------------------------------------------- 10 审批
    def seed_approvals(self):
        if not self.pending_docs:
            return
        self.log(f"教师审批待审批领用单 {len(self.pending_docs)} 张 (约 80% 通过 / 20% 驳回)")
        approved = rejected = 0
        for doc, proj in self.pending_docs:
            owner = next((p["owner"] for p in PROJECTS if p["projectNo"] == proj["projectNo"]), "teacher1")
            api = self.client_for(owner)
            try:
                if self.rng.random() < 0.8:
                    res = api.post(f"/stock/approvals/{doc['id']}/approve", {"comment": "同意, 注意规范使用"})
                    approved += 1
                    applicant = next((u for u, vo in self.users.items() if vo.get("id") == doc.get("applicantId")), None)
                    if not (res and res.get("lines")):
                        res = api.get(f"/stock/documents/{doc['id']}")
                    self._record_out(res, applicant or "?", proj)
                else:
                    api.post(f"/stock/approvals/{doc['id']}/reject", {"comment": "用量偏大, 请分批申领"})
                    rejected += 1
            except ApiError as e:
                if e.code == 4001:
                    # 审批时库存已被其他领用占用 → 单据保持待审批, 正好作为“待审批”演示数据
                    self.counters["approve_stock_insufficient"] += 1
                else:
                    self.warn(f"审批单 {doc.get('docNo')} 失败: {e}")
        self.counters["approved"] = approved
        self.counters["rejected"] = rejected
        self.log(f"  审批通过 {approved}, 驳回 {rejected}")

    # ------------------------------------------------------------- 11 归还
    def seed_returns(self):
        if not self.out_txns:
            return
        k = max(1, int(len(self.out_txns) * self.args.return_ratio))
        picks = self.rng.sample(self.out_txns, k=min(k, len(self.out_txns)))
        self.log(f"归还: 抽取 {len(picks)} 条领用做全部/部分归还")
        ok = 0
        for t in picks:
            q = t["qty"]
            if q <= 0:
                continue
            # 一半全部归还, 一半部分归还 (数量 ≥2 时)
            if q >= 2 and self.rng.random() < 0.5:
                ret_q = Decimal(self.rng.randint(1, int(q) - 1))
            else:
                ret_q = q
            api = self.client_for(t["user"]) if t["user"] in self.users else self.client_for("labadmin1")
            try:
                doc = api.post("/stock/return", {"remark": "实验结束归还未用完部分",
                                                 "lines": [{"outTxnId": t["id"], "qty": float(ret_q)}]},
                               headers={"Idempotency-Key": str(uuid.uuid4())})
            except ApiError as e:
                self.warn(f"归还失败 txn={t['id']}: {e}")
                continue
            ok += 1
            e = self.exp[t["projectNo"]]
            lines = doc.get("lines") or []
            if lines:
                for ln in lines:
                    amt = money(ln["amount"]) if ln.get("amount") is not None else money(Decimal(str(ln["qty"])) * Decimal(str(ln["unitPrice"])))
                    e["ret"] += amt
            else:
                e["ret"] += money(ret_q * t["unitPrice"])
        self.counters["returns_ok"] = ok
        self.log(f"  归还成功 {ok}")

    # ------------------------------------------------------------- 12 报废
    def seed_scrap(self):
        api = self.client_for("labadmin2")
        glass = [it for it in self.items if it["_sub"] in ("玻璃器皿", "有机溶剂")]
        picks = self.rng.sample(glass, k=min(self.args.scrap_count, len(glass)))
        self.log(f"报废: {len(picks)} 笔 (玻璃器皿破损 / 试剂变质)")
        ok = 0
        for it in picks:
            try:
                batches = records(api.get("/batches", itemId=it["id"], status="ACTIVE", page=1, size=10))
            except ApiError as e:
                self.warn(f"查询批次失败: {e}")
                continue
            batches = [b for b in batches if Decimal(str(b.get("quantity", 0))) >= 1]
            if not batches:
                continue
            b = batches[0]
            reason = "实验过程破损" if it["_sub"] == "玻璃器皿" else "试剂受潮变质"
            try:
                api.post("/stock/scrap", {"reason": reason, "lines": [{"batchId": b["id"], "qty": 1, "remark": "演示数据"}]})
                ok += 1
            except ApiError as e:
                self.warn(f"报废失败: {e}")
        self.counters["scrap_ok"] = ok

    # ------------------------------------------------------------- 13 预警
    def trigger_alerts(self):
        self.log("触发预警全量扫描 (低库存 + 临期 + 过期)")
        try:
            self.client_for("labadmin1").post("/alerts/scan")
            alerts = self.client_for("labadmin1").get("/alerts", status="OPEN", page=1, size=1)
            low = self.client_for("labadmin1").get("/items", lowStock="true", page=1, size=1)
            self.log(f"  未关闭预警 {alerts.get('total') if alerts else '?'} 条; 低于安全库存材料 {low.get('total') if low else '?'} 种")
        except ApiError as e:
            self.warn(f"预警扫描失败(模块 C 未就绪?): {e}")

    # ------------------------------------------------------------- 14 期望汇总
    def write_expected(self):
        out = Path(self.args.output)
        out.parent.mkdir(parents=True, exist_ok=True)
        with out.open("w", newline="", encoding="utf-8-sig") as f:
            w = csv.writer(f)
            w.writerow(["projectNo", "projectName", "projectType", "fundCode", "txnCount", "outAmount", "returnAmount", "netAmount"])
            tot_out = tot_ret = Decimal("0")
            for pno in sorted(self.exp):
                e = self.exp[pno]
                p = self.projects.get(pno, {})
                net = e["out"] - e["ret"]
                tot_out += e["out"]
                tot_ret += e["ret"]
                w.writerow([pno, p.get("name", ""), p.get("type", ""), p.get("fundCode", ""), e["txn"],
                            f"{e['out']:.2f}", f"{e['ret']:.2f}", f"{net:.2f}"])
            w.writerow(["TOTAL", "合计", "", "", sum(e["txn"] for e in self.exp.values()),
                        f"{tot_out:.2f}", f"{tot_ret:.2f}", f"{tot_out - tot_ret:.2f}"])
        meta = {
            "generatedAt": dt.datetime.now().astimezone().isoformat(timespec="seconds"),
            "runStartedAt": self.started_at.isoformat(timespec="seconds"),
            "semesterCode": self.semester_code,
            "baseUrl": self.args.base_url,
            "randomSeed": self.args.random_seed,
            "counters": dict(self.counters),
            "note": "金额仅统计本次 seed 成功的 OUT 与 RETURN 事务; 报废不计入经费对应表",
        }
        out.with_suffix(".meta.json").write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
        self.log(f"期望汇总已写入 {out} (及 {out.with_suffix('.meta.json').name})")

    # ------------------------------------------------------------- 主流程
    def run(self):
        self.pending_docs: list = []
        self.login_admin()
        self.seed_users()
        self.seed_semester()
        self.seed_categories()
        self.seed_suppliers()
        self.seed_items()
        self.seed_projects()
        if not self.args.skip_history:
            self.seed_inbound()
            self.seed_history()       # 内部会在结束时调用 seed_approvals (仍处于临时限额窗口内)
            self.seed_returns()
            self.seed_scrap()
            self.trigger_alerts()
            self.write_expected()
        self.log("统计: " + json.dumps(dict(self.counters), ensure_ascii=False))
        if self.problems:
            self.log(f"共有 {len(self.problems)} 条非预期问题, 见上方 ⚠ 输出")
        self.log("完成 ✅  默认用户密码 Czt@2026 (stu001~stu030 / labadmin1,2 / teacher1,2 / purchaser1)")


def main() -> int:
    ap = argparse.ArgumentParser(description="材智通 演示数据生成 (REST API)")
    ap.add_argument("--base-url", default="https://localhost:8443", help="系统访问地址 (不含 /api/v1)")
    ap.add_argument("--insecure", action="store_true", help="跳过 HTTPS 证书校验 (自签证书)")
    ap.add_argument("--admin", default="admin")
    ap.add_argument("--password", default="Admin@123")
    ap.add_argument("--students", type=int, default=30)
    ap.add_argument("--out-count", type=int, default=600, help="历史领用笔数(约)")
    ap.add_argument("--days", type=int, default=90)
    ap.add_argument("--return-ratio", type=float, default=0.15, help="归还比例")
    ap.add_argument("--scrap-count", type=int, default=6)
    ap.add_argument("--random-seed", type=int, default=2026)
    ap.add_argument("--skip-history", action="store_true", help="只生成基础资料, 不生成流水")
    ap.add_argument("--output", default=str(HERE / "expected_fund_summary.csv"))
    ap.add_argument("--verbose", action="store_true")
    args = ap.parse_args()
    try:
        Seeder(args).run()
    except ApiError as e:
        print(f"\n❌ 致命错误: {e}\n   请确认服务已启动、账号密码正确, 以及接口符合 docs/API.md", file=sys.stderr)
        return 2
    except KeyboardInterrupt:
        print("\n已中断", file=sys.stderr)
        return 130
    return 0


if __name__ == "__main__":
    sys.exit(main())
