import type { Firestore } from "firebase-admin/firestore";
import { getAdminFirestore } from "./firebase-admin";
import type { AuthDataStore, RateLimitCheckResult } from "./store";
import type {
  AppSessionRecord,
  AppUserRecord,
  AuditLogRecord,
  RateLimitRecord,
} from "./types";

const COL_USERS = "app_users";
const COL_SESSIONS = "app_sessions";
const COL_AUDIT = "audit_logs";
const COL_RATE_LIMITS = "rate_limits";
const COL_NONCES = "used_nonces";

export class FirestoreAuthDataStore implements AuthDataStore {
  private readonly db: Firestore;

  constructor(db?: Firestore) {
    this.db = db ?? getAdminFirestore();
  }

  async getUserById(userId: string): Promise<AppUserRecord | null> {
    const snap = await this.db.collection(COL_USERS).doc(userId).get();
    if (!snap.exists) return null;
    return { id: snap.id, ...(snap.data() as Omit<AppUserRecord, "id">) };
  }

  async getUserByEmail(emailNormalized: string): Promise<AppUserRecord | null> {
    const snap = await this.db
      .collection(COL_USERS)
      .where("email", "==", emailNormalized)
      .limit(1)
      .get();
    if (snap.empty) return null;
    const doc = snap.docs[0]!;
    return { id: doc.id, ...(doc.data() as Omit<AppUserRecord, "id">) };
  }

  async listUsers(): Promise<AppUserRecord[]> {
    const snap = await this.db
      .collection(COL_USERS)
      .orderBy("createdAtMs", "desc")
      .get();
    return snap.docs.map((d) => ({
      id: d.id,
      ...(d.data() as Omit<AppUserRecord, "id">),
    }));
  }

  async createUser(user: Omit<AppUserRecord, "id">): Promise<AppUserRecord> {
    const ref = this.db.collection(COL_USERS).doc();
    await ref.set(user);
    return { id: ref.id, ...user };
  }

  async updateUser(
    userId: string,
    patch: Partial<AppUserRecord>
  ): Promise<AppUserRecord | null> {
    const ref = this.db.collection(COL_USERS).doc(userId);
    const updated = await this.db.runTransaction(async (tx) => {
      const snap = await tx.get(ref);
      if (!snap.exists) return null;
      const cleanPatch = { ...patch };
      delete (cleanPatch as Partial<AppUserRecord>).id;
      tx.update(ref, cleanPatch);
      const current = snap.data() as Omit<AppUserRecord, "id">;
      return { id: snap.id, ...current, ...cleanPatch };
    });
    return updated;
  }

  async deleteUser(userId: string): Promise<boolean> {
    const ref = this.db.collection(COL_USERS).doc(userId);
    const snap = await ref.get();
    if (!snap.exists) return false;
    await ref.delete();
    return true;
  }

