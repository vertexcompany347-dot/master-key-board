import crypto from "node:crypto";
import type { AuthDataStore, RateLimitCheckResult } from "../src/lib/server/store";
import type {
  AppSessionRecord,
  AppUserRecord,
  AuditLogRecord,
  RateLimitRecord,
} from "../src/lib/server/types";

export class InMemoryAuthDataStore implements AuthDataStore {
  public users = new Map<string, AppUserRecord>();
  public sessions = new Map<string, AppSessionRecord>();
  public audits: AuditLogRecord[] = [];
  public rateLimits = new Map<string, RateLimitRecord>();
  public nonces = new Map<string, number>();

  async getUserById(userId: string): Promise<AppUserRecord | null> {
    const u = this.users.get(userId);
    return u ? { ...u } : null;
  }

  async getUserByEmail(emailNormalized: string): Promise<AppUserRecord | null> {
    for (const u of this.users.values()) {
      if (u.email === emailNormalized) return { ...u };
    }
    return null;
  }

  async listUsers(): Promise<AppUserRecord[]> {
    return [...this.users.values()]
      .sort((a, b) => b.createdAtMs - a.createdAtMs)
      .map((u) => ({ ...u }));
  }

  async createUser(user: Omit<AppUserRecord, "id">): Promise<AppUserRecord> {
    const id = `usr_${crypto.randomUUID()}`;
    const record: AppUserRecord = { id, ...user };
    this.users.set(id, record);
    return { ...record };
  }

  async updateUser(
    userId: string,
    patch: Partial<AppUserRecord>
  ): Promise<AppUserRecord | null> {
    const existing = this.users.get(userId);
    if (!existing) return null;
    const updated: AppUserRecord = { ...existing, ...patch, id: userId };
    this.users.set(userId, updated);
    return { ...updated };
  }

  async deleteUser(userId: string): Promise<boolean> {
    return this.users.delete(userId);
  }

  async bindOrVerifyDevice(params: {
    userId: string;
    deviceKeyHash: string;
    devicePublicKey: string;
    deviceLabel: string | null;
    nowMs: number;
  }) {
    const existing = this.users.get(params.userId);
    if (!existing) return { outcome: "NOT_FOUND" as const };
    if (existing.status !== "active") return { outcome: "DISABLED" as const };

    if (!existing.boundDeviceKeyHash) {
      const updated: AppUserRecord = {
        ...existing,
        boundDeviceKeyHash: params.deviceKeyHash,
        boundDevicePublicKey: params.devicePublicKey,
        boundDeviceLabel: params.deviceLabel,
        boundAtMs: params.nowMs,
        lastLoginAtMs: params.nowMs,
        lastSeenAtMs: params.nowMs,
        updatedAtMs: params.nowMs,
      };
      this.users.set(params.userId, updated);
      return { outcome: "BOUND_NEW" as const, user: { ...updated } };
    }

    if (existing.boundDeviceKeyHash !== params.deviceKeyHash) {
      return {
        outcome: "DEVICE_MISMATCH" as const,
        boundDeviceKeyHash: existing.boundDeviceKeyHash,
      };
    }

    const updated: AppUserRecord = {
      ...existing,
      boundDeviceLabel: params.deviceLabel ?? existing.boundDeviceLabel,
      lastLoginAtMs: params.nowMs,
      lastSeenAtMs: params.nowMs,
      updatedAtMs: params.nowMs,
    };
    this.users.set(params.userId, updated);
    return { outcome: "MATCHED_EXISTING" as const, user: { ...updated } };
  }

  async createSession(
    session: Omit<AppSessionRecord, "id">
  ): Promise<AppSessionRecord> {
    const id = `ses_${crypto.randomUUID()}`;
    const rec: AppSessionRecord = { id, ...session };
    this.sessions.set(id, rec);
    return { ...rec };
  }

  async getSessionById(sessionId: string): Promise<AppSessionRecord | null> {
    const s = this.sessions.get(sessionId);
    return s ? { ...s } : null;
  }

  async listSessionsForUser(userId: string): Promise<AppSessionRecord[]> {
    return [...this.sessions.values()]
      .filter((s) => s.userId === userId)
      .sort((a, b) => b.createdAtMs - a.createdAtMs)
      .map((s) => ({ ...s }));
  }

