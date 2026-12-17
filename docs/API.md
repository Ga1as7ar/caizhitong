# 材智通 REST API 契约 (v1, 已冻结)

> 本文件是前后端并行开发的**唯一契约**。修改需同步前后端负责人。
> 运行时完整 OpenAPI 文档: `/swagger-ui.html`、`/v3/api-docs`。

## 0. 通用约定

| 项 | 约定 |
|---|---|
| 前缀 | `/api/v1` |
| 认证 | `Authorization: Bearer <accessToken>`；文件下载/导出类 GET 接口额外支持 `?access_token=` |
| 响应 | `{"code":0,"message":"ok","data":<T>,"traceId":"..."}`；`code≠0` 为失败，同时 HTTP 状态码为 4xx/5xx |
| 分页请求 | `?page=1&size=20`（page 从 1 开始，size ≤ 500） |
| 分页响应 | `data = {"records":[...],"total":123,"page":1,"size":20}` |
| 时间 | ISO-8601 带时区 `2026-11-10T09:30:00+08:00`；日期 `2026-11-10` |
| 数量/金额 | JSON number（后端 BigDecimal，plain 输出） |
| 枚举 | 字符串，如 `"OUT"`、`"LAB_ADMIN"` |
| null 字段 | 省略不输出 |
| 幂等 | 领用/归还提交可带 `Idempotency-Key` 头（PWA 离线重放），重复提交返回首单结果 |
| 错误码 | 见 `ErrorCode.java`：1xxx 通用、2xxx 认证权限、3xxx 基础资料、4xxx 库存、5xxx 报表文件 |

### 角色与层级
`GUEST` 游客 < `STUDENT` 学生 < (`LAB_ADMIN` 实验员 / `TEACHER` 教师PI / `PURCHASER` 采购员) < `ADMIN` 管理员。
`hasRole('STUDENT')` 对其上所有角色成立（Spring RoleHierarchy）。下文"权限"列写最低要求角色；`LAB_ADMIN|PURCHASER` 表示任一。

### 扫码约定（二维码内容）
* 批次标签二维码内容：`CZT:B:<batchCode>`，例如 `CZT:B:B261110-00001`
* 材料二维码内容：`CZT:I:<itemCode>`，例如 `CZT:I:M000012`
* 兼容：直接扫描到裸 `batchCode`（`B` 开头）或 `itemCode`（`M` 开头）或厂商条码（匹配 `stock_batch.barcode`）。
* 前端扫码后统一调用 `GET /api/v1/scan/resolve?code=...` 解析。

---

## 1. 认证与当前用户 `auth`（模块 A）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | `/auth/login` | 公开 | body `{username,password}` → `TokenVO`；连续失败 5 次锁定 10 分钟；LDAP 开启时先走 LDAP |
| POST | `/auth/guest` | 公开 | 游客登录 → `TokenVO`（role=GUEST，只读） |
| POST | `/auth/refresh` | 公开 | body `{refreshToken}` → `TokenVO` |
| POST | `/auth/logout` | 登录 | 使当前用户全部 token 失效（token_version+1） |
| GET | `/auth/me` | 登录 | → `UserVO`（含 `permissions` 字符串数组，前端据此控制菜单） |
| PUT | `/auth/password` | 登录 | body `{oldPassword,newPassword}`，新密码 ≥8 位且含字母和数字 |
| PUT | `/auth/preferences` | 登录 | body `{noviceMode:boolean}` 新手模式开关 |

```ts
TokenVO = { accessToken, refreshToken, expiresIn /*秒*/, user: UserVO }
UserVO  = { id, username, name, role, roleLabel, email?, phone?, dept?, studentNo?, monthlyQuota?,
            noviceMode, enabled, lastLoginAt?, createdAt, permissions?: string[] }
```

`permissions` 取值（前端菜单/按钮控制用）：
`material:read material:write category:write stock:inbound stock:outbound stock:return stock:scrap stock:stocktake
stock:approve label:print report:personal report:course report:all dashboard:view alert:read alert:handle
purchase:read purchase:write user:manage system:config audit:read backup:manage project:write`