  async bindOrVerifyDevice(params: {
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
  > {
    const ref = this.db.collection(COL_USERS).doc(params.userId);
    return this.db.runTransaction(async (tx) => {
      const snap = await tx.get(ref);
      if (!snap.exists) return { outcome: "NOT_FOUND" as const };
      const data = snap.data() as Omit<AppUserRecord, "id">;
      if (data.status !== "active") {
        return { outcome: "DISABLED" as const };
      }

      if (!data.boundDeviceKeyHash) {
        const patch: Partial<AppUserRecord> = {
          boundDeviceKeyHash: params.deviceKeyHash,
          boundDevicePublicKey: params.devicePublicKey,
          boundDeviceLabel: params.deviceLabel,
          boundAtMs: params.nowMs,
          lastLoginAtMs: params.nowMs,
          lastSeenAtMs: params.nowMs,
          updatedAtMs: params.nowMs,
        };
        tx.update(ref, patch);
        return {
          outcome: "BOUND_NEW" as const,
          user: { id: snap.id, ...data, ...patch },
        };
      }

      if (data.boundDeviceKeyHash !== params.deviceKeyHash) {
        return {
          outcome: "DEVICE_MISMATCH" as const,
          boundDeviceKeyHash: data.boundDeviceKeyHash,
        };
      }

      const patch: Partial<AppUserRecord> = {
        boundDeviceLabel: params.deviceLabel ?? data.boundDeviceLabel,
        lastLoginAtMs: params.nowMs,
        lastSeenAtMs: params.nowMs,
        updatedAtMs: params.nowMs,
      };
      tx.update(ref, patch);
      return {
        outcome: "MATCHED_EXISTING" as const,
        user: { id: snap.id, ...data, ...patch },
      };
    });
  }

  async createSession(
    session: Omit<AppSessionRecord, "id">
  ): Promise<AppSessionRecord> {
    const ref = this.db.collection(COL_SESSIONS).doc();
    await ref.set(session);
    return { id: ref.id, ...session };
  }

  async getSessionById(sessionId: string): Promise<AppSessionRecord | null> {
    const snap = await this.db.collection(COL_SESSIONS).doc(sessionId).get();
    if (!snap.exists) return null;
    return { id: snap.id, ...(snap.data() as Omit<AppSessionRecord, "id">) };
  }

  async listSessionsForUser(userId: string): Promise<AppSessionRecord[]> {
    const snap = await this.db
      .collection(COL_SESSIONS)
      .where("userId", "==", userId)
      .get();
    return snap.docs
      .map((d) => ({
        id: d.id,
        ...(d.data() as Omit<AppSessionRecord, "id">),
      }))
      .sort((a, b) => b.createdAtMs - a.createdAtMs)
      .slice(0, 50);
  }

  async listActiveSessionCountsByUser(): Promise<Record<string, number>> {
    const nowMs = Date.now();
    const snap = await this.db
      .collection(COL_SESSIONS)
      .where("revoked", "==", false)
      .get();
    const counts: Record<string, number> = {};
    for (const doc of snap.docs) {
      const data = doc.data() as Omit<AppSessionRecord, "id">;
      if (data.expiresAtMs > nowMs) {
        counts[data.userId] = (counts[data.userId] ?? 0) + 1;
      }
    }
    return counts;
  }

  async updateSession(
    sessionId: string,
    patch: Partial<AppSessionRecord>
  ): Promise<void> {
    const cleanPatch = { ...patch };
    delete (cleanPatch as Partial<AppSessionRecord>).id;
    await this.db.collection(COL_SESSIONS).doc(sessionId).update(cleanPatch);
  }

  async revokeAllSessionsForUser(
    userId: string,
    reason: string,
    nowMs: number
  ): Promise<number> {
    const snap = await this.db
      .collection(COL_SESSIONS)
      .where("userId", "==", userId)
      .get();

    const activeDocs = snap.docs.filter((doc) => {
      const data = doc.data() as Partial<AppSessionRecord>;
      return data.revoked !== true;
    });
    if (activeDocs.length === 0) return 0;

    let count = 0;
    const batchSize = 400;
    for (let i = 0; i < activeDocs.length; i += batchSize) {
      const batch = this.db.batch();
      const slice = activeDocs.slice(i, i + batchSize);
      for (const doc of slice) {
        batch.update(doc.ref, {
          revoked: true,
          revokedReason: reason,
          revokedAtMs: nowMs,
        });
        count++;
      }
      await batch.commit();
    }
    return count;
  }

  async deleteAllSessionsForUser(userId: string): Promise<number> {
    const snap = await this.db
      .collection(COL_SESSIONS)
      .where("userId", "==", userId)
      .get();

    if (snap.empty) return 0;

    let count = 0;
    const batchSize = 400;
    for (let i = 0; i < snap.docs.length; i += batchSize) {
      const batch = this.db.batch();
      for (const doc of snap.docs.slice(i, i + batchSize)) {
        batch.delete(doc.ref);
        count++;
      }
      await batch.commit();
    }
    return count;
  }

  async appendAuditLog(
    entry: Omit<AuditLogRecord, "id">
  ): Promise<AuditLogRecord> {
    const ref = this.db.collection(COL_AUDIT).doc();
    await ref.set(entry);
    return { id: ref.id, ...entry };
  }

  async listAuditLogs(options?: {
    targetUserId?: string;
    limit?: number;
  }): Promise<AuditLogRecord[]> {
    const max = Math.min(200, Math.max(1, options?.limit ?? 50));
    if (options?.targetUserId) {
      const snap = await this.db
        .collection(COL_AUDIT)
        .where("targetUserId", "==", options.targetUserId)
        .get();
      return snap.docs
        .map((d) => ({
          id: d.id,
          ...(d.data() as Omit<AuditLogRecord, "id">),
        }))
        .sort((a, b) => b.createdAtMs - a.createdAtMs)
        .slice(0, max);
    }

    const snap = await this.db
      .collection(COL_AUDIT)
      .orderBy("createdAtMs", "desc")
      .limit(max)
      .get();
    return snap.docs.map((d) => ({
      id: d.id,
      ...(d.data() as Omit<AuditLogRecord, "id">),
    }));
  }

  async checkRateLimit(
    bucketKey: string,
    nowMs: number
  ): Promise<RateLimitCheckResult> {
    const snap = await this.db.collection(COL_RATE_LIMITS).doc(bucketKey).get();
    if (!snap.exists) {
      return { allowed: true, retryAfterSeconds: 0 };
    }
    const rec = snap.data() as RateLimitRecord;
    if (rec.lockedUntilMs > nowMs) {
      return {
        allowed: false,
        retryAfterSeconds: Math.max(1, Math.ceil((rec.lockedUntilMs - nowMs) / 1000)),
      };
    }
    return { allowed: true, retryAfterSeconds: 0 };
  }

  async recordFailedAttempt(params: {
    bucketKey: string;
    maxAttempts: number;
    windowMs: number;
    lockoutMs: number;
    nowMs: number;
  }): Promise<RateLimitCheckResult> {
    const ref = this.db.collection(COL_RATE_LIMITS).doc(params.bucketKey);
    return this.db.runTransaction(async (tx) => {
      const snap = await tx.get(ref);
      const current = snap.exists ? (snap.data() as RateLimitRecord) : null;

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

      const updated: RateLimitRecord = {
        count: nextCount,
        windowStartMs: nextWindowStart,
        lockedUntilMs,
        updatedAtMs: params.nowMs,
      };
      tx.set(ref, updated);

      return {
        allowed: !locked,
        retryAfterSeconds: locked ? Math.ceil(params.lockoutMs / 1000) : 0,
      };
    });
  }

  async clearRateLimit(bucketKey: string): Promise<void> {
    await this.db.collection(COL_RATE_LIMITS).doc(bucketKey).delete();
  }

  async consumeNonce(
    nonceKey: string,
    expiresAtMs: number,
    nowMs: number
  ): Promise<boolean> {
    const ref = this.db.collection(COL_NONCES).doc(nonceKey);
    return this.db.runTransaction(async (tx) => {
      const snap = await tx.get(ref);
      if (snap.exists) {
        const data = snap.data() as { expiresAtMs?: number };
        if ((data.expiresAtMs ?? 0) > nowMs) {
          return false; // Replay detected!
        }
      }
      tx.set(ref, { expiresAtMs, createdAtMs: nowMs });
      return true;
    });
  }
}

let cachedStore: FirestoreAuthDataStore | null = null;
export function getFirestoreStore(): FirestoreAuthDataStore {
  if (!cachedStore) {
    cachedStore = new FirestoreAuthDataStore();
  }
  return cachedStore;
}
