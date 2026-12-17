# 目标 http://localhost:18090  每接口 7 次  阈值 p95>200ms  样本: hot_uid=39, item_id=81, hot_item_id=81, cat_id=1, hot_batch_id=105, batch_id=105, hot_doc_id=639606, project_id=7, hot_project=LT-PRESSURE-001, small_project=KY-XJ-2026007, semester=2026-2027-1, user_id=88, stu_uid=8, pp_id=None, st_id=None
  auth/me                                        3.9       5.7 
  users 列表                                       7.8       8.9 
  users 关键字+角色                                   6.9       8.3 
  users/{id}                                     3.9       4.4 
  users/options                                  3.9       5.0 
  categories/tree                                1.9       2.2 
  categories/{id}                                1.9       2.1 
  items 列表                                       8.1       9.9 
  items size=500                                11.9      14.0 
  items 类目子树+低库存                                 6.5       7.5 
  items 关键字                                      7.0       7.6 
  items/{id}(含批次)                                5.4       5.8 
  projects 列表(usedAmount)                        4.7       5.2 
  projects/{id}                                  3.7       4.1 
  projects/options                               2.9       4.0 
  semesters                                      2.8       3.7 
  semesters/current                              2.5       2.8 
  suppliers 列表                                   3.8       4.5 
  suppliers/options                              2.2       2.5 
  audit-logs 默认                                 24.8      26.6 
  audit-logs 第500页                              26.5      32.4 
  audit-logs module+action                       5.4       7.0 
  audit-logs module=STOCK                       23.4      32.4 
  audit-logs userId                              6.2       6.6 
  audit-logs success=false                       5.3       6.5 
  audit-logs 时间范围                               34.7      36.6 
  audit-logs 关键字                                 5.6       6.5 
  system/configs                                 2.2       2.4 
  scan/resolve 批次                                4.3       5.1 
  batches 列表                                     4.2       7.1 
  batches itemId+status                          3.6       3.8 
  batches expireBefore                           3.8       4.2 
  batches/{id}                                   2.4       3.2 
  batches/{id}/transactions(管理员)                21.7      30.8 
  batches/{id}/transactions(热点学生)                9.5      14.4 
  stock/approvals(教师)                            4.9       5.4 
  stock/approvals(管理员)                           5.4       6.3 
  stock/returnable(热点学生)                        39.4      63.5 
  stock/returnable 关键字                          38.6      70.9 
  stock/returnable(普通学生)                         5.7       7.2 
  documents(管理员)                                30.0      31.8 
  documents 第1000页                              43.7      49.5 
  documents docType=IN                           4.4       5.9 
  documents status=PENDING                       9.0      11.2 
  documents projectNo(热点)                       43.3      53.4 
  documents projectNo(小)                         4.4       6.0 
  documents 时间范围                                30.1      32.9 
  documents 关键字                                327.9     352.9 SLOW
  documents applicantId                          4.9       6.4 
  documents(热点学生 mine)                           7.1      11.0 
  documents/{id}                                 3.7       6.0 
  transactions(管理员)                             20.3      34.5 
  transactions 第1000页                           55.8      64.6 
  transactions txnType=RETURN                    4.7       5.5 
  transactions txnType=OUT                      32.4      38.9 
  transactions itemId                            5.3       6.5 
  transactions projectNo(热点)                    32.0      40.0 
  transactions projectNo(小)                      4.1       5.6 
  transactions semesterCode                     18.9      19.2 
  transactions 时间范围                             30.4      33.6 
  transactions(热点学生 mine)                        7.4      10.7 
  transactions(热点学生)第300页                       25.5      57.7 
  transactions(普通学生)                             4.4       6.5 
  stocktakes                                     2.9       4.0 
  documents/{id}/pdf                            26.1      38.3 
  preview/semester-summary 学期                   99.3     112.2 
  preview/semester-summary 全部                   88.1     138.7 
  preview/semester-summary 类目                   97.7     141.9 
  preview/fund-mapping 学期                       95.0     111.8 
  preview/fund-mapping 全部                       75.4      84.6 
  preview/fund-mapping 小项目                       3.6       3.7 
  preview/fund-mapping 时间                       81.0      98.3 
  semester-summary.xlsx                         98.7     114.6 
  semester-summary.pdf                         204.8     220.9 SLOW
  fund-mapping.xlsx 小项目                         30.5      35.4 
  fund-mapping.pdf 小项目                          86.1      90.8 
  personal.xlsx(热点学生)                          353.6     398.9 SLOW
  personal.xlsx(普通学生)                           13.7      14.9 
  inventory.xlsx                                19.5      24.4 
  inventory.pdf                                114.5     125.8 
  dashboard/overview                             1.1       1.5 
  dashboard/trend                                1.7       2.6 
  dashboard/trend 366天                           2.1       3.0 
  dashboard/top-items                            1.4       2.3 
  dashboard/category-share                       1.1       2.0 
  dashboard/my(热点学生)                            15.1      17.6 
  dashboard/my(普通学生)                             3.3       3.9 
  alerts                                         3.4       3.8 
  alerts status=OPEN                             2.6       3.8 
  notifications                                  2.1       2.4 
  notifications unreadOnly                       2.1       2.4 
  notifications/unread-count                     1.4       1.8 
  purchase-plans                                 1.9       2.1 
  labels/batch/{id}.png                          6.1       6.9 
  labels/batches.pdf                            10.0      34.9 
  backups                                        2.1       2.9 