## 2. 用户管理 `users`（模块 A，ADMIN）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/users?keyword=&role=&enabled=&page=&size=` | 分页 → `PageResult<UserVO>` |
| GET | `/users/{id}` | → `UserVO` |
| POST | `/users` | body `UserCreateReq{username,password,name,role,email?,phone?,dept?,studentNo?,monthlyQuota?}` → `UserVO` |
| PUT | `/users/{id}` | body `UserUpdateReq{name?,role?,email?,phone?,dept?,studentNo?,monthlyQuota?,enabled?}` |
| PUT | `/users/{id}/reset-password` | body `{newPassword}` |
| DELETE | `/users/{id}` | 逻辑删除（不可删自己） |
| POST | `/users/import` | multipart `file`(xlsx: 用户名,姓名,角色,邮箱,手机,院系,学号) → `ImportResult{success,failed,errors:[{row,message}]}` |
| GET | `/users/options?role=&keyword=` | 登录即可，→ `[{id,name,username,role}]`（下拉选择用，最多 50 条） |

## 3. 类目树 `categories`（模块 A）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/categories/tree` | GUEST | → `CategoryNode[]`（完整树，带缓存） |
| GET | `/categories/{id}` | GUEST | → `CategoryVO` |
| POST | `/categories` | LAB_ADMIN | body `{parentId(0=根),name,code?,unit?,safeStock?,sort?}` |
| PUT | `/categories/{id}` | LAB_ADMIN | body 同上（可改 parentId 移动，禁止移到自身子树） |
| DELETE | `/categories/{id}` | LAB_ADMIN | 有子类目或材料时返回 3001 |

```ts
CategoryNode = { id, parentId, name, code?, level, unit?, safeStock?, sort, itemCount, children: CategoryNode[] }
```

## 4. 材料 `items`（模块 A）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/items?keyword=&categoryId=&lowStock=&enabled=&page=&size=` | GUEST | categoryId 含子树；keyword 匹配 名称/编码/品牌/型号；lowStock=true 仅低于安全库存 → `PageResult<ItemVO>` |
| GET | `/items/{id}` | GUEST | → `ItemDetailVO`（含批次列表） |
| POST | `/items` | LAB_ADMIN | body `ItemReq` → `ItemVO`（code 留空自动生成 M000001） |
| PUT | `/items/{id}` | LAB_ADMIN | body `ItemReq`（不可改 totalStock） |
| DELETE | `/items/{id}` | LAB_ADMIN | 有库存或事务时返回 3002 |
| GET | `/items/{id}/qrcode?size=300` | GUEST | PNG 图片，内容 `CZT:I:<code>` |
| POST | `/items/import` | LAB_ADMIN | multipart xlsx 批量导入 → `ImportResult` |
| GET | `/items/import-template` | LAB_ADMIN | 下载导入模板 xlsx |

```ts
ItemReq = { categoryId, code?, name, brand?, model?, spec?, unit, unitPrice, safeStock?, location?, supplierId?,
            imageFileId?, manualFileId?, hazardous?, enabled?, ext?: object }
ItemVO  = { id, categoryId, categoryName, categoryPath /*"化学试剂/有机溶剂"*/, code, name, brand?, model?, spec?, unit,
            unitPrice, safeStock? /*生效值(含继承)*/, totalStock, lowStock:boolean, location?, supplierId?, supplierName?,
            imageFileId?, manualFileId?, hazardous, enabled, ext?, createdAt, updatedAt }
ItemDetailVO = ItemVO & { batches: BatchVO[] }
```

## 5. 项目/课程、学期、供应商（模块 A）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/projects?keyword=&type=&enabled=&page=&size=` | STUDENT | → `PageResult<ProjectVO>` |
| GET | `/projects/options?keyword=` | STUDENT | → `[{projectNo,name,type,courseCode?}]`（启用的，最多 50） |
| POST/PUT/DELETE | `/projects`, `/projects/{id}` | TEACHER | `ProjectReq{projectNo,name,type,courseCode?,ownerId?,budgetAmount?,fundCode?,startDate?,endDate?,enabled?}` |
| GET | `/semesters` | GUEST | → `SemesterVO[]`（按开始日期倒序） |
| GET | `/semesters/current` | GUEST | → `SemesterVO`（is_current 或按今天落入区间） |
| POST/PUT/DELETE | `/semesters`, `/semesters/{id}` | ADMIN | `{code,name,startDate,endDate,isCurrent}` |
| GET | `/suppliers?keyword=&page=&size=` | STUDENT | → `PageResult<SupplierVO>` |
| GET | `/suppliers/options` | STUDENT | → `[{id,name}]` |
| POST/PUT/DELETE | `/suppliers`, `/suppliers/{id}` | PURCHASER | `{name,contact?,phone?,email?,address?,remark?}` |