  async listActiveSessionCountsByUser(): Promise<Record<string, number>> {
    const now = Date.now();
    const counts: Record<string, number> = {};
    for (const s of this.sessions.values()) {
      if (!s.revoked && s.expiresAtMs > now) {
        counts[s.userId] = (counts[s.userId] ?? 0) + 1;
      }
    }
    return counts;
  }

  async updateSession(
    sessionId: string,
    patch: Partial<AppSessionRecord>
  ): Promise<void> {
    const existing = this.sessions.get(sessionId);
    if (!existing) return;
    this.sessions.set(sessionId, { ...existing, ...patch, id: sessionId });
  }

  async revokeAllSessionsForUser(
    userId: string,
    reason: string,
    nowMs: number
  ): Promise<number> {
    let count = 0;
    for (const [id, s] of this.sessions.entries()) {
      if (s.userId === userId && !s.revoked) {
        this.sessions.set(id, {
          ...s,
          revoked: true,
          revokedReason: reason,
          revokedAtMs: nowMs,
        });
        count++;
      }
    }
    return count;
  }

  async deleteAllSessionsForUser(userId: string): Promise<number> {
    let count = 0;
    for (const [id, s] of this.sessions.entries()) {
      if (s.userId === userId) {
        this.sessions.delete(id);
        count++;
      }
    }
    return count;
  }

  async appendAuditLog(entry: Omit<AuditLogRecord, "id">): Promise<AuditLogRecord> {
    const rec: AuditLogRecord = { id: `aud_${crypto.randomUUID()}`, ...entry };
    this.audits.unshift(rec);
    return { ...rec };
  }

  async listAuditLogs(options?: {
    targetUserId?: string;
    limit?: number;
  }): Promise<AuditLogRecord[]> {
    const max = options?.limit ?? 50;
    return this.audits
      .filter((a) => !options?.targetUserId || a.targetUserId === options.targetUserId)
      .slice(0, max)
      .map((a) => ({ ...a }));
  }

  async checkRateLimit(
    bucketKey: string,
    nowMs: number
  ): Promise<RateLimitCheckResult> {
    const rec = this.rateLimits.get(bucketKey);
    if (!rec || rec.lockedUntilMs <= nowMs) {
      return { allowed: true, retryAfterSeconds: 0 };
    }
    return {
      allowed: false,
      retryAfterSeconds: Math.max(1, Math.ceil((rec.lockedUntilMs - nowMs) / 1000)),
    };
  }

  async recordFailedAttempt(params: {
    bucketKey: string;
    maxAttempts: number;
    windowMs: number;
    lockoutMs: number;
    nowMs: number;
  }): Promise<RateLimitCheckResult> {
    const current = this.rateLimits.get(params.bucketKey);
    if (current && current.lockedUntilMs > params.nowMs) {
      return {
        allowed: false,
        retryAfterSeconds: Math.max(
          1,
          Math.ceil((current.lockedUntilMs - params.nowMs) / 1000)
        ),
      };
    }
    const withinWindow =
      current != null && params.nowMs - current.windowStartMs <= params.windowMs;
    const nextCount = withinWindow ? current.count + 1 : 1;
    const nextWindowStart = withinWindow ? current.windowStartMs : params.nowMs;
    const locked = nextCount >= params.maxAttempts;
    const lockedUntilMs = locked ? params.nowMs + params.lockoutMs : 0;

    this.rateLimits.set(params.bucketKey, {
      count: nextCount,
      windowStartMs: nextWindowStart,
      lockedUntilMs,
      updatedAtMs: params.nowMs,
    });

    return {
      allowed: !locked,
      retryAfterSeconds: locked ? Math.ceil(params.lockoutMs / 1000) : 0,
    };
  }

  async clearRateLimit(bucketKey: string): Promise<void> {
    this.rateLimits.delete(bucketKey);
  }

  async consumeNonce(
    nonceKey: string,
    expiresAtMs: number,
    nowMs: number
  ): Promise<boolean> {
    const existing = this.nonces.get(nonceKey);
    if (existing && existing > nowMs) {
      return false;
    }
    this.nonces.set(nonceKey, expiresAtMs);
    return true;
  }
}
