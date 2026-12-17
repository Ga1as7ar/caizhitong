/** 与 docs/API.md 一一对应的类型定义(契约) */

export type Role = 'GUEST' | 'STUDENT' | 'LAB_ADMIN' | 'TEACHER' | 'PURCHASER' | 'ADMIN';
export type TxnType = 'IN' | 'OUT' | 'RETURN' | 'SCRAP' | 'ADJUST';
export type DocStatus = 'PENDING_APPROVAL' | 'COMPLETED' | 'REJECTED' | 'CANCELLED';
export type BatchStatus = 'ACTIVE' | 'DEPLETED' | 'EXPIRED' | 'SCRAPPED';
export type AlertType = 'LOW_STOCK' | 'EXPIRING' | 'EXPIRED';
export type AlertStatus = 'OPEN' | 'ACKED' | 'RESOLVED';
export type ProjectType = 'TEACHING' | 'RESEARCH' | 'OTHER';
export type PurchaseStatus = 'DRAFT' | 'SUBMITTED' | 'APPROVED' | 'ORDERED' | 'RECEIVED' | 'CANCELLED';

export interface PageResult<T> {
  records: T[];
  total: number;
  page: number;
  size: number;
}
export interface PageParams {
  page?: number;
  size?: number;
}
export interface ImportResult {
  success: number;
  failed: number;
  errors: { row: number; message: string }[];
}

// ---- 认证/用户 ----
export interface UserVO {
  id: number;
  username: string;
  name: string;
  role: Role;
  roleLabel: string;
  email?: string;
  phone?: string;
  dept?: string;
  studentNo?: string;
  monthlyQuota?: number;
  noviceMode: boolean;
  enabled: boolean;
  lastLoginAt?: string;
  createdAt: string;
  permissions?: string[];
}
export interface TokenVO {
  accessToken: string;
  refreshToken: string;
  expiresIn: number;
  user: UserVO;
}
export interface UserOption {
  id: number;
  name: string;
  username: string;
  role: Role;
}

// ---- 基础资料 ----
export interface CategoryNode {
  id: number;
  parentId: number;
  name: string;
  code?: string;
  level: number;
  unit?: string;
  safeStock?: number;
  sort: number;
  itemCount: number;
  children: CategoryNode[];
}
export interface ItemVO {
  id: number;
  categoryId: number;
  categoryName: string;
  categoryPath: string;
  code: string;
  name: string;
  brand?: string;
  model?: string;
  spec?: string;
  unit: string;
  unitPrice: number;
  safeStock?: number;
  totalStock: number;
  lowStock: boolean;
  location?: string;
  supplierId?: number;
  supplierName?: string;
  imageFileId?: number;
  manualFileId?: number;
  hazardous: boolean;
  enabled: boolean;
  ext?: Record<string, unknown>;
  createdAt: string;
  updatedAt: string;
}
export interface ItemDetailVO extends ItemVO {
  batches: BatchVO[];
}
export interface ItemReq {
  categoryId: number;
  code?: string;
  name: string;
  brand?: string;
  model?: string;
  spec?: string;
  unit: string;
  unitPrice: number;
  safeStock?: number;
  location?: string;
  supplierId?: number;
  imageFileId?: number;
  manualFileId?: number;
  hazardous?: boolean;
  enabled?: boolean;
  ext?: Record<string, unknown>;
}
export interface ProjectVO {
  id: number;
  projectNo: string;
  name: string;
  type: ProjectType;
  courseCode?: string;
  ownerId?: number;
  ownerName?: string;
  budgetAmount?: number;
  usedAmount: number;
  fundCode?: string;
  startDate?: string;
  endDate?: string;
  enabled: boolean;
}
export interface ProjectOption {
  projectNo: string;
  name: string;
  type: ProjectType;
  courseCode?: string;
}
export interface SemesterVO {
  id: number;
  code: string;
  name: string;
  startDate: string;
  endDate: string;
  isCurrent: boolean;
}
export interface SupplierVO {
  id: number;
  name: string;
  contact?: string;
  phone?: string;
  email?: string;
  address?: string;
  remark?: string;
}
export interface AuditLogVO {
  id: number;
  userId?: number;
  username?: string;
  module: string;
  action: string;
  target?: string;
  detail?: unknown;
  ip?: string;
  userAgent?: string;
  success: boolean;
  errorMsg?: string;
  costMs?: number;
  createdAt: string;
}
export interface SysConfigVO {
  configKey: string;
  configValue: string;
  valueType: string;
  description?: string;
}

