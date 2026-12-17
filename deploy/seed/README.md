# 演示数据与报表对账

| 文件 | 作用 |
|---|---|
| `seed.py` | 只用 Python 标准库，**通过 REST API**（而非直接写库）生成演示数据，同时验证业务逻辑 |
| `verify_report.py` | 调用 `/reports/preview/fund-mapping` 与 seed 生成的期望值逐项目比对，输出误差百分比（验收：< 5%） |
| `backdate.sql` | （可选，仅演示环境）把“模拟历史”流水的时间戳回填到 90 天内的模拟日期，让趋势图更真实 |
| `expected_fund_summary.csv` | seed 运行后生成：按项目号的领用/归还/净领用金额（人工核对口径） |

## 用法

```bash
make seed            # = python3 deploy/seed/seed.py --base-url https://localhost:8443 --insecure --admin admin --password Admin@123
make verify-report   # = python3 deploy/seed/verify_report.py --base-url https://localhost:8443 --insecure
```

## seed 生成内容

1. 用户：2 实验员（labadmin1/2）、2 教师（teacher1/2）、1 采购员（purchaser1）、30 学生（stu001~stu030），密码 `Czt@2026`；
2. 当前学期（开始日期覆盖 90 天历史窗口）；
3. 类目：化学试剂（有机溶剂、无机试剂）、电子元器件（电阻、电容、芯片）、实验耗材（玻璃器皿、手套口罩）、工具（手动工具、测量仪表、焊接工具）—— 4 大类 10 子类；
4. 5 家供应商（采购员身份创建）、60 种材料（真实品牌/型号/规格/单价/安全库存/危化品标记，实验员身份创建）；
5. 6 个项目：3 门课程（TEACHING）+ 3 个科研项目（RESEARCH），含负责人、预算、经费卡号；
6. 入库：每种材料 1~2 个批次，约 12% 批次 7~25 天内到期（临期预警），8 种材料刻意少量入库（低库存预警）；
7. 以学生身份按 90 天时间线生成约 600 条领用（随机项目、用途、数量，单据 remark 记录模拟日期），少数超过审批阈值 → 由项目负责人审批（80% 通过 / 20% 驳回）；
8. 约 15% 领用做全部/部分归还，6 笔报废；最后触发预警全量扫描；
9. 输出 `expected_fund_summary.csv` 与 `.meta.json`（含运行开始时间、学期、计数）。

可重复执行：主数据（用户/类目/材料/供应商/项目/学期）按唯一键查询后再创建，不会重复；流水每次追加。在已有数据的库上对账请使用 `verify_report.py --since-run`（只统计本次 seed 运行之后的流水）。

> 注意：领用接口以服务器当前时间记账，月度限额也按当月统计，因此 seed 运行期间会临时把 `stock.monthly.quota.default` 调高，结束后自动恢复。