```ts
ProjectVO = { id, projectNo, name, type, courseCode?, ownerId?, ownerName?, budgetAmount?, usedAmount /*已领用金额*/,
              fundCode?, startDate?, endDate?, enabled }
SemesterVO = { id, code, name, startDate, endDate, isCurrent }
```

## 6. 审计日志 / 系统配置（模块 A，ADMIN）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/audit-logs?userId=&module=&action=&success=&from=&to=&keyword=&page=&size=` | → `PageResult<AuditLogVO>` |
| GET | `/system/configs` | → `[{configKey,configValue,valueType,description}]` |
| PUT | `/system/configs/{key}` | body `{value}` |

---

## 7. 扫码解析 `scan`（模块 B）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/scan/resolve?code=` | GUEST | → `ScanResultVO`；无法识别返回 4006 |

```ts
ScanResultVO = { type: "BATCH" | "ITEM", item: ItemVO, batch?: BatchVO,
                 availableBatches: BatchVO[] /*该材料 ACTIVE 批次, FEFO 排序(先到期先出)*/ }
```

## 8. 库存批次 `batches`（模块 B）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/batches?itemId=&status=&keyword=&expireBefore=&page=&size=` | GUEST | → `PageResult<BatchVO>` |
| GET | `/batches/{id}` | GUEST | → `BatchVO` |
| GET | `/batches/{id}/transactions` | STUDENT | 该批次流水 → `TxnVO[]` |

```ts
BatchVO = { id, itemId, itemCode, itemName, unit, batchCode, barcode, quantity, initialQuantity, unitPrice,
            productionDate?, expireDate?, location?, supplierId?, supplierName?, status, createdAt }
```

## 9. 入库 `stock/inbound`（模块 B，LAB_ADMIN|PURCHASER）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/stock/inbound` | body `InboundReq` → `DocDetailVO`（每行生成一个新批次；发布 StockChangedEvent + InboundCompletedEvent） |
| POST | `/stock/inbound/import` | multipart xlsx（物料编码,数量,单价,生产日期,有效期,货位,供应商）→ `DocDetailVO` |
| GET | `/stock/inbound/import-template` | 下载入库导入模板 |

```ts
InboundReq = { supplierId?, remark?, source?: "MANUAL"|"SCAN"|"IMPORT", attachments?: number[] /*fileId 合同/发票*/,
               lines: [{ itemId, qty, unitPrice?, productionDate?, expireDate?, location?, barcode? /*厂商原码,可空*/ }] }
```

## 10. 领用 `stock/outbound`（模块 B，STUDENT）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/stock/outbound/check` | body `OutboundReq` → `OutboundCheckVO`（预检：库存、月度限额、是否需审批；不落库） |
| POST | `/stock/outbound` | body `OutboundReq`，可带 `Idempotency-Key` → `DocDetailVO`；需审批时 status=PENDING_APPROVAL 且不扣库存 |

```ts
OutboundReq = { projectNo, usage, courseCode?, semesterCode? /*缺省取当前学期*/, remark?, source?: "MANUAL"|"SCAN",
                lines: [{ itemId, batchId? /*空则 FEFO 自动分配,可能拆为多个批次事务*/, qty }] }
OutboundCheckVO = { ok:boolean, needApproval:boolean, totalAmount, monthUsedAmount, monthlyQuota,
                    problems: [{ itemId, itemName, message }] }
```
业务规则：
1. 校验数量 > 0，批次 ACTIVE 且未过期；库存不足 → 4001。
2. 学生（STUDENT）月度限额 = `sys_user.monthly_quota` ?? `stock.monthly.quota.default`；本月已领金额(OUT-RETURN) + 本次 > 限额 → 4002。非学生角色不受限额约束。
3. 本单金额 > `stock.approval.threshold.amount` 且申请人为 STUDENT → 进入 PENDING_APPROVAL（payload 存明细），发布 ApprovalRequestedEvent。
4. 并发安全：`UPDATE stock_batch SET quantity = quantity - ? WHERE id = ? AND quantity >= ?`（条件更新），受影响 0 行即库存不足；同事务更新 material_item.total_stock。
5. 成功后发布 StockChangedEvent。

