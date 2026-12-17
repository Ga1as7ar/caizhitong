#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
验收: “导入模拟历史记录, 导出汇总与人工核对误差 < 5%”

读取 seed.py 生成的人工核对期望值 expected_fund_summary.csv, 调用
    GET /api/v1/reports/preview/fund-mapping?semesterCode=&from=&to=
(与 /reports/fund-mapping 导出 xlsx/pdf 使用同一数据口径) 获取系统汇总, 按项目号逐行比对
领用金额 / 归还金额 / 净领用金额, 输出误差百分比; 任一项目净额误差 ≥ 阈值则退出码 1。

用法:
    python3 deploy/seed/verify_report.py --base-url https://localhost:8443 --insecure
    # 库里在 seed 之前已有流水时, 用 --since-run 只统计 seed 运行开始之后的数据
    python3 deploy/seed/verify_report.py --insecure --since-run
    # 同时下载 xlsx 导出文件留档
    python3 deploy/seed/verify_report.py --insecure --download fund-mapping.xlsx

只使用 Python 标准库。
"""
from __future__ import annotations

import argparse
import csv
import json
import sys
import urllib.parse
import urllib.request
from decimal import Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from seed import Api, ApiError  # noqa: E402  复用同一 HTTP 客户端

HERE = Path(__file__).resolve().parent


def d(x) -> Decimal:
    if x is None or x == "":
        return Decimal("0")
    return Decimal(str(x))


def pct(actual: Decimal, expected: Decimal) -> Decimal:
    if expected == 0:
        return Decimal("0") if actual == 0 else Decimal("100")
    return (abs(actual - expected) / abs(expected) * 100).quantize(Decimal("0.01"))


def main() -> int:
    ap = argparse.ArgumentParser(description="经费对应表 与 seed 期望值 比对")
    ap.add_argument("--base-url", default="https://localhost:8443")
    ap.add_argument("--insecure", action="store_true")
    ap.add_argument("--admin", default="admin", help="需 TEACHER 及以上角色")
    ap.add_argument("--password", default="Admin@123")
    ap.add_argument("--expected", default=str(HERE / "expected_fund_summary.csv"))
    ap.add_argument("--semester", help="学期编码, 默认取 .meta.json 中的 semesterCode")
    ap.add_argument("--from", dest="date_from", help="起始(含), 如 2026-11-10 或 ISO 时间")
    ap.add_argument("--to", dest="date_to", help="截止(含)")
    ap.add_argument("--since-run", action="store_true", help="以 seed 运行开始时间作为 --from")
    ap.add_argument("--threshold", type=float, default=5.0, help="允许误差百分比, 默认 5")
    ap.add_argument("--download", help="另存 /reports/fund-mapping?format=xlsx 导出文件")
    args = ap.parse_args()

    exp_path = Path(args.expected)
    if not exp_path.exists():
        print(f"未找到期望值文件 {exp_path}, 请先运行 seed.py", file=sys.stderr)
        return 2
    meta = {}
    meta_path = exp_path.with_suffix(".meta.json")
    if meta_path.exists():
        meta = json.loads(meta_path.read_text(encoding="utf-8"))

    expected: dict[str, dict] = {}
    with exp_path.open(encoding="utf-8-sig") as f:
        for row in csv.DictReader(f):
            if row["projectNo"] == "TOTAL":
                continue
            expected[row["projectNo"]] = row

    semester = args.semester or meta.get("semesterCode")
    date_from = args.date_from
    if args.since_run and meta.get("runStartedAt"):
        date_from = meta["runStartedAt"]

    api = Api(args.base_url, args.insecure)
    try:
        api.login(args.admin, args.password)
        params = {"semesterCode": semester, "from": date_from, "to": args.date_to}
        rows = api.get("/reports/preview/fund-mapping", **params) or []
    except ApiError as e:
        print(f"调用报表接口失败: {e}", file=sys.stderr)
        return 2
    actual = {r["projectNo"]: r for r in rows}

    print(f"比对口径: semesterCode={semester or '-'} from={date_from or '-'} to={args.date_to or '-'}")
    header = f"{'项目号':<20}{'期望净额':>14}{'系统净额':>14}{'误差%':>9}{'期望领用':>14}{'系统领用':>14}{'期望归还':>12}{'系统归还':>12}  结论"
    print(header)
    print("-" * len(header.encode("gbk", "ignore")))
    worst = Decimal("0")
    tot_e = tot_a = Decimal("0")
    failed = []
    for pno in sorted(set(expected) | set(actual)):
        e, a = expected.get(pno), actual.get(pno)
        en, an = d(e and e["netAmount"]), d(a and a.get("netAmount"))
        eo, ao = d(e and e["outAmount"]), d(a and a.get("outAmount"))
        er, ar = d(e and e["returnAmount"]), d(a and a.get("returnAmount"))
        err = pct(an, en)
        tot_e += en
        tot_a += an
        worst = max(worst, err)
        ok = err < Decimal(str(args.threshold))
        if e is None:
            verdict = "系统多出(若库中有非 seed 数据可忽略, 或使用 --since-run)"
        elif a is None:
            verdict = "❌ 系统缺失"
            ok = False
        else:
            verdict = "✅" if ok else "❌"
        if not ok and e is not None:
            failed.append(pno)
        print(f"{pno:<20}{en:>14.2f}{an:>14.2f}{err:>9}{eo:>14.2f}{ao:>14.2f}{er:>12.2f}{ar:>12.2f}  {verdict}")
    total_err = pct(tot_a, tot_e)
    print("-" * len(header.encode("gbk", "ignore")))
    print(f"{'合计':<18}{tot_e:>14.2f}{tot_a:>14.2f}{total_err:>9}")
    print(f"\n最大单项目误差 {worst}% ; 合计误差 {total_err}% ; 阈值 {args.threshold}%")

    if args.download:
        q = urllib.parse.urlencode({k: v for k, v in {**params, "format": "xlsx", "access_token": api.token}.items() if v})
        url = f"{api.base}/api/v1/reports/fund-mapping?{q}"
        try:
            with urllib.request.urlopen(url, context=api.ctx, timeout=60) as r:
                Path(args.download).write_bytes(r.read())
            print(f"导出文件已保存: {args.download}")
        except Exception as ex:  # noqa: BLE001
            print(f"下载导出文件失败: {ex}", file=sys.stderr)

    if failed:
        print(f"❌ 验收不通过: {', '.join(failed)}")
        return 1
    print("✅ 验收通过: 导出汇总与人工核对误差 < {:.0f}%".format(args.threshold))
    return 0


if __name__ == "__main__":
    sys.exit(main())
