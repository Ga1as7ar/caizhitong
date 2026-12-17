#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
根据 Flyway 迁移脚本离线生成《数据库字典》Markdown。

用法:
    python3 docs/tools/gen_db_dict.py                       # 默认扫描 backend/src/main/resources/db/migration
    python3 docs/tools/gen_db_dict.py --migration-dir <目录> --output docs/数据库字典.md

支持解析 (PostgreSQL 方言, 覆盖本项目约定的写法):
    * CREATE TABLE [IF NOT EXISTS] ... ( 列定义 / 表级约束 )
    * 列尾 "-- 注释" 作为字段说明; COMMENT ON TABLE / COMMENT ON COLUMN 优先级更高
    * CREATE [UNIQUE] INDEX ... ON 表 (...) [WHERE ...]
    * ALTER TABLE ... ADD COLUMN / DROP COLUMN / ADD CONSTRAINT / ALTER COLUMN ... TYPE|SET DEFAULT|SET NOT NULL|DROP NOT NULL
    * DROP TABLE / DROP INDEX / ALTER TABLE ... RENAME
    * CREATE [OR REPLACE] [MATERIALIZED] VIEW (仅记录名称)
    * INSERT INTO 表 → 标记 "含初始数据"
迁移文件按 Flyway 版本号排序 (V1 < V2 < V10 < V20 ...), 依次应用, 得到最终结构。
仅使用 Python 标准库。
"""
from __future__ import annotations

import argparse
import datetime as _dt
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_MIGRATION_DIR = ROOT / "backend" / "src" / "main" / "resources" / "db" / "migration"
DEFAULT_OUTPUT = ROOT / "docs" / "数据库字典.md"

# 表的业务分组 (与 V1 注释分段一致); 未列出的表归入 "其他"
GROUPS: list[tuple[str, list[str]]] = [
    ("用户与权限", ["sys_user"]),
    ("基础资料", ["material_category", "supplier", "material_item", "semester", "project"]),
    ("库存业务", ["stock_batch", "stock_document", "stock_transaction", "stocktake", "stocktake_line"]),
    ("预警 / 通知 / 采购", ["stock_alert", "sys_notification", "purchase_plan", "purchase_plan_item"]),
    ("系统", ["sys_file", "audit_log", "sys_config", "doc_sequence", "backup_record"]),
]

# 常见通用字段的默认说明 (当 SQL 中没有注释时使用)
COMMON_COLUMN_DOCS = {
    "id": "主键 (自增 IDENTITY)",
    "deleted": "逻辑删除标记: 0 正常 / 1 已删除",
    "version": "乐观锁版本号",
    "created_at": "创建时间",
    "updated_at": "最后更新时间",
    "ext": "扩展属性 (JSONB)",
    "remark": "备注",
    "enabled": "是否启用",
    "name": "名称",
    "sort": "排序号 (升序)",
    "status": "状态",
    "unit": "计量单位",
    "email": "邮箱",
    "phone": "电话",
}


# 补充说明: SQL 中缺少注释的表/字段 (SQL 注释与 COMMENT ON 优先; 新迁移请直接在 SQL 中写 COMMENT ON)
TABLE_DOCS = {
    "stocktake_line": "盘点明细(每批次一行: 账面数/实盘数/差异)",
    "purchase_plan_item": "采购计划明细",
    "sys_file": "文件元数据(MinIO 对象或本地文件)",
    "sys_config": "系统参数配置(键值, 管理员可在线修改)",
    "doc_sequence": "单号序列(按前缀+日期原子递增)",
    "backup_record": "备份执行记录",
}
FIELD_DOCS = {
    "sys_user.username": "登录名 (未删除范围内唯一)",
    "sys_user.password_hash": "BCrypt 密码哈希; LDAP 用户可为空",
    "sys_user.ldap_uid": "LDAP 统一身份 uid",
    "sys_user.name": "姓名",
    "sys_user.dept": "院系/部门",
    "sys_user.student_no": "学号/工号",
    "sys_user.novice_mode": "新手模式开关 (显示操作引导)",
    "sys_user.last_login_at": "最近登录时间",
    "material_category.name": "类目名称",
    "material_category.code": "类目编码",
    "material_category.unit": "类目默认计量单位",
    "material_category.ext": "扩展属性 (如该类目材料的自定义字段模板)",
    "supplier.name": "供应商名称",
    "supplier.contact": "联系人",
    "supplier.address": "地址",
    "material_item.category_id": "所属类目 (通常为子类)",
    "material_item.name": "材料名称",
    "material_item.brand": "品牌",
    "material_item.model": "型号",
    "material_item.spec": "规格 (如 500mL/AR 级)",
    "material_item.unit_price": "参考单价 (元)",
    "material_item.supplier_id": "默认供应商",
    "material_item.image_file_id": "图片文件 → sys_file.id",
    "material_item.hazardous": "是否危化品",
    "material_item.ext": "扩展属性 (CAS 号、纯度等)",
    "semester.name": "学期名称",
    "semester.start_date": "开始日期",
    "semester.end_date": "结束日期",
    "semester.is_current": "是否当前学期",
    "project.project_no": "项目号/课程号 (经费归集口径, 未删除范围内唯一)",
    "project.name": "项目/课程名称",
    "project.course_code": "课程代码",
    "project.budget_amount": "预算金额 (元)",
    "project.start_date": "开始日期",
    "project.end_date": "结束日期",
    "stock_batch.item_id": "材料",
    "stock_batch.initial_quantity": "入库初始数量",
    "stock_batch.unit_price": "入库单价 (元), 出库金额按批次单价计算",
    "stock_batch.production_date": "生产日期",
    "stock_batch.expire_date": "有效期至 (FEFO 先到期先出)",
    "stock_batch.location": "货位",
    "stock_batch.supplier_id": "供应商",
    "stock_batch.inbound_doc_id": "来源入库单 → stock_document.id",
    "stock_document.applicant_id": "申请人/经办人",
    "stock_document.approver_id": "审批人",
    "stock_document.approved_at": "审批时间",
    "stock_document.approve_comment": "审批意见",
    "stock_document.project_no": "项目号 (经费归集)",
    "stock_document.course_code": "课程代码",
    "stock_document.semester_code": "学期编码",
    "stock_document.total_qty": "合计数量",
    "stock_document.total_amount": "合计金额 (元)",
    "stock_document.supplier_id": "供应商 (入库单)",
    "stock_transaction.doc_id": "所属单据",
    "stock_transaction.batch_id": "批次",
    "stock_transaction.item_id": "材料",
    "stock_transaction.unit_price": "单价 (取批次单价)",
    "stock_transaction.user_id": "操作人/领用人",
    "stock_transaction.project_no": "项目号 (经费归集)",
    "stock_transaction.course_code": "课程代码",
    "stock_transaction.semester_code": "学期编码",
    "stock_transaction.usage": "用途",
    "stock_transaction.create_time": "发生时间",
    "stocktake.stocktake_no": "盘点单号",
    "stocktake.title": "盘点标题",
    "stocktake.creator_id": "创建人",
    "stocktake.adjust_doc_id": "完成后生成的 ADJUST 调整单",
    "stocktake.finished_at": "完成时间",
    "stocktake_line.stocktake_id": "所属盘点单",
    "stocktake_line.batch_id": "批次",
    "stocktake_line.item_id": "材料",
    "stocktake_line.diff_qty": "差异 = 实盘 − 账面",
    "stocktake_line.checked_by": "盘点人",
    "stocktake_line.checked_at": "盘点时间",
    "stock_alert.item_id": "材料",
    "stock_alert.batch_id": "批次 (临期/过期预警)",
    "stock_alert.current_qty": "触发时数量",
    "stock_alert.threshold": "阈值 (安全库存或预警天数)",
    "stock_alert.message": "预警内容",
    "stock_alert.notified_at": "通知时间",
    "stock_alert.handled_by": "处理人",
    "stock_alert.resolved_at": "关闭时间",
    "sys_notification.user_id": "接收人",
    "sys_notification.title": "标题",
    "sys_notification.content": "内容",
    "sys_notification.link": "前端跳转链接",
    "sys_notification.is_read": "是否已读",
    "purchase_plan.plan_no": "采购计划编号",
    "purchase_plan.title": "标题",
    "purchase_plan.creator_id": "创建人 (采购员)",
    "purchase_plan.approver_id": "审批人 (教师/PI)",
    "purchase_plan.supplier_id": "供应商",
    "purchase_plan.total_amount": "合计金额 (元)",
    "purchase_plan.contract_file_id": "合同文件 → sys_file.id",
    "purchase_plan_item.plan_id": "所属采购计划",
    "purchase_plan_item.item_id": "材料",
    "purchase_plan_item.alert_id": "来源预警",
    "purchase_plan_item.qty": "采购数量",
    "purchase_plan_item.est_price": "预估单价",
    "purchase_plan_item.amount": "金额 = qty × est_price",
    "sys_file.bucket": "存储桶 (本地存储时为 local)",
    "sys_file.object_key": "对象键/相对路径",
    "sys_file.original_name": "原始文件名",
    "sys_file.content_type": "MIME 类型",
    "sys_file.size_bytes": "文件大小 (字节)",
    "sys_file.sha256": "SHA-256 摘要 (去重/防篡改)",
    "sys_file.biz_id": "业务主键",
    "sys_file.uploader_id": "上传人",
    "audit_log.user_id": "操作人 ID",
    "audit_log.username": "操作人用户名",
    "audit_log.module": "模块",
    "audit_log.action": "动作",
    "audit_log.target": "操作对象",
    "audit_log.detail": "请求参数/变更详情 (JSONB, 敏感字段脱敏)",
    "audit_log.ip": "客户端 IP (经 X-Forwarded-For)",
    "audit_log.user_agent": "客户端 UA",
    "audit_log.success": "是否成功",
    "audit_log.error_msg": "失败原因",
    "audit_log.cost_ms": "耗时 (毫秒)",
    "sys_config.config_key": "配置键",
    "sys_config.config_value": "配置值",
    "sys_config.description": "说明",
    "doc_sequence.prefix": "单号前缀 (IN/OUT/RET/SCR/ADJ/ST/PP ...)",
    "doc_sequence.seq_date": "日期",
    "doc_sequence.value": "当日当前序号",
    "backup_record.file_name": "备份文件名",
    "backup_record.size_bytes": "文件大小 (字节)",
    "backup_record.message": "结果信息/错误原因",
    "backup_record.started_at": "开始时间",
    "backup_record.finished_at": "结束时间",
}


@dataclass
class Column:
    name: str
    type: str
    nullable: bool = True
    default: str | None = None
    pk: bool = False
    unique: bool = False
    references: str | None = None
    check: str | None = None
    comment: str = ""
    source: str = ""  # 来源迁移文件


@dataclass
class Index:
    name: str
    table: str
    columns: str
    unique: bool = False
    where: str | None = None
    method: str | None = None
    source: str = ""


@dataclass
class Table:
    name: str
    columns: dict[str, Column] = field(default_factory=dict)
    constraints: list[str] = field(default_factory=list)
    comment: str = ""
    has_seed: bool = False
    source: str = ""


# ------------------------------------------------------------------ 工具函数
def flyway_version_key(path: Path) -> tuple:
    """V1__x.sql → (1,), V1_2__x.sql → (1,2); R__ 可重复脚本排在最后。"""
    m = re.match(r"^[Vv]([0-9_.]+?)__", path.name)
    if not m:
        return (float("inf"), path.name)
    parts = [int(p) for p in re.split(r"[._]", m.group(1)) if p]
    return tuple(parts) + (path.name,)


def strip_block_comments(sql: str) -> str:
    return re.sub(r"/\*.*?\*/", "", sql, flags=re.S)


def split_statements(sql: str) -> list[str]:
    """按分号切分语句, 忽略字符串、$$ 块与行注释中的分号; 保留行注释 (用于提取字段说明)。"""
    stmts, buf = [], []
    i, n = 0, len(sql)
    in_str = False
    dollar: str | None = None
    while i < n:
        c = sql[i]
        if dollar:
            if sql.startswith(dollar, i):
                buf.append(dollar)
                i += len(dollar)
                dollar = None
                continue
            buf.append(c)
            i += 1
            continue
        if in_str:
            buf.append(c)
            if c == "'":
                if i + 1 < n and sql[i + 1] == "'":
                    buf.append("'")
                    i += 2
                    continue
                in_str = False
            i += 1
            continue
        if c == "-" and sql.startswith("--", i):
            j = sql.find("\n", i)
            j = n if j < 0 else j
            buf.append(sql[i:j])
            i = j
            continue
        if c == "'":
            in_str = True
            buf.append(c)
            i += 1
            continue
        if c == "$":
            m = re.match(r"\$[A-Za-z_]*\$", sql[i:])
            if m:
                dollar = m.group(0)
                buf.append(dollar)
                i += len(dollar)
                continue
        if c == ";":
            stmts.append("".join(buf))
            buf = []
            i += 1
            continue
        buf.append(c)
        i += 1
    tail = "".join(buf)
    if tail.strip():
        stmts.append(tail)
    return stmts


def strip_line_comments(s: str) -> str:
    out = []
    for line in s.splitlines():
        out.append(_split_code_comment(line)[0])
    return "\n".join(out)


def _split_code_comment(line: str) -> tuple[str, str]:
    """把一行拆成 (代码, 行尾注释), 忽略字符串内的 --。"""
    in_str = False
    for i, ch in enumerate(line):
        if ch == "'":
            in_str = not in_str
        elif not in_str and line.startswith("--", i):
            return line[:i], line[i + 2:].strip()
    return line, ""


def split_top_level(body: str) -> list[tuple[str, str]]:
    """按顶层逗号切分 CREATE TABLE 括号内的定义, 返回 [(定义文本, 行尾注释)]。"""
    items: list[tuple[str, str]] = []
    depth = 0
    cur: list[str] = []
    cur_comment = ""
    pending_comment_for_prev = None
    for raw_line in body.splitlines():
        code, comment = _split_code_comment(raw_line)
        if not code.strip() and comment:
            # 独立注释行: 作为分组说明, 忽略
            continue
        segment_start = 0
        in_str = False
        for i, ch in enumerate(code):
            if ch == "'":
                in_str = not in_str
            if in_str:
                continue
            if ch == "(":
                depth += 1
            elif ch == ")":
                depth -= 1
            elif ch == "," and depth == 0:
                cur.append(code[segment_start:i])
                text = " ".join("".join(cur).split())
                if text:
                    items.append((text, cur_comment))
                    pending_comment_for_prev = len(items) - 1
                cur, cur_comment = [], ""
                segment_start = i + 1
        rest = code[segment_start:]
        if rest.strip():
            cur.append(rest + " ")
            if comment:
                cur_comment = comment
        elif comment and pending_comment_for_prev is not None and not "".join(cur).strip():
            # 形如 "col TYPE,   -- 注释": 注释属于刚结束的列
            t, c = items[pending_comment_for_prev]
            if not c:
                items[pending_comment_for_prev] = (t, comment)
    text = " ".join("".join(cur).split())
    if text:
        items.append((text, cur_comment))
    return items


def unquote(ident: str) -> str:
    ident = ident.strip()
    if "." in ident and not ident.startswith('"'):
        ident = ident.split(".")[-1]
    return ident.strip('"').lower()


CONSTRAINT_KEYWORDS = ("CONSTRAINT", "PRIMARY", "UNIQUE", "CHECK", "FOREIGN", "EXCLUDE")
TYPE_STOP = re.compile(
    r"\s+(NOT\s+NULL|NULL|DEFAULT|PRIMARY\s+KEY|UNIQUE|REFERENCES|CHECK|CONSTRAINT|GENERATED|COLLATE)\b", re.I)


def parse_column(defn: str, comment: str, source: str) -> Column:
    m = re.match(r'^("?[\w]+"?)\s+(.*)$', defn, re.S)
    name = unquote(m.group(1))
    rest = m.group(2).strip()
    sm = TYPE_STOP.search(" " + rest)
    if sm:
        col_type = (" " + rest)[: sm.start()].strip()
        tail = (" " + rest)[sm.start():]
    else:
        col_type, tail = rest, ""
    col = Column(name=name, type=col_type.upper().replace(" (", "("), comment=comment, source=source)
    up = tail.upper()
    if re.search(r"\bNOT\s+NULL\b", up):
        col.nullable = False
    if re.search(r"\bPRIMARY\s+KEY\b", up):
        col.pk = True
        col.nullable = False
    if re.search(r"\bUNIQUE\b", up):
        col.unique = True
    gm = re.search(r"\bGENERATED\s+(BY\s+DEFAULT|ALWAYS)\s+AS\s+IDENTITY", tail, re.I)
    if gm:
        col.default = "IDENTITY"
        col.nullable = False
    dm = None if gm else re.search(
        r"\bDEFAULT\s+(.+?)(?=\s+(NOT\s+NULL|NULL|PRIMARY|UNIQUE|REFERENCES|CHECK|CONSTRAINT)\b|$)", tail, re.I | re.S)
    if dm:
        col.default = dm.group(1).strip()
    rm = re.search(r"\bREFERENCES\s+(\"?[\w.]+\"?)\s*(\(([^)]*)\))?([^,]*)", tail, re.I)
    if rm:
        ref = unquote(rm.group(1))
        ref_col = rm.group(3).strip() if rm.group(3) else "id"
        extra = " ".join(rm.group(4).split()) if rm.group(4) else ""
        on = re.findall(r"ON\s+(DELETE|UPDATE)\s+(CASCADE|SET\s+NULL|RESTRICT|NO\s+ACTION|SET\s+DEFAULT)", extra, re.I)
        col.references = f"{ref}({ref_col})" + ("".join(f" ON {a.upper()} {b.upper()}" for a, b in on))
    cm = re.search(r"\bCHECK\s*(\(.*\))", tail, re.I | re.S)
    if cm:
        col.check = cm.group(1)
    return col


def extract_paren_block(s: str, start: int) -> tuple[str, int]:
    """s[start] 为 '(' , 返回 (括号内文本, 右括号之后的位置)。"""
    depth, i, in_str = 0, start, False
    while i < len(s):
        ch = s[i]
        if ch == "'":
            in_str = not in_str
        elif not in_str:
            if ch == "(":
                depth += 1
            elif ch == ")":
                depth -= 1
                if depth == 0:
                    return s[start + 1: i], i + 1
        i += 1
    raise ValueError("括号不匹配")


# ------------------------------------------------------------------ 迁移应用
class Schema:
    def __init__(self) -> None:
        self.tables: dict[str, Table] = {}
        self.indexes: dict[str, Index] = {}
        self.views: dict[str, str] = {}
        self.migrations: list[str] = []
        self.warnings: list[str] = []

    def table(self, name: str) -> Table | None:
        return self.tables.get(name)

    def apply(self, stmt_raw: str, source: str) -> None:
        stmt = stmt_raw.strip()
        if not stmt:
            return
        flat = " ".join(strip_line_comments(stmt).split())
        if not flat:
            return
        up = flat.upper()

        if re.match(r"^CREATE\s+(UNLOGGED\s+)?TABLE", up):
            self._create_table(stmt, flat, source)
        elif re.match(r"^CREATE\s+(UNIQUE\s+)?INDEX", up):
            self._create_index(flat, source)
        elif up.startswith("COMMENT ON TABLE"):
            m = re.match(r"COMMENT ON TABLE\s+(\S+)\s+IS\s+'(.*)'$", flat, re.I | re.S)
            if m and (t := self.table(unquote(m.group(1)))):
                t.comment = m.group(2).replace("''", "'")
        elif up.startswith("COMMENT ON COLUMN"):
            m = re.match(r"COMMENT ON COLUMN\s+(\S+)\.(\S+)\s+IS\s+'(.*)'$", flat, re.I | re.S)
            if m and (t := self.table(unquote(m.group(1)))):
                c = t.columns.get(unquote(m.group(2)))
                if c:
                    c.comment = m.group(3).replace("''", "'")
        elif up.startswith("ALTER TABLE"):
            self._alter_table(stmt, flat, source)
        elif up.startswith("DROP TABLE"):
            for name in re.sub(r"(?i)^DROP TABLE\s+(IF EXISTS\s+)?", "", flat).split(","):
                n = unquote(name.split()[0])
                self.tables.pop(n, None)
                for k in [k for k, v in self.indexes.items() if v.table == n]:
                    self.indexes.pop(k)
        elif up.startswith("DROP INDEX"):
            for name in re.sub(r"(?i)^DROP INDEX\s+(CONCURRENTLY\s+)?(IF EXISTS\s+)?", "", flat).split(","):
                self.indexes.pop(unquote(name.split()[0]), None)
        elif re.match(r"^CREATE\s+(OR\s+REPLACE\s+)?(MATERIALIZED\s+)?VIEW", up):
            m = re.match(r"^CREATE\s+(?:OR\s+REPLACE\s+)?(MATERIALIZED\s+)?VIEW\s+(?:IF NOT EXISTS\s+)?(\S+)",
                         flat, re.I)
            if m:
                self.views[unquote(m.group(2))] = ("物化视图" if m.group(1) else "视图") + f" ({source})"
        elif up.startswith("INSERT INTO"):
            m = re.match(r"INSERT INTO\s+(\S+)", flat, re.I)
            if m and (t := self.table(unquote(m.group(1).split("(")[0]))):
                t.has_seed = True

    def _create_table(self, stmt: str, flat: str, source: str) -> None:
        m = re.match(r"^CREATE\s+(?:UNLOGGED\s+)?TABLE\s+(?:IF\s+NOT\s+EXISTS\s+)?(\"?[\w.]+\"?)\s*\(",
                     flat, re.I)
        if not m:
            self.warnings.append(f"{source}: 无法解析 CREATE TABLE: {flat[:60]}")
            return
        name = unquote(m.group(1))
        # 在原始文本(含注释)中定位括号体
        om = re.search(r"\(", stmt[re.search(r"(?i)TABLE", stmt).end():])
        start = re.search(r"(?i)TABLE", stmt).end() + om.start()
        body, _ = extract_paren_block(stmt, start)
        table = Table(name=name, source=source)
        for defn, comment in split_top_level(body):
            first = defn.split()[0].upper()
            if first in CONSTRAINT_KEYWORDS:
                table.constraints.append(defn)
                self._apply_table_constraint(table, defn)
            else:
                col = parse_column(defn, comment, source)
                table.columns[col.name] = col
        self.tables[name] = table

    def _apply_table_constraint(self, table: Table, defn: str) -> None:
        pk = re.search(r"PRIMARY\s+KEY\s*\(([^)]*)\)", defn, re.I)
        if pk:
            for c in pk.group(1).split(","):
                if (col := table.columns.get(unquote(c))):
                    col.pk = True
                    col.nullable = False
        uq = re.match(r"(?:CONSTRAINT\s+\S+\s+)?UNIQUE\s*\(([^)]*)\)", defn, re.I)
        if uq:
            cols = [unquote(c) for c in uq.group(1).split(",")]
            if len(cols) == 1 and (col := table.columns.get(cols[0])):
                col.unique = True
        fk = re.search(r"FOREIGN\s+KEY\s*\(([^)]*)\)\s*REFERENCES\s+(\S+?)\s*\(([^)]*)\)", defn, re.I)
        if fk:
            cols = [unquote(c) for c in fk.group(1).split(",")]
            if len(cols) == 1 and (col := table.columns.get(cols[0])):
                col.references = f"{unquote(fk.group(2))}({fk.group(3).strip()})"

    def _create_index(self, flat: str, source: str) -> None:
        m = re.match(
            r"^CREATE\s+(UNIQUE\s+)?INDEX\s+(?:CONCURRENTLY\s+)?(?:IF\s+NOT\s+EXISTS\s+)?(\S+)\s+ON\s+(?:ONLY\s+)?(\S+)"
            r"\s*(?:USING\s+(\w+)\s*)?(\(.*)$", flat, re.I | re.S)
        if not m:
            self.warnings.append(f"{source}: 无法解析 CREATE INDEX: {flat[:80]}")
            return
        rest = m.group(5)
        cols, after = extract_paren_block(rest, 0)
        where = None
        wm = re.search(r"\bWHERE\s+(.*)$", rest[after:], re.I | re.S)
        if wm:
            where = wm.group(1).strip()
        idx = Index(name=unquote(m.group(2)), table=unquote(m.group(3)), columns=" ".join(cols.split()),
                    unique=bool(m.group(1)), where=where, method=(m.group(4) or None), source=source)
        self.indexes[idx.name] = idx

    def _alter_table(self, stmt: str, flat: str, source: str) -> None:
        m = re.match(r"^ALTER TABLE\s+(?:IF EXISTS\s+)?(?:ONLY\s+)?(\"?[\w.]+\"?)\s+(.*)$", flat, re.I | re.S)
        if not m:
            return
        tname = unquote(m.group(1))
        t = self.table(tname)
        actions_text = m.group(2)
        rn = re.match(r"RENAME\s+TO\s+(\S+)$", actions_text, re.I)
        if rn and t:
            new = unquote(rn.group(1))
            t.name = new
            self.tables[new] = self.tables.pop(tname)
            for idx in self.indexes.values():
                if idx.table == tname:
                    idx.table = new
            return
        if not t:
            self.warnings.append(f"{source}: ALTER TABLE 未知表 {tname}")
            return
        rc = re.match(r"RENAME\s+(?:COLUMN\s+)?(\S+)\s+TO\s+(\S+)$", actions_text, re.I)
        if rc:
            old, new = unquote(rc.group(1)), unquote(rc.group(2))
            if old in t.columns:
                col = t.columns.pop(old)
                col.name = new
                t.columns[new] = col
            return
        # 用原始语句(含行尾注释)切分多个 action, 以便 ADD COLUMN 也能带注释
        raw_actions = re.sub(r"(?is)^\s*ALTER\s+TABLE\s+(?:IF\s+EXISTS\s+)?(?:ONLY\s+)?\S+", "", stmt)
        for action, comment in split_top_level(raw_actions):
            a = action.strip()
            au = a.upper()
            if au.startswith("ADD COLUMN") or (au.startswith("ADD ") and not re.match(
                    r"ADD\s+(CONSTRAINT|PRIMARY|UNIQUE|CHECK|FOREIGN|EXCLUDE)\b", au)):
                defn = re.sub(r"(?i)^ADD\s+(COLUMN\s+)?(IF\s+NOT\s+EXISTS\s+)?", "", a)
                col = parse_column(defn, comment, source)
                t.columns[col.name] = col
            elif re.match(r"ADD\s+(CONSTRAINT|PRIMARY|UNIQUE|CHECK|FOREIGN|EXCLUDE)\b", au):
                defn = a[3:].strip()
                t.constraints.append(defn)
                self._apply_table_constraint(t, defn)
            elif au.startswith("DROP COLUMN"):
                n = unquote(re.sub(r"(?i)^DROP COLUMN\s+(IF EXISTS\s+)?", "", a).split()[0])
                t.columns.pop(n, None)
            elif au.startswith("DROP CONSTRAINT"):
                n = re.sub(r"(?i)^DROP CONSTRAINT\s+(IF EXISTS\s+)?", "", a).split()[0]
                t.constraints = [c for c in t.constraints if not re.match(rf"CONSTRAINT\s+{re.escape(n)}\b", c, re.I)]
            elif au.startswith("ALTER "):
                am = re.match(r"ALTER\s+(?:COLUMN\s+)?(\S+)\s+(.*)$", a, re.I)
                if not am:
                    continue
                col = t.columns.get(unquote(am.group(1)))
                if not col:
                    continue
                op = am.group(2)
                opu = op.upper()
                if opu.startswith("TYPE") or opu.startswith("SET DATA TYPE"):
                    col.type = re.sub(r"(?i)^(SET\s+DATA\s+)?TYPE\s+", "", op).split(" USING ")[0].strip().upper()
                elif opu.startswith("SET DEFAULT"):
                    col.default = op[len("SET DEFAULT"):].strip()
                elif opu.startswith("DROP DEFAULT"):
                    col.default = None
                elif opu.startswith("SET NOT NULL"):
                    col.nullable = False
                elif opu.startswith("DROP NOT NULL"):
                    col.nullable = True


# ------------------------------------------------------------------ 渲染
def md_escape(s: str | None) -> str:
    if not s:
        return ""
    return s.replace("|", "\\|").replace("\n", " ")


def render(schema: Schema, migration_dir: Path) -> str:
    for t in schema.tables.values():
        if not t.comment:
            t.comment = TABLE_DOCS.get(t.name, "")
    out: list[str] = []
    now = _dt.datetime.now().strftime("%Y-%m-%d %H:%M")
    out.append("# 材智通 数据库字典\n")
    out.append("> 本文档由 `docs/tools/gen_db_dict.py` 根据 Flyway 迁移脚本**自动生成**，请勿手工修改；"
               "结构变更后执行 `make docs` 重新生成。\n")
    out.append(f"> 生成时间：{now}　数据库：PostgreSQL 15　迁移目录：`{migration_dir.relative_to(ROOT) if migration_dir.is_relative_to(ROOT) else migration_dir}`\n")
    out.append(f"> 已应用迁移：{', '.join(f'`{m}`' for m in schema.migrations) or '无'}\n")
    out.append("")
    out.append("## 通用约定\n")
    out.append("| 约定 | 说明 |")
    out.append("|---|---|")
    out.append("| 主键 | `BIGINT GENERATED BY DEFAULT AS IDENTITY`（表中记为 `IDENTITY`） |")
    out.append("| 时间 | `TIMESTAMPTZ`（带时区，应用时区 Asia/Shanghai）；日期 `DATE` |")
    out.append("| 数量 / 金额 | 数量 `NUMERIC(14,3)`，金额 `NUMERIC(14,2)` |")
    out.append("| 逻辑删除 | `deleted` 0 正常 / 1 删除；唯一索引均带 `WHERE deleted = 0` 部分条件 |")
    out.append("| 乐观锁 | `version` 字段（MyBatis-Plus `@Version`） |")
    out.append("| 扩展属性 | `ext JSONB` |")
    out.append("| 迁移版本号段 | V1~V9 公共/骨架，V10~19 基础资料，V20~29 库存业务，V30~39 预警/报表/采购，V90~99 部署/演示数据 |")
    out.append("")

    # 分组
    grouped: list[tuple[str, list[Table]]] = []
    seen: set[str] = set()
    for gname, names in GROUPS:
        ts = [schema.tables[n] for n in names if n in schema.tables]
        seen.update(t.name for t in ts)
        if ts:
            grouped.append((gname, ts))
    others = [t for n, t in schema.tables.items() if n not in seen]
    if others:
        grouped.append(("其他（后续迁移新增）", others))

    # 总览
    out.append("## 表清单\n")
    out.append("| # | 分组 | 表名 | 说明 | 字段数 | 索引数 | 来源 |")
    out.append("|---|---|---|---|---|---|---|")
    i = 0
    for gname, ts in grouped:
        for t in ts:
            i += 1
            nidx = sum(1 for x in schema.indexes.values() if x.table == t.name)
            out.append(f"| {i} | {gname} | [`{t.name}`](#{t.name}) | {md_escape(t.comment)} | {len(t.columns)} | {nidx} | `{t.source}` |")
    if schema.views:
        out.append("")
        out.append("**视图**：" + "，".join(f"`{v}`（{d}）" for v, d in schema.views.items()))
    out.append("")

    # ER 关系 (Mermaid)
    rels = []
    for t in schema.tables.values():
        for c in t.columns.values():
            if c.references:
                ref_table = c.references.split("(")[0]
                if ref_table in schema.tables:
                    rels.append(f"    {ref_table} ||--o{{ {t.name} : \"{c.name}\"")
    if rels:
        out.append("## 外键关系图\n")
        out.append("```mermaid")
        out.append("erDiagram")
        out.extend(sorted(set(rels)))
        out.append("```")
        out.append("")
        out.append("> 另有若干“软关联”字段未建外键（如 `stock_transaction.category_id`、`stock_document.ref_doc_id`、"
                   "`stock_alert.batch_id`、`material_item.image_file_id` 等），用于冗余查询或避免级联锁，详见各表说明。\n")

    # 明细
    for gname, ts in grouped:
        out.append(f"## {gname}\n")
        for t in ts:
            out.append(f'<a id="{t.name}"></a>\n')
            out.append(f"### {t.name}" + (f" — {t.comment}" if t.comment else "") + "\n")
            meta = [f"来源：`{t.source}`"]
            if t.has_seed:
                meta.append("含初始数据（迁移脚本中 INSERT）")
            out.append("　".join(meta) + "\n")
            out.append("| # | 字段 | 类型 | 可空 | 默认值 | 键/约束 | 说明 |")
            out.append("|---|---|---|---|---|---|---|")
            for j, c in enumerate(t.columns.values(), 1):
                keys = []
                if c.pk:
                    keys.append("PK")
                if c.unique:
                    keys.append("UNIQUE")
                if c.references:
                    keys.append(f"FK → {c.references}")
                if c.check:
                    keys.append(f"CHECK {c.check}")
                desc = c.comment or FIELD_DOCS.get(f"{t.name}.{c.name}") or COMMON_COLUMN_DOCS.get(c.name, "")
                if c.source and c.source != t.source:
                    desc = (desc + " " if desc else "") + f"（{c.source} 新增）"
                out.append(
                    f"| {j} | `{c.name}` | {md_escape(c.type)} | {'是' if c.nullable else '否'} | "
                    f"{md_escape('`' + c.default + '`' if c.default else '')} | {md_escape('<br>'.join(keys))} | {md_escape(desc)} |")
            out.append("")
            if t.constraints:
                out.append("**表级约束**\n")
                for cons in t.constraints:
                    out.append(f"- `{cons}`")
                out.append("")
            idxs = [x for x in schema.indexes.values() if x.table == t.name]
            if idxs:
                out.append("**索引**\n")
                out.append("| 索引名 | 类型 | 字段/表达式 | 条件(部分索引) |")
                out.append("|---|---|---|---|")
                for x in idxs:
                    kind = ("唯一" if x.unique else "普通") + (f"/{x.method}" if x.method else "")
                    out.append(f"| `{x.name}` | {kind} | `{md_escape(x.columns)}` | {md_escape('`' + x.where + '`' if x.where else '')} |")
                out.append("")
    if schema.warnings:
        out.append("## 生成警告\n")
        for w in schema.warnings:
            out.append(f"- {md_escape(w)}")
        out.append("")
    return "\n".join(out).rstrip() + "\n"


def build_schema(migration_dir: Path) -> Schema:
    files = sorted([p for p in migration_dir.glob("*.sql") if p.is_file()], key=flyway_version_key)
    if not files:
        raise SystemExit(f"未在 {migration_dir} 找到 .sql 迁移文件")
    schema = Schema()
    for f in files:
        schema.migrations.append(f.name)
        sql = strip_block_comments(f.read_text(encoding="utf-8"))
        for stmt in split_statements(sql):
            try:
                schema.apply(stmt, f.name)
            except Exception as e:  # 单条解析失败不影响整体
                schema.warnings.append(f"{f.name}: 解析失败 {type(e).__name__}: {e}")
    return schema


def main() -> int:
    ap = argparse.ArgumentParser(description="根据 Flyway 迁移脚本生成数据库字典 Markdown")
    ap.add_argument("--migration-dir", type=Path, default=DEFAULT_MIGRATION_DIR)
    ap.add_argument("--output", type=Path, default=DEFAULT_OUTPUT)
    ap.add_argument("--stdout", action="store_true", help="输出到标准输出而非文件")
    args = ap.parse_args()
    schema = build_schema(args.migration_dir.resolve())
    md = render(schema, args.migration_dir.resolve())
    if args.stdout:
        sys.stdout.write(md)
    else:
        args.output.write_text(md, encoding="utf-8")
        print(f"已生成 {args.output}：{len(schema.tables)} 张表，{len(schema.indexes)} 个索引，"
              f"迁移 {len(schema.migrations)} 个" + (f"，警告 {len(schema.warnings)} 条" if schema.warnings else ""))
    return 0


if __name__ == "__main__":
    sys.exit(main())
