#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
材智通 查询类接口基准脚本(仅 Python3 标准库)。

用途: 逐个 GET 调用 docs/API.md 中的查询类接口(列表/详情/报表预览/导出/仪表盘/预警/通知/审计等),
     以多种角色(管理员/教师/实验员/采购员/学生/压测热点学生)登录, 带常见筛选参数与大页码,
     每个接口串行跑 N 次取 p50/p95, 输出表格并标注超过阈值(默认 200ms)的接口。

用法:
  python3 loadtest/api-bench.py                                   # 默认 http://localhost:18090, 每接口 5 次
  python3 loadtest/api-bench.py --base http://localhost:18090 -n 10 --json out.json
  python3 loadtest/api-bench.py --only 'report|dashboard'         # 只跑名称匹配正则的用例
  python3 loadtest/api-bench.py --compare baseline.json           # 与上次结果对比(输出前后 p50/p95)
  python3 loadtest/api-bench.py --markdown                        # 以 Markdown 表格输出

说明:
  * 每个用例先预热 1 次(不计时, 用于 JIT/连接/缓存预热; 用 --no-warmup 关闭), 然后计时 N 次;
    带 30s 缓存的仪表盘接口在预热后命中缓存, 这正是线上真实体验; 需要看冷查询请用 --no-warmup -n 1。
  * 导出类(xlsx/pdf)接口会读完整响应体, 计时包含服务端生成 + 传输。
  * heavy 用例(全量明细导出)默认只跑 min(N, 2) 次, 避免基准时间过长。
  * 账号默认密码: admin/Admin@123, 其余 Czt@2026 (可用环境变量 ADMIN_PASSWORD / USER_PASSWORD 覆盖)。