## 11. 审批（模块 B，TEACHER）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/stock/approvals?status=PENDING_APPROVAL&page=&size=` | 待我审批（TEACHER 看自己负责项目 + 无负责人项目；ADMIN 看全部）→ `PageResult<DocVO>` |
| POST | `/stock/approvals/{docId}/approve` | body `{comment?}` → 执行扣减，status=COMPLETED；库存不足则 4001 保持待审批 |
| POST | `/stock/approvals/{docId}/reject` | body `{comment}` → REJECTED |
| POST | `/stock/documents/{docId}/cancel` | 申请人撤回自己的待审批单 |

## 12. 归还 `stock/return`（模块 B，STUDENT）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/stock/returnable?keyword=&page=&size=` | 我的可归还领用事务（OUT 且 qty-returnedQty>0）→ `PageResult<TxnVO>` |
| POST | `/stock/return` | body `ReturnReq`，可带 `Idempotency-Key` → `DocDetailVO`（支持部分归还，回加原批次） |

```ts
ReturnReq = { remark?, attachments?: number[] /*拍照说明 fileId*/,
              lines: [{ outTxnId, qty, remark? }] }
```
仅本人或 LAB_ADMIN 可归还；qty ≤ 原领用 qty − 已归还 qty，否则 4004。

## 13. 报废 `stock/scrap`（模块 B，LAB_ADMIN）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/stock/scrap` | body `ScrapReq` → `DocDetailVO`；批次数量归零时 status=SCRAPPED |

```ts
ScrapReq = { reason, attachments?: number[], lines: [{ batchId, qty, remark? }] }
```

## 14. 单据与流水查询（模块 B）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/stock/documents?docType=&status=&applicantId=&projectNo=&from=&to=&keyword=&mine=&page=&size=` | STUDENT | STUDENT 强制只看自己（mine=true）→ `PageResult<DocVO>` |
| GET | `/stock/documents/{id}` | STUDENT | → `DocDetailVO`（学生仅本人） |
| GET | `/stock/transactions?txnType=&itemId=&userId=&projectNo=&semesterCode=&from=&to=&mine=&page=&size=` | STUDENT | "谁/何时/领多少/用于什么" 5 秒可查 → `PageResult<TxnVO>` |

```ts
DocVO = { id, docNo, docType, status, applicantId, applicantName, approverId?, approverName?, approvedAt?, approveComment?,
          projectNo?, courseCode?, semesterCode?, usage?, source, totalQty, totalAmount, supplierId?, supplierName?,
          refDocId?, attachments: number[], remark?, createdAt }
DocDetailVO = DocVO & { lines: TxnVO[], pendingLines?: [{itemId,itemName,batchId?,qty,unitPrice,amount}] /*待审批时*/ }
TxnVO = { id, docId, docNo, batchId, batchCode, itemId, itemCode, itemName, unit, categoryId, txnType, qty, unitPrice,
          amount, balanceAfter, userId, userName, projectNo?, courseCode?, semesterCode?, usage?, refTxnId?,
          returnedQty, returnableQty /*仅OUT*/, remark?, createTime }
```

## 15. 盘点 `stocktakes`（模块 B，LAB_ADMIN）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/stocktakes?status=&page=&size=` | → `PageResult<StocktakeVO>` |
| POST | `/stocktakes` | body `{title,categoryId?,remark?}` → 按范围快照 ACTIVE 批次生成明细 → `StocktakeDetailVO` |
| GET | `/stocktakes/{id}` | → `StocktakeDetailVO` |
| PUT | `/stocktakes/{id}/lines/{lineId}` | body `{actualQty,remark?}` 录入实盘数 |
| POST | `/stocktakes/{id}/scan` | body `{code, actualQty}` 扫码录入 → `StocktakeLineVO` |
| POST | `/stocktakes/{id}/complete` | 生成 ADJUST 单据（差异调整库存），status=COMPLETED |
| POST | `/stocktakes/{id}/cancel` | 作废 |

