import type {
  AppSessionRecord,
  AppUserRecord,
  AuditLogRecord,
} from "./types";

export interface RateLimitCheckResult {
  allowed: boolean;
  retryAfterSeconds: number;
}

export interface AuthDataStore {
  getUserById(userId: string): Promise<AppUserRecord | null>;
  getUserByEmail(emailNormalized: string): Promise<AppUserRecord | null>;
  listUsers(): Promise<AppUserRecord[]>;
  createUser(user: Omit<AppUserRecord, "id">): Promise<AppUserRecord>;
  updateUser(userId: string, patch: Partial<AppUserRecord>): Promise<AppUserRecord | null>;
  deleteUser(userId: string): Promise<boolean>;

  /**
   * Atomically checks and binds the device if unbound, or verifies the bound device matches.
   * Prevents a race condition where two phones simultaneously log in for the first time.
   */
  bindOrVerifyDevice(params: {
    userId: string;
    deviceKeyHash: string;
    devicePublicKey: string;
    deviceLabel: string | null;
    nowMs: number;
  }): Promise<
    | { outcome: "NOT_FOUND" }
    | { outcome: "DISABLED" }
    | { outcome: "DEVICE_MISMATCH"; boundDeviceKeyHash: string }
    | { outcome: "BOUND_NEW"; user: AppUserRecord }
    | { outcome: "MATCHED_EXISTING"; user: AppUserRecord }
  >;

  createSession(session: Omit<AppSessionRecord, "id">): Promise<AppSessionRecord>;
  getSessionById(sessionId: string): Promise<AppSessionRecord | null>;
  listSessionsForUser(userId: string): Promise<AppSessionRecord[]>;
  listActiveSessionCountsByUser(): Promise<Record<string, number>>;
  updateSession(sessionId: string, patch: Partial<AppSessionRecord>): Promise<void>;
  revokeAllSessionsForUser(userId: string, reason: string, nowMs: number): Promise<number>;
  deleteAllSessionsForUser(userId: string): Promise<number>;

  appendAuditLog(entry: Omit<AuditLogRecord, "id">): Promise<AuditLogRecord>;
  listAuditLogs(options?: { targetUserId?: string; limit?: number }): Promise<AuditLogRecord[]>;

  /**
   * Persistent rate limiting & brute-force lockout.
   */
  checkRateLimit(bucketKey: string, nowMs: number): Promise<RateLimitCheckResult>;
  recordFailedAttempt(params: {
    bucketKey: string;
    maxAttempts: number;
    windowMs: number;
    lockoutMs: number;
    nowMs: number;
  }): Promise<RateLimitCheckResult>;
  clearRateLimit(bucketKey: string): Promise<void>;

  /**
   * Replay protection for device-signed nonces. Returns true if nonce is fresh and recorded; false if already used.
   */
  consumeNonce(nonceKey: string, expiresAtMs: number, nowMs: number): Promise<boolean>;
}