// ---- 库存 ----
export interface BatchVO {
  id: number;
  itemId: number;
  itemCode: string;
  itemName: string;
  unit: string;
  batchCode: string;
  barcode: string;
  quantity: number;
  initialQuantity: number;
  unitPrice: number;
  productionDate?: string;
  expireDate?: string;
  location?: string;
  supplierId?: number;
  supplierName?: string;
  status: BatchStatus;
  createdAt: string;
}
export interface ScanResultVO {
  type: 'BATCH' | 'ITEM';
  item: ItemVO;
  batch?: BatchVO;
  availableBatches: BatchVO[];
}
export interface InboundLine {
  itemId: number;
  qty: number;
  unitPrice?: number;
  productionDate?: string;
  expireDate?: string;
  location?: string;
  barcode?: string;
}
export interface InboundReq {
  supplierId?: number;
  remark?: string;
  source?: 'MANUAL' | 'SCAN' | 'IMPORT';
  attachments?: number[];
  lines: InboundLine[];
}
export interface OutboundReq {
  projectNo: string;
  usage: string;
  courseCode?: string;
  semesterCode?: string;
  remark?: string;
  source?: 'MANUAL' | 'SCAN';
  lines: { itemId: number; batchId?: number; qty: number }[];
}
export interface OutboundCheckVO {
  ok: boolean;
  needApproval: boolean;
  totalAmount: number;
  monthUsedAmount: number;
  /** 非学生角色不受限额约束, 后端不返回 */
  monthlyQuota?: number;
  problems: { itemId: number; itemName: string; message: string }[];
}
export interface ReturnReq {
  remark?: string;
  attachments?: number[];
  lines: { outTxnId: number; qty: number; remark?: string }[];
}
export interface ScrapReq {
  reason: string;
  attachments?: number[];
  lines: { batchId: number; qty: number; remark?: string }[];
}
export interface TxnVO {
  id: number;
  docId: number;
  docNo: string;
  batchId: number;
  batchCode: string;
  itemId: number;
  itemCode: string;
  itemName: string;
  unit: string;
  categoryId: number;
  txnType: TxnType;
  qty: number;
  unitPrice: number;
  amount: number;
  balanceAfter: number;
  userId: number;
  userName: string;
  projectNo?: string;
  courseCode?: string;
  semesterCode?: string;
  usage?: string;
  refTxnId?: number;
  returnedQty: number;
  returnableQty?: number;
  remark?: string;
  createTime: string;
}
export interface DocVO {
  id: number;
  docNo: string;
  docType: TxnType;
  status: DocStatus;
  applicantId: number;
  applicantName: string;
  approverId?: number;
  approverName?: string;
  approvedAt?: string;
  approveComment?: string;
  projectNo?: string;
  courseCode?: string;
  semesterCode?: string;
  usage?: string;
  source: string;
  totalQty: number;
  totalAmount: number;
  supplierId?: number;
  supplierName?: string;
  refDocId?: number;
  attachments: number[];
  remark?: string;
  createdAt: string;
}
export interface DocDetailVO extends DocVO {
  lines: TxnVO[];
  pendingLines?: { itemId: number; itemName: string; batchId?: number; qty: number; unitPrice: number; amount: number }[];
}
export interface StocktakeLineVO {
  id: number;
  batchId: number;
  batchCode: string;
  itemId: number;
  itemCode: string;
  itemName: string;
  unit: string;
  location?: string;
  bookQty: number;
  actualQty?: number;
  diffQty?: number;
  checkedBy?: number;
  checkedByName?: string;
  checkedAt?: string;
  remark?: string;
}
export interface StocktakeVO {
  id: number;
  stocktakeNo: string;
  title: string;
  status: 'IN_PROGRESS' | 'COMPLETED' | 'CANCELLED';
  categoryId?: number;
  categoryName?: string;
  creatorName: string;
  totalLines: number;
  checkedLines: number;
  diffLines: number;
  adjustDocId?: number;
  remark?: string;
  createdAt: string;
  finishedAt?: string;
}
export interface StocktakeDetailVO extends StocktakeVO {
  lines: StocktakeLineVO[];
}