```ts
StocktakeVO = { id, stocktakeNo, title, status, categoryId?, categoryName?, creatorName, totalLines, checkedLines,
                diffLines, adjustDocId?, remark?, createdAt, finishedAt? }
StocktakeDetailVO = StocktakeVO & { lines: StocktakeLineVO[] }
StocktakeLineVO = { id, batchId, batchCode, itemId, itemCode, itemName, unit, location?, bookQty, actualQty?, diffQty?,
                    checkedBy?, checkedByName?, checkedAt?, remark? }
```

---

## 16. 标签打印 `labels`（模块 C）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/labels/batches.pdf?ids=1,2,3&layout=A4_3x8` | LAB_ADMIN | 批次二维码标签 PDF（A4 每页 24 枚，含名称/规格/批次号/有效期/货位） |
| GET | `/labels/batch/{id}.png?size=300` | GUEST | 单个批次二维码 PNG，内容 `CZT:B:<batchCode>` |
| GET | `/labels/inbound/{docId}.pdf` | LAB_ADMIN | 某入库单生成的全部批次标签 |

`layout` 取值：`A4_3x8`（默认 70×37mm）、`A4_2x5`（大标签）、`THERMAL_50x30`（热敏单列，每页一枚）。

## 17. 单据 PDF（模块 C）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/documents/{docId}/pdf` | STUDENT | 《领用单》/《入库单》/《归还单》/《报废单》PDF（学生仅本人），含二维码防伪(单号) 与签字栏 |

## 18. 报表导出 `reports`（模块 C）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/reports/semester-summary?semesterCode=&courseCode=&categoryId=&format=xlsx\|pdf` | TEACHER | 学期耗材汇总表（按类目→材料汇总 领用/归还/报废/净耗 数量与金额） |
| GET | `/reports/fund-mapping?semesterCode=&projectNo=&from=&to=&format=xlsx\|pdf` | TEACHER | 经费对应表（按项目号/经费卡汇总金额 + 明细 sheet），财务模板 |
| GET | `/reports/personal?userId=&from=&to=&format=xlsx\|pdf` | STUDENT | 个人领用明细（学生仅自己，userId 忽略） |
| GET | `/reports/inventory?categoryId=&format=xlsx\|pdf` | LAB_ADMIN | 当前库存台账（含批次、有效期、低库存标记） |
| GET | `/reports/preview/semester-summary?...` | TEACHER | 同上数据的 JSON 预览 → `SummaryRow[]` |
| GET | `/reports/preview/fund-mapping?...` | TEACHER | → `FundRow[]` |

报表模板文件与代码分离：`classpath:templates/report/*.xlsx`，同时支持外部目录 `${czt.report.template-dir}` 覆盖（财务模板变更时直接替换文件）。

```ts
SummaryRow = { categoryName, itemCode, itemName, spec?, unit, outQty, returnQty, scrapQty, netQty, outAmount, returnAmount, netAmount }
FundRow    = { projectNo, projectName, projectType, fundCode?, ownerName?, courseCode?, txnCount, outAmount, returnAmount, netAmount, budgetAmount?, budgetUsedRate? }
```

## 19. 仪表盘 `dashboard`（模块 C）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/dashboard/overview` | STUDENT | → `OverviewVO`（结果缓存 30s） |
| GET | `/dashboard/trend?days=30` | STUDENT | → `[{date, inQty, outQty, inAmount, outAmount}]` 每日出入库趋势 |
| GET | `/dashboard/top-items?days=30&limit=10` | STUDENT | → `[{itemId,itemName,unit,qty,amount}]` 领用 Top N |
| GET | `/dashboard/category-share` | STUDENT | → `[{categoryId,categoryName,stockAmount,itemCount}]` 库存金额按大类占比 |
| GET | `/dashboard/my` | STUDENT | 个人：本月领用金额/限额/待归还数/最近 5 条记录 |