"""
import argparse
import json
import os
import re
import statistics
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

DEFAULT_BASE = os.environ.get("BASE_URL", "http://localhost:18090")
ADMIN_PASSWORD = os.environ.get("ADMIN_PASSWORD", "Admin@123")
USER_PASSWORD = os.environ.get("USER_PASSWORD", "Czt@2026")

ACCOUNTS = {
    "admin": ("admin", ADMIN_PASSWORD),
    "teacher": ("teacher1", USER_PASSWORD),
    "labadmin": ("labadmin1", USER_PASSWORD),
    "purchaser": ("purchaser1", USER_PASSWORD),
    "student": ("stu001", USER_PASSWORD),
    "hotstu": ("lt_stu001", USER_PASSWORD),  # 压测热点学生(上万条流水)
}


class Client:
    def __init__(self, base, timeout=300):
        self.base = base.rstrip("/")
        self.timeout = timeout
        self.tokens = {}

    def _req(self, method, path, token=None, body=None):
        url = self.base + "/api/v1" + path
        data = None
        headers = {"Accept": "application/json, */*", "Accept-Encoding": "identity"}
        if body is not None:
            data = json.dumps(body).encode()
            headers["Content-Type"] = "application/json"
        if token:
            headers["Authorization"] = "Bearer " + token
        req = urllib.request.Request(url, data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as r:
                return r.status, r.read(), r.headers.get("Content-Type", "")
        except urllib.error.HTTPError as e:
            return e.code, e.read(), e.headers.get("Content-Type", "")

    def login(self, role):
        if role in self.tokens:
            return self.tokens[role]
        username, password = ACCOUNTS[role]
        st, body, _ = self._req("POST", "/auth/login", body={"username": username, "password": password})
        if st != 200:
            raise RuntimeError(f"登录失败 {username}: HTTP {st} {body[:200]!r}")
        self.tokens[role] = json.loads(body)["data"]["accessToken"]
        return self.tokens[role]

    def get_json(self, role, path):
        st, body, _ = self._req("GET", path, token=self.login(role))
        if st != 200:
            raise RuntimeError(f"GET {path} 失败: HTTP {st} {body[:200]!r}")
        return json.loads(body)["data"]

    def timed_get(self, role, path):
        token = self.login(role)
        t0 = time.perf_counter()
        st, body, ctype = self._req("GET", path, token=token)
        ms = (time.perf_counter() - t0) * 1000
        ok = st == 200
        if ok and "json" in ctype:
            try:
                ok = json.loads(body).get("code") == 0
            except ValueError:
                ok = False
        return ms, st, len(body), ok


def q(**kw):
    """构造查询串, 忽略 None。"""
    return "?" + urllib.parse.urlencode({k: v for k, v in kw.items() if v is not None}) if kw else ""


def discover(c):
    """通过接口发现基准所需的样本 ID(不直连数据库, 适用于任何环境)。"""
    ctx = {}
    me = c.get_json("hotstu", "/auth/me")
    ctx["hot_uid"] = me["id"]
    items = c.get_json("admin", "/items?size=500")["records"]
    ctx["item_id"] = items[0]["id"]
    # 流水最多的材料: 取压测材料(名称含“压测”), 否则第一个
    hot = [i for i in items if "压测" in (i.get("name") or "")]
    ctx["hot_item_id"] = (hot or items)[0]["id"]
    cats = c.get_json("admin", "/categories/tree")
    ctx["cat_id"] = cats[0]["id"]
    batches = c.get_json("admin", f"/batches?itemId={ctx['hot_item_id']}&size=1")["records"]
    ctx["hot_batch_id"] = batches[0]["id"] if batches else c.get_json("admin", "/batches?size=1")["records"][0]["id"]
    ctx["batch_id"] = c.get_json("admin", "/batches?size=1")["records"][0]["id"]
    docs = c.get_json("hotstu", "/stock/documents?size=1")["records"]
    ctx["hot_doc_id"] = docs[0]["id"]
    projects = c.get_json("admin", "/projects?size=50")["records"]
    ctx["project_id"] = projects[0]["id"]
    nos = [p["projectNo"] for p in projects]
    ctx["hot_project"] = "LT-PRESSURE-001" if "LT-PRESSURE-001" in nos else nos[0]
    ctx["small_project"] = next((n for n in nos if n != ctx["hot_project"]), nos[0])
    sem = c.get_json("admin", "/semesters/current")
    ctx["semester"] = sem["code"] if sem else None
    users = c.get_json("admin", "/users?size=1")["records"]
    ctx["user_id"] = users[0]["id"]
    ctx["stu_uid"] = c.get_json("student", "/auth/me")["id"]
    pps = c.get_json("purchaser", "/purchase-plans?size=1")["records"]
    ctx["pp_id"] = pps[0]["id"] if pps else None
    sts = c.get_json("labadmin", "/stocktakes?size=1")["records"]
    ctx["st_id"] = sts[0]["id"] if sts else None
    return ctx


def cases(ctx):
    """(名称, 角色, 路径, 是否 heavy)。"""
    sem = ctx["semester"]
    C = []

    def add(name, role, path, heavy=False):
        C.append((name, role, path, heavy))

    # §1 认证
    add("auth/me", "hotstu", "/auth/me")
    # §2 用户
    add("users 列表", "admin", "/users?page=1&size=20")
    add("users 关键字+角色", "admin", "/users" + q(keyword="stu", role="STUDENT", page=1, size=20))
    add("users/{id}", "admin", f"/users/{ctx['user_id']}")
    add("users/options", "teacher", "/users/options?role=STUDENT&keyword=stu")
    # §3 类目
    add("categories/tree", "student", "/categories/tree")
    add("categories/{id}", "student", f"/categories/{ctx['cat_id']}")
    # §4 材料
    add("items 列表", "student", "/items?page=1&size=20")
    add("items size=500", "student", "/items?page=1&size=500")
    add("items 类目子树+低库存", "student", "/items" + q(categoryId=ctx["cat_id"], lowStock="true", size=20))
    add("items 关键字", "student", "/items" + q(keyword="乙醇", size=20))
    add("items/{id}(含批次)", "student", f"/items/{ctx['hot_item_id']}")
    # §5 项目/学期/供应商
    add("projects 列表(usedAmount)", "teacher", "/projects?page=1&size=20")
    add("projects/{id}", "teacher", f"/projects/{ctx['project_id']}")
    add("projects/options", "student", "/projects/options?keyword=K")
    add("semesters", "student", "/semesters")
    add("semesters/current", "student", "/semesters/current")
    add("suppliers 列表", "student", "/suppliers?page=1&size=20")
    add("suppliers/options", "student", "/suppliers/options")
    # §6 审计/配置
    add("audit-logs 默认", "admin", "/audit-logs?page=1&size=20")
    add("audit-logs 第500页", "admin", "/audit-logs?page=500&size=20")
    add("audit-logs module+action", "admin", "/audit-logs" + q(module="AUTH", action="LOGIN", size=20))
    add("audit-logs module=STOCK", "admin", "/audit-logs" + q(module="STOCK", size=20))
    add("audit-logs userId", "admin", "/audit-logs" + q(userId=ctx["hot_uid"], size=20))
    add("audit-logs success=false", "admin", "/audit-logs" + q(success="false", size=20))
    add("audit-logs 时间范围", "admin", "/audit-logs" + q(**{"from": "2026-11-01", "to": "2026-11-30"}, size=20))
    add("audit-logs 关键字", "admin", "/audit-logs" + q(keyword="admin", size=20))
    add("system/configs", "admin", "/system/configs")
    # §7 扫码
    add("scan/resolve 批次", "student", "/scan/resolve" + q(code="CZT:B:B261110-00001"))
    # §8 批次
    add("batches 列表", "student", "/batches?page=1&size=20")
    add("batches itemId+status", "student", "/batches" + q(itemId=ctx["hot_item_id"], status="ACTIVE", size=20))
    add("batches expireBefore", "student", "/batches" + q(expireBefore="2027-12-31", size=20))
    add("batches/{id}", "student", f"/batches/{ctx['batch_id']}")
    add("batches/{id}/transactions(管理员)", "admin", f"/batches/{ctx['hot_batch_id']}/transactions")
    add("batches/{id}/transactions(热点学生)", "hotstu", f"/batches/{ctx['hot_batch_id']}/transactions")
    # §11 审批
    add("stock/approvals(教师)", "teacher", "/stock/approvals?page=1&size=20")
    add("stock/approvals(管理员)", "admin", "/stock/approvals?page=1&size=20")
    # §12 可归还
    add("stock/returnable(热点学生)", "hotstu", "/stock/returnable?page=1&size=20")
    add("stock/returnable 关键字", "hotstu", "/stock/returnable" + q(keyword="压测", size=20))
    add("stock/returnable(普通学生)", "student", "/stock/returnable?page=1&size=20")
    # §14 单据
    add("documents(管理员)", "admin", "/stock/documents?page=1&size=20")
    add("documents 第1000页", "admin", "/stock/documents?page=1000&size=20")
    add("documents docType=IN", "admin", "/stock/documents" + q(docType="IN", size=20))
    add("documents status=PENDING", "admin", "/stock/documents" + q(status="PENDING_APPROVAL", size=20))
    add("documents projectNo(热点)", "admin", "/stock/documents" + q(projectNo=ctx["hot_project"], size=20))
    add("documents projectNo(小)", "admin", "/stock/documents" + q(projectNo=ctx["small_project"], size=20))
    add("documents 时间范围", "admin", "/stock/documents" + q(**{"from": "2026-11-01", "to": "2026-11-30"}, size=20))
    add("documents 关键字", "admin", "/stock/documents" + q(keyword="RET", size=20))
    add("documents applicantId", "admin", "/stock/documents" + q(applicantId=ctx["hot_uid"], size=20))
    add("documents(热点学生 mine)", "hotstu", "/stock/documents?page=1&size=20")
    add("documents/{id}", "hotstu", f"/stock/documents/{ctx['hot_doc_id']}")
    # §14 流水
    add("transactions(管理员)", "admin", "/stock/transactions?page=1&size=20")
    add("transactions 第1000页", "admin", "/stock/transactions?page=1000&size=20")
    add("transactions txnType=RETURN", "admin", "/stock/transactions" + q(txnType="RETURN", size=20))
    add("transactions txnType=OUT", "admin", "/stock/transactions" + q(txnType="OUT", size=20))
    add("transactions itemId", "admin", "/stock/transactions" + q(itemId=ctx["hot_item_id"], size=20))
    add("transactions projectNo(热点)", "admin", "/stock/transactions" + q(projectNo=ctx["hot_project"], size=20))
    add("transactions projectNo(小)", "admin", "/stock/transactions" + q(projectNo=ctx["small_project"], size=20))
    add("transactions semesterCode", "admin", "/stock/transactions" + q(semesterCode=sem, size=20))
    add("transactions 时间范围", "admin", "/stock/transactions" + q(**{"from": "2026-11-01", "to": "2026-11-30"}, size=20))
    add("transactions(热点学生 mine)", "hotstu", "/stock/transactions?mine=true&page=1&size=20")
    add("transactions(热点学生)第300页", "hotstu", "/stock/transactions?mine=true&page=300&size=20")
    add("transactions(普通学生)", "student", "/stock/transactions?mine=true&page=1&size=20")
    # §15 盘点
    add("stocktakes", "labadmin", "/stocktakes?page=1&size=20")
    if ctx.get("st_id"):
        add("stocktakes/{id}", "labadmin", f"/stocktakes/{ctx['st_id']}")
    # §17 单据 PDF
    add("documents/{id}/pdf", "hotstu", f"/documents/{ctx['hot_doc_id']}/pdf")
    # §18 报表
    add("preview/semester-summary 学期", "teacher", "/reports/preview/semester-summary" + q(semesterCode=sem))
    add("preview/semester-summary 全部", "teacher", "/reports/preview/semester-summary")
    add("preview/semester-summary 类目", "teacher", "/reports/preview/semester-summary" + q(semesterCode=sem, categoryId=ctx["cat_id"]))
    add("preview/fund-mapping 学期", "teacher", "/reports/preview/fund-mapping" + q(semesterCode=sem))
    add("preview/fund-mapping 全部", "teacher", "/reports/preview/fund-mapping")
    add("preview/fund-mapping 小项目", "teacher", "/reports/preview/fund-mapping" + q(projectNo=ctx["small_project"]))
    add("preview/fund-mapping 时间", "teacher", "/reports/preview/fund-mapping" + q(**{"from": "2026-11-01", "to": "2026-11-30"}))
    add("semester-summary.xlsx", "teacher", "/reports/semester-summary" + q(semesterCode=sem, format="xlsx"))
    add("semester-summary.pdf", "teacher", "/reports/semester-summary" + q(semesterCode=sem, format="pdf"))
    add("fund-mapping.xlsx 小项目", "teacher", "/reports/fund-mapping" + q(projectNo=ctx["small_project"], format="xlsx"))
    add("fund-mapping.pdf 小项目", "teacher", "/reports/fund-mapping" + q(projectNo=ctx["small_project"], format="pdf"))
    add("fund-mapping.xlsx 全量(64万明细)", "teacher", "/reports/fund-mapping" + q(semesterCode=sem, format="xlsx"), True)
    add("personal.xlsx(热点学生)", "hotstu", "/reports/personal?format=xlsx")
    add("personal.pdf(热点学生)", "hotstu", "/reports/personal?format=pdf", True)
    add("personal.xlsx(普通学生)", "student", "/reports/personal?format=xlsx")
    add("inventory.xlsx", "labadmin", "/reports/inventory?format=xlsx")
    add("inventory.pdf", "labadmin", "/reports/inventory?format=pdf")
    # §19 仪表盘
    add("dashboard/overview", "student", "/dashboard/overview")
    add("dashboard/trend", "student", "/dashboard/trend?days=30")
    add("dashboard/trend 366天", "student", "/dashboard/trend?days=366")
    add("dashboard/top-items", "student", "/dashboard/top-items?days=30&limit=10")
    add("dashboard/category-share", "student", "/dashboard/category-share")
    add("dashboard/my(热点学生)", "hotstu", "/dashboard/my")
    add("dashboard/my(普通学生)", "student", "/dashboard/my")
    # §20 预警/通知
    add("alerts", "labadmin", "/alerts?page=1&size=20")
    add("alerts status=OPEN", "labadmin", "/alerts?status=OPEN&page=1&size=20")
    add("notifications", "labadmin", "/notifications?page=1&size=20")
    add("notifications unreadOnly", "labadmin", "/notifications?unreadOnly=true&page=1&size=20")
    add("notifications/unread-count", "labadmin", "/notifications/unread-count")
    # §21 采购
    add("purchase-plans", "purchaser", "/purchase-plans?page=1&size=20")
    if ctx.get("pp_id"):
        add("purchase-plans/{id}", "purchaser", f"/purchase-plans/{ctx['pp_id']}")
        add("purchase-plans/{id}/export", "purchaser", f"/purchase-plans/{ctx['pp_id']}/export")
    # §16 标签
    add("labels/batch/{id}.png", "student", f"/labels/batch/{ctx['batch_id']}.png?size=300")
    add("labels/batches.pdf", "labadmin", f"/labels/batches.pdf?ids={ctx['batch_id']},{ctx['hot_batch_id']}")
    # §23 备份
    add("backups", "admin", "/backups?page=1&size=20")
    return C


def pct(values, p):
    if not values:
        return float("nan")
    s = sorted(values)
    k = (len(s) - 1) * p / 100.0
    lo, hi = int(k), min(int(k) + 1, len(s) - 1)
    return s[lo] + (s[hi] - s[lo]) * (k - lo)


def main():
    ap = argparse.ArgumentParser(description="材智通查询接口基准")
    ap.add_argument("--base", default=DEFAULT_BASE)
    ap.add_argument("-n", type=int, default=5, help="每个接口计时次数(默认 5)")
    ap.add_argument("--threshold", type=float, default=200, help="慢接口阈值 ms(默认 200, 按 p95 判定)")
    ap.add_argument("--only", help="只运行名称匹配该正则的用例")
    ap.add_argument("--skip-heavy", action="store_true", help="跳过 heavy 用例(全量明细导出)")
    ap.add_argument("--no-warmup", action="store_true")
    ap.add_argument("--json", help="结果写入 JSON 文件")
    ap.add_argument("--compare", help="与之前保存的 JSON 结果对比")
    ap.add_argument("--markdown", action="store_true", help="Markdown 表格输出")
    a = ap.parse_args()

    c = Client(a.base)
    for role in ACCOUNTS:
        c.login(role)
    ctx = discover(c)
    print(f"# 目标 {a.base}  每接口 {a.n} 次  阈值 p95>{a.threshold:.0f}ms  样本: "
          + ", ".join(f"{k}={v}" for k, v in ctx.items()), file=sys.stderr)

    results = []
    for name, role, path, heavy in cases(ctx):
        if a.only and not re.search(a.only, name):
            continue
        if heavy and a.skip_heavy:
            continue
        n = min(a.n, 2) if heavy else a.n
        if not a.no_warmup:
            c.timed_get(role, path)
        times, status, size, ok = [], None, 0, True
        for _ in range(n):
            ms, status, size, good = c.timed_get(role, path)
            ok = ok and good
            times.append(ms)
        r = {"name": name, "role": role, "path": path, "status": status, "ok": ok, "bytes": size,
             "n": n, "p50": round(pct(times, 50), 1), "p95": round(pct(times, 95), 1),
             "mean": round(statistics.mean(times), 1)}
        results.append(r)
        flag = "SLOW" if r["p95"] > a.threshold else ""
        print(f"  {name:<40} {r['p50']:>9.1f} {r['p95']:>9.1f} {flag}{'' if ok else ' FAIL(HTTP %s)' % status}",
              file=sys.stderr)

    base = {}
    if a.compare:
        with open(a.compare, encoding="utf-8") as f:
            base = {r["name"]: r for r in json.load(f)["results"]}

    # 输出表格
    if a.markdown:
        if base:
            print("| 接口 | 角色 | 基线 p50 | 基线 p95 | 优化后 p50 | 优化后 p95 | 提升(p95) |")
            print("|---|---|---:|---:|---:|---:|---:|")
        else:
            print("| 接口 | 角色 | p50 ms | p95 ms | 大小 | 状态 |")
            print("|---|---|---:|---:|---:|---|")
    else:
        hdr = f"{'接口':<40}{'角色':<10}{'p50(ms)':>10}{'p95(ms)':>10}"
        hdr += f"{'基线p50':>10}{'基线p95':>10}{'倍数':>8}" if base else f"{'bytes':>10}"
        print(hdr)
        print("-" * 100)
    slow = 0
    for r in results:
        b = base.get(r["name"])
        mark = " ⚠ >%dms" % a.threshold if r["p95"] > a.threshold else ""
        if not r["ok"]:
            mark += " ✗HTTP%s" % r["status"]
        slow += r["p95"] > a.threshold
        if a.markdown:
            if base:
                bp50 = f"{b['p50']:.1f}" if b else "-"
                bp95 = f"{b['p95']:.1f}" if b else "-"
                ratio = f"{b['p95'] / r['p95']:.1f}x" if b and r["p95"] > 0 else "-"
                print(f"| {r['name']} | {r['role']} | {bp50} | {bp95} | {r['p50']:.1f} | {r['p95']:.1f}{mark} | {ratio} |")
            else:
                print(f"| {r['name']} | {r['role']} | {r['p50']:.1f} | {r['p95']:.1f}{mark} | {r['bytes']} | {r['status']} |")
        else:
            line = f"{r['name']:<40}{r['role']:<10}{r['p50']:>10.1f}{r['p95']:>10.1f}"
            if base:
                if b:
                    line += f"{b['p50']:>10.1f}{b['p95']:>10.1f}{(b['p95'] / r['p95'] if r['p95'] else 0):>7.1f}x"
                else:
                    line += f"{'-':>10}{'-':>10}{'-':>8}"
            else:
                line += f"{r['bytes']:>10}"
            print(line + mark)
    print(f"\n共 {len(results)} 个用例, p95 超过 {a.threshold:.0f}ms 的有 {slow} 个; "
          f"失败 {sum(not r['ok'] for r in results)} 个。")
    if a.json:
        with open(a.json, "w", encoding="utf-8") as f:
            json.dump({"base": a.base, "n": a.n, "time": time.strftime("%Y-%m-%dT%H:%M:%S"), "ctx": ctx,
                       "results": results}, f, ensure_ascii=False, indent=1)


if __name__ == "__main__":
    main()