| 接口 | 角色 | 基线 p50 | 基线 p95 | 优化后 p50 | 优化后 p95 | 提升(p95) |
|---|---|---:|---:|---:|---:|---:|
| auth/me | hotstu | 8.3 | 11.9 | 3.9 | 5.7 | 2.1x |
| users 列表 | admin | 13.7 | 16.7 | 7.8 | 8.9 | 1.9x |
| users 关键字+角色 | admin | 14.9 | 16.0 | 6.9 | 8.3 | 1.9x |
| users/{id} | admin | 7.0 | 8.2 | 3.9 | 4.4 | 1.9x |
| users/options | teacher | 8.9 | 14.1 | 3.9 | 5.0 | 2.8x |
| categories/tree | student | 5.6 | 7.5 | 1.9 | 2.2 | 3.4x |
| categories/{id} | student | 8.5 | 14.0 | 1.9 | 2.1 | 6.7x |
| items 列表 | student | 36.8 | 46.6 | 8.1 | 9.9 | 4.7x |
| items size=500 | student | 21.7 | 29.7 | 11.9 | 14.0 | 2.1x |
| items 类目子树+低库存 | student | 21.8 | 41.7 | 6.5 | 7.5 | 5.6x |
| items 关键字 | student | 13.9 | 19.3 | 7.0 | 7.6 | 2.5x |
| items/{id}(含批次) | student | 16.2 | 23.5 | 5.4 | 5.8 | 4.1x |
| projects 列表(usedAmount) | teacher | 154.0 | 267.7 | 4.7 | 5.2 | 51.5x |
| projects/{id} | teacher | 202.9 | 231.1 | 3.7 | 4.1 | 56.4x |
| projects/options | student | 12.6 | 28.2 | 2.9 | 4.0 | 7.0x |
| semesters | student | 6.5 | 7.8 | 2.8 | 3.7 | 2.1x |
| semesters/current | student | 7.7 | 10.1 | 2.5 | 2.8 | 3.6x |
| suppliers 列表 | student | 10.2 | 18.7 | 3.8 | 4.5 | 4.2x |
| suppliers/options | student | 6.4 | 8.7 | 2.2 | 2.5 | 3.5x |
| audit-logs 默认 | admin | 37.6 | 46.4 | 24.8 | 26.6 | 1.7x |
| audit-logs 第500页 | admin | 43.1 | 46.8 | 26.5 | 32.4 | 1.4x |
| audit-logs module+action | admin | 11.0 | 11.7 | 5.4 | 7.0 | 1.7x |
| audit-logs module=STOCK | admin | 36.9 | 53.2 | 23.4 | 32.4 | 1.6x |
| audit-logs userId | admin | 15.4 | 20.1 | 6.2 | 6.6 | 3.0x |
| audit-logs success=false | admin | 408.1 | 448.6 | 5.3 | 6.5 | 69.0x |
| audit-logs 时间范围 | admin | 170.9 | 208.5 | 34.7 | 36.6 | 5.7x |
| audit-logs 关键字 | admin | 272.2 | 374.5 | 5.6 | 6.5 | 57.6x |
| system/configs | admin | 10.9 | 21.7 | 2.2 | 2.4 | 9.0x |
| scan/resolve 批次 | student | 15.5 | 16.0 | 4.3 | 5.1 | 3.1x |
| batches 列表 | student | 13.3 | 16.2 | 4.2 | 7.1 | 2.3x |
| batches itemId+status | student | 13.2 | 14.7 | 3.6 | 3.8 | 3.9x |
| batches expireBefore | student | 10.6 | 15.3 | 3.8 | 4.2 | 3.6x |
| batches/{id} | student | 8.0 | 9.2 | 2.4 | 3.2 | 2.9x |
| batches/{id}/transactions(管理员) | admin | 65.6 | 95.5 | 21.7 | 30.8 | 3.1x |
| batches/{id}/transactions(热点学生) | hotstu | 19.2 | 19.7 | 9.5 | 14.4 | 1.4x |
| stock/approvals(教师) | teacher | 9.9 | 12.2 | 4.9 | 5.4 | 2.3x |
| stock/approvals(管理员) | admin | 20.0 | 32.8 | 5.4 | 6.3 | 5.2x |
| stock/returnable(热点学生) | hotstu | 80.9 | 120.1 | 39.4 | 63.5 | 1.9x |
| stock/returnable 关键字 | hotstu | 61.0 | 71.3 | 38.6 | 70.9 | 1.0x |
| stock/returnable(普通学生) | student | 23.3 | 39.5 | 5.7 | 7.2 | 5.5x |
| documents(管理员) | admin | 114.3 | 127.2 | 30.0 | 31.8 | 4.0x |
| documents 第1000页 | admin | 190.3 | 252.6 | 43.7 | 49.5 | 5.1x |
| documents docType=IN | admin | 11.0 | 13.8 | 4.4 | 5.9 | 2.3x |
| documents status=PENDING | admin | 9.5 | 12.6 | 9.0 | 11.2 | 1.1x |
| documents projectNo(热点) | admin | 137.7 | 147.5 | 43.3 | 53.4 | 2.8x |
| documents projectNo(小) | admin | 11.1 | 13.5 | 4.4 | 6.0 | 2.2x |
| documents 时间范围 | admin | 133.3 | 141.2 | 30.1 | 32.9 | 4.3x |
| documents 关键字 | admin | 1642.2 | 1742.6 | 327.9 | 352.9 ⚠ >200ms | 4.9x |
| documents applicantId | admin | 41.3 | 45.8 | 4.9 | 6.4 | 7.2x |
| documents(热点学生 mine) | hotstu | 41.8 | 61.7 | 7.1 | 11.0 | 5.6x |
| documents/{id} | hotstu | 14.0 | 33.9 | 3.7 | 6.0 | 5.6x |
| transactions(管理员) | admin | 35.6 | 46.4 | 20.3 | 34.5 | 1.3x |
| transactions 第1000页 | admin | 116.3 | 141.0 | 55.8 | 64.6 | 2.2x |
| transactions txnType=RETURN | admin | 12.5 | 14.6 | 4.7 | 5.5 | 2.7x |
| transactions txnType=OUT | admin | 58.0 | 260.9 | 32.4 | 38.9 | 6.7x |
| transactions itemId | admin | 14.2 | 14.7 | 5.3 | 6.5 | 2.3x |
| transactions projectNo(热点) | admin | 93.7 | 112.6 | 32.0 | 40.0 | 2.8x |
| transactions projectNo(小) | admin | 10.8 | 18.3 | 4.1 | 5.6 | 3.3x |
| transactions semesterCode | admin | 37.2 | 55.3 | 18.9 | 19.2 | 2.9x |
| transactions 时间范围 | admin | 81.8 | 89.9 | 30.4 | 33.6 | 2.7x |
| transactions(热点学生 mine) | hotstu | 11.3 | 13.0 | 7.4 | 10.7 | 1.2x |
| transactions(热点学生)第300页 | hotstu | 37.3 | 39.3 | 25.5 | 57.7 | 0.7x |
| transactions(普通学生) | student | 8.8 | 11.6 | 4.4 | 6.5 | 1.8x |
| stocktakes | labadmin | 5.8 | 12.9 | 2.9 | 4.0 | 3.2x |
| documents/{id}/pdf | hotstu | 50.4 | 79.2 | 26.1 | 38.3 | 2.1x |
| preview/semester-summary 学期 | teacher | 159.1 | 241.9 | 99.3 | 112.2 | 2.2x |
| preview/semester-summary 全部 | teacher | 170.4 | 189.5 | 88.1 | 138.7 | 1.4x |
| preview/semester-summary 类目 | teacher | 81.7 | 88.6 | 97.7 | 141.9 | 0.6x |
| preview/fund-mapping 学期 | teacher | 1316.6 | 1395.1 | 95.0 | 111.8 | 12.5x |
| preview/fund-mapping 全部 | teacher | 499.1 | 582.5 | 75.4 | 84.6 | 6.9x |
| preview/fund-mapping 小项目 | teacher | 6.8 | 12.1 | 3.6 | 3.7 | 3.3x |
| preview/fund-mapping 时间 | teacher | 585.2 | 903.2 | 81.0 | 98.3 | 9.2x |
| semester-summary.xlsx | teacher | 250.6 | 297.2 | 98.7 | 114.6 | 2.6x |
| semester-summary.pdf | teacher | 544.3 | 720.6 | 204.8 | 220.9 ⚠ >200ms | 3.3x |
| fund-mapping.xlsx 小项目 | teacher | 47.6 | 52.4 | 30.5 | 35.4 | 1.5x |
| fund-mapping.pdf 小项目 | teacher | 145.3 | 189.5 | 86.1 | 90.8 | 2.1x |
| personal.xlsx(热点学生) | hotstu | 850.7 | 1222.7 | 353.6 | 398.9 ⚠ >200ms | 3.1x |
| personal.xlsx(普通学生) | student | 225.9 | 267.8 | 13.7 | 14.9 | 18.0x |
| inventory.xlsx | labadmin | 105.9 | 122.9 | 19.5 | 24.4 | 5.0x |
| inventory.pdf | labadmin | 388.7 | 545.7 | 114.5 | 125.8 | 4.3x |
| dashboard/overview | student | 7.3 | 10.5 | 1.1 | 1.5 | 7.0x |
| dashboard/trend | student | 6.4 | 13.0 | 1.7 | 2.6 | 5.0x |
| dashboard/trend 366天 | student | 5.4 | 13.5 | 2.1 | 3.0 | 4.5x |
| dashboard/top-items | student | 3.9 | 5.1 | 1.4 | 2.3 | 2.2x |
| dashboard/category-share | student | 4.1 | 7.1 | 1.1 | 2.0 | 3.5x |
| dashboard/my(热点学生) | hotstu | 30.8 | 39.3 | 15.1 | 17.6 | 2.2x |
| dashboard/my(普通学生) | student | 12.1 | 15.6 | 3.3 | 3.9 | 4.0x |
| alerts | labadmin | 7.1 | 9.8 | 3.4 | 3.8 | 2.6x |
| alerts status=OPEN | labadmin | 8.2 | 10.1 | 2.6 | 3.8 | 2.7x |
| notifications | labadmin | 5.4 | 7.6 | 2.1 | 2.4 | 3.2x |
| notifications unreadOnly | labadmin | 5.6 | 5.8 | 2.1 | 2.4 | 2.4x |
| notifications/unread-count | labadmin | 3.3 | 3.8 | 1.4 | 1.8 | 2.1x |
| purchase-plans | purchaser | 5.2 | 5.7 | 1.9 | 2.1 | 2.7x |
| labels/batch/{id}.png | student | 12.2 | 13.4 | 6.1 | 6.9 | 1.9x |
| labels/batches.pdf | labadmin | 25.2 | 40.0 | 10.0 | 34.9 | 1.1x |
| backups | admin | 5.5 | 9.8 | 2.1 | 2.9 | 3.4x |

共 96 个用例, p95 超过 200ms 的有 3 个; 失败 0 个。