```ts
OverviewVO = { itemCount, batchCount, totalStockAmount, lowStockCount, expiringCount, openAlertCount,
               todayOutCount, todayInCount, monthOutAmount, pendingApprovalCount }
```

## 20. 预警与通知 `alerts` / `notifications`（模块 C）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/alerts?status=&alertType=&page=&size=` | LAB_ADMIN\|PURCHASER\|TEACHER | → `PageResult<AlertVO>` |
| POST | `/alerts/{id}/ack` | LAB_ADMIN\|PURCHASER | 确认（已知悉） |
| POST | `/alerts/{id}/resolve` | LAB_ADMIN\|PURCHASER | 手动关闭 |
| POST | `/alerts/scan` | LAB_ADMIN | 立即全量扫描（低库存 + 临期 + 过期） |
| GET | `/notifications?unreadOnly=&page=&size=` | 登录 | 我的站内通知 |
| GET | `/notifications/unread-count` | 登录 | → `{count}` |
| POST | `/notifications/{id}/read` / `/notifications/read-all` | 登录 | 标记已读 |

预警触发：库存变动事务提交后（`StockChangedEvent`）实时评估；每日 `czt.alert.scan-cron` 定时全量扫描；补货（总库存 ≥ 安全库存）后自动 RESOLVED。通知渠道：站内信（LAB_ADMIN/PURCHASER/ADMIN）+ 邮件 + 企业微信机器人 Webhook（sys_config 开关），同一材料同类型未关闭预警只通知一次。

```ts
AlertVO = { id, itemId, itemCode, itemName, unit, batchId?, batchCode?, alertType, currentQty, threshold, status,
            message, notifiedAt?, notifyChannels?, handledByName?, createdAt, resolvedAt? }
```

## 21. 采购计划 `purchase-plans`（模块 C，PURCHASER）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/purchase-plans?status=&page=&size=` | → `PageResult<PurchasePlanVO>` |
| GET | `/purchase-plans/{id}` | → `PurchasePlanDetailVO` |
| POST | `/purchase-plans/from-alerts` | body `{alertIds:number[], title?}` → 按 (安全库存×2 − 当前库存) 生成建议采购量草稿 |
| POST | `/purchase-plans` | body `{title,supplierId?,remark?,lines:[{itemId,qty,estPrice,remark?}]}` |
| PUT | `/purchase-plans/{id}` | 同上（仅 DRAFT） |
| POST | `/purchase-plans/{id}/status` | body `{status}` 流转 DRAFT→SUBMITTED→APPROVED(TEACHER)→ORDERED→RECEIVED / CANCELLED |
| POST | `/purchase-plans/{id}/contract` | body `{fileId}` 关联已上传合同 |
| GET | `/purchase-plans/{id}/export` | 采购计划 xlsx |

## 22. 文件 `files`（模块 C）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | `/files` | STUDENT | multipart `file` + `bizType` (+`bizId?`) → `FileVO`；≤20MB；白名单: jpg/png/webp/pdf/doc(x)/xls(x) |
| GET | `/files/{id}` | 登录 | → `FileVO` |
| GET | `/files/{id}/download` | 登录 | 流式下载（支持 `?access_token=`；`?inline=true` 预览） |
| DELETE | `/files/{id}` | LAB_ADMIN | |

存储：MinIO 可用时存 MinIO，否则回退本地目录 `${czt.storage.local-dir}`（开发/演示环境免依赖）。

```ts
FileVO = { id, originalName, contentType, sizeBytes, bizType, bizId?, url /*下载相对路径*/, createdAt }
```

## 23. 备份 `backups`（模块 C，ADMIN）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/backups?page=&size=` | 备份记录 |
| POST | `/backups/run` | 立即执行一次全量备份（pg_dump 可用则用 pg_dump，否则 JDBC COPY 导出所有业务表为 SQL/CSV zip） |
| GET | `/backups/{id}/download` | 下载备份文件 |

每日 `czt.backup.cron`（默认 02:30）自动全量备份，保留 `czt.backup.retain-days` 天。