// ---- 报表/仪表盘/预警/采购/文件 ----
export interface SummaryRow {
  categoryName: string;
  itemCode: string;
  itemName: string;
  spec?: string;
  unit: string;
  outQty: number;
  returnQty: number;
  scrapQty: number;
  netQty: number;
  outAmount: number;
  returnAmount: number;
  netAmount: number;
}
export interface FundRow {
  projectNo: string;
  projectName: string;
  projectType: ProjectType;
  fundCode?: string;
  ownerName?: string;
  courseCode?: string;
  txnCount: number;
  outAmount: number;
  returnAmount: number;
  netAmount: number;
  budgetAmount?: number;
  budgetUsedRate?: number;
}
export interface OverviewVO {
  itemCount: number;
  batchCount: number;
  totalStockAmount: number;
  lowStockCount: number;
  expiringCount: number;
  openAlertCount: number;
  todayOutCount: number;
  todayInCount: number;
  monthOutAmount: number;
  pendingApprovalCount: number;
}
export interface TrendPoint {
  date: string;
  inQty: number;
  outQty: number;
  inAmount: number;
  outAmount: number;
}
export interface TopItem {
  itemId: number;
  itemName: string;
  unit: string;
  qty: number;
  amount: number;
}
export interface CategoryShare {
  categoryId: number;
  categoryName: string;
  stockAmount: number;
  itemCount: number;
}
export interface MyDashboard {
  monthUsedAmount: number;
  monthlyQuota?: number;
  pendingReturnCount: number;
  recent: TxnVO[];
}
export interface AlertVO {
  id: number;
  itemId: number;
  itemCode: string;
  itemName: string;
  unit: string;
  batchId?: number;
  batchCode?: string;
  alertType: AlertType;
  currentQty: number;
  threshold: number;
  status: AlertStatus;
  message: string;
  notifiedAt?: string;
  notifyChannels?: string;
  handledByName?: string;
  createdAt: string;
  resolvedAt?: string;
}
export interface NotificationVO {
  id: number;
  type: string;
  title: string;
  content?: string;
  link?: string;
  isRead: boolean;
  createdAt: string;
}
export interface PurchasePlanLine {
  id?: number;
  itemId: number;
  itemCode?: string;
  itemName?: string;
  unit?: string;
  currentStock?: number;
  safeStock?: number;
  alertId?: number;
  qty: number;
  estPrice: number;
  amount?: number;
  remark?: string;
}
export interface PurchasePlanVO {
  id: number;
  planNo: string;
  title: string;
  status: PurchaseStatus;
  creatorId: number;
  creatorName: string;
  approverId?: number;
  approverName?: string;
  supplierId?: number;
  supplierName?: string;
  totalAmount: number;
  contractFileId?: number;
  remark?: string;
  createdAt: string;
  updatedAt: string;
}
export interface PurchasePlanDetailVO extends PurchasePlanVO {
  lines: PurchasePlanLine[];
}
export interface FileVO {
  id: number;
  originalName: string;
  contentType: string;
  sizeBytes: number;
  bizType: string;
  bizId?: number;
  url: string;
  createdAt: string;
}
export interface BackupRecordVO {
  id: number;
  fileName: string;
  sizeBytes?: number;
  status: 'SUCCESS' | 'FAILED';
  message?: string;
  startedAt: string;
  finishedAt?: string;
}
