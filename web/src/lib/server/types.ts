export type UserStatus = "active" | "disabled";

export type AuditEventType =
  | "USER_CREATED"
  | "USER_ENABLED"
  | "USER_DISABLED"
  | "USER_DELETED"
  | "PASSWORD_RESET"
  | "LOGIN_SUCCESS"
  | "LOGIN_FAILED"
  | "LOGIN_RATE_LIMITED"
  | "LOGIN_REJECTED_DISABLED"
  | "LOGIN_REJECTED_DEVICE_MISMATCH"
  | "DEVICE_BOUND"
  | "DEVICE_BINDING_RESET"
  | "LOGOUT"
  | "SESSION_REVOKED";

export type AuditActorType = "ADMIN" | "APP_USER" | "SYSTEM";

export interface AppUserRecord {
  id: string;
  email: string;
  displayName: string;
  passwordHash: string;
  status: UserStatus;
  tokenVersion: number;
  boundDeviceKeyHash: string | null;
  boundDevicePublicKey: string | null;
  boundDeviceLabel: string | null;
  boundAtMs: number | null;
  lastLoginAtMs: number | null;
  lastSeenAtMs: number | null;
  createdAtMs: number;
  updatedAtMs: number;
  createdByAdminUid: string;
  createdByAdminEmail: string;
}

export interface AppSessionRecord {
  id: string;
  userId: string;
  deviceKeyHash: string;
  deviceLabel: string | null;
  tokenVersion: number;
  refreshTokenHash: string;
  revoked: boolean;
  revokedReason: string | null;
  revokedAtMs: number | null;
  createdAtMs: number;
  lastUsedAtMs: number;
  expiresAtMs: number;
}

export interface AuditLogRecord {
  id: string;
  eventType: AuditEventType;
  targetUserId: string | null;
  targetEmail: string | null;
  actorType: AuditActorType;
  actorId: string | null;
  deviceKeyHash: string | null;
  details: string;
  createdAtMs: number;
}

export interface RateLimitRecord {
  count: number;
  windowStartMs: number;
  lockedUntilMs: number;
  updatedAtMs: number;
}

export interface AppUserPublicSummary {
  id: string;
  email: string;
  displayName: string;
  status: UserStatus;
  isDeviceBound: boolean;
  boundDeviceKeyHash: string | null;
  boundDeviceLabel: string | null;
  boundAtMs: number | null;
  lastLoginAtMs: number | null;
  lastSeenAtMs: number | null;
  createdAtMs: number;
  updatedAtMs: number;
  createdByAdminEmail: string;
  activeSessionCount: number;
}

export interface AppSessionPublicSummary {
  id: string;
  deviceKeyHash: string;
  deviceLabel: string | null;
  revoked: boolean;
  revokedReason: string | null;
  createdAtMs: number;
  lastUsedAtMs: number;
  expiresAtMs: number;
}

export interface AdminActor {
  uid: string;
  email: string;
}

export interface ServiceSuccess<T> {
  ok: true;
  status: number;
  data: T;
}

export interface ServiceError {
  ok: false;
  status: number;
  code: string;
  message: string;
  retryAfterSeconds?: number;
}

export type ServiceResult<T> = ServiceSuccess<T> | ServiceError;
