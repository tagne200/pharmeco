// Types alignés sur les records Java du backend (voir docs/api.md).

export type Role = 'CENTER_MANAGER' | 'DISTRICT_MANAGER' | 'ADMIN';
export type MovementType = 'IN' | 'OUT' | 'ADJUSTMENT';
export type StockStatus = 'OK' | 'LOW' | 'OUT_OF_STOCK';
export type ExpiryStatus = 'OK' | 'EXPIRING_SOON' | 'EXPIRED';
export type RiskLevel = 'LOW' | 'MEDIUM' | 'HIGH';
export type AlertType = 'OUT_OF_STOCK' | 'EXPIRED' | 'LOW_STOCK' | 'EXPIRING_SOON';
export type RequestStatus = 'DRAFT' | 'SUBMITTED' | 'APPROVED' | 'REJECTED' | 'RECEIVED';
export type RequestAction = 'EDIT' | 'SUBMIT' | 'APPROVE' | 'REJECT' | 'RECEIVE';
export type AnomalyCategory = 'DAMAGED' | 'COUNT_DISCREPANCY' | 'EXPIRED' | 'OTHER';

export interface CurrentUser {
  id: string;
  username: string;
  displayName: string;
  role: Role;
  centerId?: string;
  districtId?: string;
  preferredLocale: 'fr' | 'en';
}

export interface LoginResponse {
  token: string;
  expiresAt: string;
  user: CurrentUser;
}

export interface District {
  id: string;
  code: string;
  name: string;
}

export interface Center {
  id: string;
  code: string;
  name: string;
  districtId: string;
  districtName: string;
  locality?: string;
  active: boolean;
}

export interface Product {
  id: string;
  code: string;
  name: string;
  category: string;
  unit: string;
  demo: boolean;
  active: boolean;
}

export interface RiskEstimate {
  level: RiskLevel;
  daysOfCover: number;
  averageDailyConsumption: number;
  windowDays: number;
  outMovementCount: number;
  consumedQuantity: number;
  clinical: boolean;
}

export interface ProductStock {
  productId: string;
  productCode: string;
  productName: string;
  category: string;
  unit: string;
  quantity: number;
  threshold?: number;
  status: StockStatus;
  expiringLots: number;
  expiredLots: number;
  nextExpiry?: string;
  risk?: RiskEstimate;
}

export interface LotBalance {
  lotId: string;
  lotNumber: string;
  expiryDate: string;
  quantity: number;
  expiryStatus: ExpiryStatus;
  daysToExpiry: number;
}

export interface ProductDetail {
  centerId: string;
  centerName: string;
  stock: ProductStock;
  lots: LotBalance[];
}

export interface Movement {
  id: string;
  clientRequestId: string;
  centerId: string;
  centerName: string;
  productId: string;
  productName: string;
  unit: string;
  lotId: string;
  lotNumber: string;
  expiryDate: string;
  type: MovementType;
  quantity: number;
  reason?: string;
  correctsMovementId?: string;
  replenishmentId?: string;
  occurredAt: string;
  recordedAt: string;
  recordedById: string;
  recordedByName: string;
  recordedOffline: boolean;
}

export interface Page<T> {
  items: T[];
  page: number;
  size: number;
  total: number;
}

export interface Alert {
  type: AlertType;
  centerId: string;
  centerName: string;
  productId: string;
  productCode: string;
  productName: string;
  unit: string;
  quantity: number;
  threshold?: number;
  lotId?: string;
  lotNumber?: string;
  expiryDate?: string;
  daysToExpiry?: number;
}

export interface CenterSummary {
  centerId: string;
  centerCode: string;
  centerName: string;
  districtId: string;
  districtName: string;
  locality?: string;
  outOfStock: number;
  lowStock: number;
  expiringLots: number;
  expiredLots: number;
  submittedRequests: number;
  openAnomalies: number;
}

export interface Dashboard {
  kpis: {
    centers: number;
    outOfStock: number;
    lowStock: number;
    expiringLots: number;
    expiredLots: number;
    pendingRequests: number;
    openAnomalies: number;
  };
  alerts: Alert[];
  highRisk: {
    centerId: string;
    centerName: string;
    productId: string;
    productName: string;
    unit: string;
    quantity: number;
    risk: RiskEstimate;
  }[];
  centers: CenterSummary[];
  expiryWarningDays: number;
  riskWindowDays: number;
}

export interface RequestSummary {
  id: string;
  reference: string;
  centerId: string;
  centerName: string;
  status: RequestStatus;
  lineCount: number;
  createdByName: string;
  createdAt: string;
  updatedAt: string;
}

export interface RequestLine {
  id: string;
  productId: string;
  productCode: string;
  productName: string;
  unit: string;
  requestedQuantity: number;
  approvedQuantity?: number;
  currentQuantity: number;
  threshold?: number;
  stockStatus?: StockStatus;
}

export interface RequestDetail {
  id: string;
  clientRequestId: string;
  reference: string;
  centerId: string;
  centerName: string;
  districtId: string;
  status: RequestStatus;
  note?: string;
  createdById: string;
  createdByName: string;
  createdAt: string;
  updatedAt: string;
  version: number;
  lines: RequestLine[];
  history: {
    fromStatus?: RequestStatus;
    toStatus: RequestStatus;
    actorId: string;
    actorName: string;
    comment?: string;
    changedAt: string;
  }[];
  receiptMovements: Movement[];
  allowedActions: RequestAction[];
}

export interface Anomaly {
  id: string;
  centerId: string;
  centerName: string;
  productId?: string;
  productName?: string;
  lotId?: string;
  lotNumber?: string;
  category: AnomalyCategory;
  description: string;
  status: 'OPEN' | 'RESOLVED';
  reportedByName: string;
  reportedAt: string;
  resolvedByName?: string;
  resolvedAt?: string;
  resolution?: string;
}

export interface AdminUser {
  id: string;
  username: string;
  displayName: string;
  role: Role;
  centerId?: string;
  centerName?: string;
  districtId?: string;
  districtName?: string;
  preferredLocale: 'fr' | 'en';
  active: boolean;
  createdAt: string;
}

export interface Settings {
  expiryWarningDays: number;
  riskWindowDays: number;
}

export interface AuditEntry {
  id: number;
  occurredAt: string;
  actorId?: string;
  actorName?: string;
  action: string;
  entityType?: string;
  entityId?: string;
  centerId?: string;
  details?: string;
}

export interface CreateMovementInput {
  clientRequestId: string;
  centerId: string;
  productId: string;
  lotId?: string;
  lotNumber?: string;
  expiryDate?: string;
  type: MovementType;
  quantity: number;
  reason?: string;
  occurredAt?: string;
  correctsMovementId?: string;
  recordedOffline?: boolean;
  confirmDuplicate?: boolean;
}
