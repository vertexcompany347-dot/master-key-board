import crypto from "node:crypto";
import {
  buildLoginCanonicalPayload,
  buildRequestCanonicalPayload,
  isNonceFormatValid,
  isTimestampFresh,
  sha256Hex,
  validateEcPublicKeySpki,
  verifyDeviceSignature,
} from "./device-proof";
import {
  generateOpaqueToken,
  getRefreshSessionTtlMs,
  hashOpaqueToken,
  signAppSessionJwt,
  verifyAppSessionJwt,
} from "./jwt";
import {
  generateSecurePassword,
  hashPassword,
  normalizeEmail,
  validateEmail,
  validatePasswordStrength,
  verifyPassword,
} from "./password";
import type { AuthDataStore } from "./store";
import type {
  AdminActor,
  AppSessionPublicSummary,
  AppUserPublicSummary,
  AppUserRecord,
  AuditLogRecord,
  ServiceResult,
  UserStatus,
} from "./types";

const ACCOUNT_MAX_FAILED_ATTEMPTS = 5;
const ACCOUNT_WINDOW_MS = 15 * 60 * 1000;
const ACCOUNT_LOCKOUT_MS = 15 * 60 * 1000;

const IP_MAX_FAILED_ATTEMPTS = 20;
const IP_WINDOW_MS = 15 * 60 * 1000;
const IP_LOCKOUT_MS = 15 * 60 * 1000;

const NONCE_TTL_MS = 10 * 60 * 1000;

function toUserSummary(
  user: AppUserRecord,
  activeSessionCount: number
): AppUserPublicSummary {
  return {
    id: user.id,
    email: user.email,
    displayName: user.displayName,
    status: user.status,
    isDeviceBound: Boolean(user.boundDeviceKeyHash),
    boundDeviceKeyHash: user.boundDeviceKeyHash,
    boundDeviceLabel: user.boundDeviceLabel,
    boundAtMs: user.boundAtMs,
    lastLoginAtMs: user.lastLoginAtMs,
    lastSeenAtMs: user.lastSeenAtMs,
    createdAtMs: user.createdAtMs,
    updatedAtMs: user.updatedAtMs,
    createdByAdminEmail: user.createdByAdminEmail,
    activeSessionCount,
  };
}

function sanitizeDeviceLabel(raw: string | undefined | null): string | null {
  if (!raw || typeof raw !== "string") return null;
  const cleaned = raw.replace(/[\r\n\t]+/g, " ").trim().slice(0, 80);
  return cleaned.length > 0 ? cleaned : null;
}

function timingSafeHexEqual(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(Buffer.from(a, "utf8"), Buffer.from(b, "utf8"));
}

export class SmartKeyAuthService {
  constructor(
    private readonly store: AuthDataStore,
    private readonly options: {
      jwtSecret?: string;
      nowFn?: () => number;
    } = {}
  ) {}

  private now(): number {
    return this.options.nowFn ? this.options.nowFn() : Date.now();
  }

  // =========================================================================
  // APP USER AUTHENTICATION & DEVICE-BOUND SESSION API
  // =========================================================================

  async loginAppUser(input: {
    email: string;
    password: string;
    devicePublicKey: string;
    deviceLabel?: string;
    timestampMs: number;
    nonce: string;
    deviceSignature: string;
    clientIp: string;
  }): Promise<
    ServiceResult<{
      accessToken: string;
      accessTokenExpiresAtMs: number;
      refreshToken: string;
      sessionId: string;
      user: {
        id: string;
        email: string;
        displayName: string;
        deviceKeyHash: string;
        boundAtMs: number | null;
      };
      serverTimeMs: number;
    }>
  > {
    const nowMs = this.now();
    const emailNormalized = validateEmail(input.email ?? "");
    if (!emailNormalized || typeof input.password !== "string" || input.password.length === 0) {
      return {
        ok: false,
        status: 400,
        code: "INVALID_INPUT",
        message: "Valid email/login ID and password are required.",
      };
    }

    if (!isTimestampFresh(input.timestampMs, nowMs)) {
      return {
        ok: false,
        status: 400,
        code: "STALE_TIMESTAMP",
        message: "Device clock skew is too large. Please ensure automatic date & time is enabled.",
      };
    }

    if (!isNonceFormatValid(input.nonce)) {
      return {
        ok: false,
        status: 400,
        code: "INVALID_NONCE",
        message: "Invalid request nonce.",
      };
    }

    const keyValidation = validateEcPublicKeySpki(input.devicePublicKey);
    if (!keyValidation.valid) {
      return {
        ok: false,
        status: 400,
        code: "INVALID_DEVICE_KEY",
        message: keyValidation.reason,
      };
    }

    const ipBucket = `ip_${sha256Hex(input.clientIp || "unknown")}`;
    const acctBucket = `acct_${sha256Hex(emailNormalized)}`;

    const [ipRate, acctRate] = await Promise.all([
      this.store.checkRateLimit(ipBucket, nowMs),
      this.store.checkRateLimit(acctBucket, nowMs),
    ]);

    if (!ipRate.allowed || !acctRate.allowed) {
      const retryAfter = Math.max(ipRate.retryAfterSeconds, acctRate.retryAfterSeconds);
      return {
        ok: false,
        status: 429,
        code: "RATE_LIMITED",
        message: `Too many failed login attempts. Please try again in ${retryAfter} seconds.`,
        retryAfterSeconds: retryAfter,
      };
    }

    const loginCanonical = buildLoginCanonicalPayload({
      emailNormalized,
      timestampMs: input.timestampMs,
      nonce: input.nonce,
      deviceKeyHash: keyValidation.deviceKeyHash,
    });

    const sigValid = verifyDeviceSignature({
      publicKey: keyValidation.publicKey,
      canonicalPayload: loginCanonical,
      signatureBase64: input.deviceSignature,
    });
    if (!sigValid) {
      return {
        ok: false,
        status: 401,
        code: "INVALID_DEVICE_PROOF",
        message: "Device key signature verification failed.",
      };
    }

    const nonceAccepted = await this.store.consumeNonce(
      sha256Hex(`login:${keyValidation.deviceKeyHash}:${input.nonce}`),
      nowMs + NONCE_TTL_MS,
      nowMs
    );
    if (!nonceAccepted) {
      return {
        ok: false,
        status: 401,
        code: "REPLAY_DETECTED",
        message: "Login request nonce has already been used.",
      };
    }

    const user = await this.store.getUserByEmail(emailNormalized);
    if (!user) {
      const [ipRes, acctRes] = await Promise.all([
        this.store.recordFailedAttempt({
          bucketKey: ipBucket,
          maxAttempts: IP_MAX_FAILED_ATTEMPTS,
          windowMs: IP_WINDOW_MS,
          lockoutMs: IP_LOCKOUT_MS,
          nowMs,
        }),
        this.store.recordFailedAttempt({
          bucketKey: acctBucket,
          maxAttempts: ACCOUNT_MAX_FAILED_ATTEMPTS,
          windowMs: ACCOUNT_WINDOW_MS,
          lockoutMs: ACCOUNT_LOCKOUT_MS,
          nowMs,
        }),
      ]);

      await this.store.appendAuditLog({
        eventType: "LOGIN_FAILED",
        targetUserId: null,
        targetEmail: emailNormalized,
        actorType: "APP_USER",
        actorId: null,
        deviceKeyHash: keyValidation.deviceKeyHash,
        details: "Login failed: unknown account.",
        createdAtMs: nowMs,
      });

      if (!ipRes.allowed || !acctRes.allowed) {
        const retryAfter = Math.max(ipRes.retryAfterSeconds, acctRes.retryAfterSeconds);
        return {
          ok: false,
          status: 429,
          code: "RATE_LIMITED",
          message: `Too many failed login attempts. Please try again in ${retryAfter} seconds.`,
          retryAfterSeconds: retryAfter,
        };
      }

      return {
        ok: false,
        status: 401,
        code: "INVALID_CREDENTIALS",
        message: "Invalid login ID or password.",
      };
    }

    if (user.status !== "active") {
      await this.store.appendAuditLog({
        eventType: "LOGIN_REJECTED_DISABLED",
        targetUserId: user.id,
        targetEmail: user.email,
        actorType: "APP_USER",
        actorId: user.id,
        deviceKeyHash: keyValidation.deviceKeyHash,
        details: "Login blocked because account is disabled.",
        createdAtMs: nowMs,
      });
      return {
        ok: false,
        status: 403,
        code: "ACCOUNT_DISABLED",
        message: "Your account has been disabled by an administrator.",
      };
    }

    const passwordValid = await verifyPassword(input.password, user.passwordHash);
    if (!passwordValid) {
      const [ipRes, acctRes] = await Promise.all([
        this.store.recordFailedAttempt({
          bucketKey: ipBucket,
          maxAttempts: IP_MAX_FAILED_ATTEMPTS,
          windowMs: IP_WINDOW_MS,
          lockoutMs: IP_LOCKOUT_MS,
          nowMs,
        }),
        this.store.recordFailedAttempt({
          bucketKey: acctBucket,
          maxAttempts: ACCOUNT_MAX_FAILED_ATTEMPTS,
          windowMs: ACCOUNT_WINDOW_MS,
          lockoutMs: ACCOUNT_LOCKOUT_MS,
          nowMs,
        }),
      ]);

      const locked = !ipRes.allowed || !acctRes.allowed;
      await this.store.appendAuditLog({
        eventType: locked ? "LOGIN_RATE_LIMITED" : "LOGIN_FAILED",
        targetUserId: user.id,
        targetEmail: user.email,
        actorType: "APP_USER",
        actorId: user.id,
        deviceKeyHash: keyValidation.deviceKeyHash,
        details: locked
          ? "Account/IP temporarily rate-limited after repeated failed logins."
          : "Login failed: incorrect password.",
        createdAtMs: nowMs,
      });

      if (locked) {
        const retryAfter = Math.max(ipRes.retryAfterSeconds, acctRes.retryAfterSeconds);
        return {
          ok: false,
          status: 429,
          code: "RATE_LIMITED",
          message: `Too many failed login attempts. Please try again in ${retryAfter} seconds.`,
          retryAfterSeconds: retryAfter,
        };
      }

      return {
        ok: false,
        status: 401,
        code: "INVALID_CREDENTIALS",
        message: "Invalid login ID or password.",
      };
    }

    const deviceLabel = sanitizeDeviceLabel(input.deviceLabel);
    const bindResult = await this.store.bindOrVerifyDevice({
      userId: user.id,
      deviceKeyHash: keyValidation.deviceKeyHash,
      devicePublicKey: keyValidation.canonicalSpkiBase64,
      deviceLabel,
      nowMs,
    });

    if (bindResult.outcome === "NOT_FOUND") {
      return {
        ok: false,
        status: 401,
        code: "INVALID_CREDENTIALS",
        message: "Account no longer exists.",
      };
    }

    if (bindResult.outcome === "DISABLED") {
      return {
        ok: false,
        status: 403,
        code: "ACCOUNT_DISABLED",
        message: "Your account has been disabled by an administrator.",
      };
    }

    if (bindResult.outcome === "DEVICE_MISMATCH") {
      await this.store.appendAuditLog({
        eventType: "LOGIN_REJECTED_DEVICE_MISMATCH",
        targetUserId: user.id,
        targetEmail: user.email,
        actorType: "APP_USER",
        actorId: user.id,
        deviceKeyHash: keyValidation.deviceKeyHash,
        details: `Rejected login from unbound installation (${keyValidation.deviceKeyHash.slice(0, 12)}...). Account is bound to ${bindResult.boundDeviceKeyHash.slice(0, 12)}...`,
        createdAtMs: nowMs,
      });

      return {
        ok: false,
        status: 403,
        code: "DEVICE_MISMATCH",
        message:
          "This account is already bound to another device or app installation. Please contact your administrator to reset device binding.",
      };
    }

    // Successful password + device check -> reset per-account failure bucket
    await this.store.clearRateLimit(acctBucket);

    const activeUser = bindResult.user;
    if (bindResult.outcome === "BOUND_NEW") {
      await this.store.appendAuditLog({
        eventType: "DEVICE_BOUND",
        targetUserId: activeUser.id,
        targetEmail: activeUser.email,
        actorType: "APP_USER",
        actorId: activeUser.id,
        deviceKeyHash: keyValidation.deviceKeyHash,
        details: `Bound installation ${keyValidation.deviceKeyHash.slice(0, 12)}...${deviceLabel ? ` (${deviceLabel})` : ""}`,
        createdAtMs: nowMs,
      });
    }

    const refreshToken = generateOpaqueToken(32);
    const session = await this.store.createSession({
      userId: activeUser.id,
      deviceKeyHash: keyValidation.deviceKeyHash,
      deviceLabel: activeUser.boundDeviceLabel,
      tokenVersion: activeUser.tokenVersion,
      refreshTokenHash: hashOpaqueToken(refreshToken),
      revoked: false,
      revokedReason: null,
      revokedAtMs: null,
      createdAtMs: nowMs,
      lastUsedAtMs: nowMs,
      expiresAtMs: nowMs + getRefreshSessionTtlMs(),
    });

    const signedJwt = signAppSessionJwt(
      {
        sub: activeUser.id,
        email: activeUser.email,
        sid: session.id,
        dkh: keyValidation.deviceKeyHash,
        tv: activeUser.tokenVersion,
      },
      nowMs,
      undefined,
      this.options.jwtSecret
    );

    await this.store.appendAuditLog({
      eventType: "LOGIN_SUCCESS",
      targetUserId: activeUser.id,
      targetEmail: activeUser.email,
      actorType: "APP_USER",
      actorId: activeUser.id,
      deviceKeyHash: keyValidation.deviceKeyHash,
      details:
        bindResult.outcome === "BOUND_NEW"
          ? "First-time login and device binding completed."
          : "Signed in on bound installation.",
      createdAtMs: nowMs,
    });

    return {
      ok: true,
      status: 200,
      data: {
        accessToken: signedJwt.token,
        accessTokenExpiresAtMs: signedJwt.expiresAtMs,
        refreshToken,
        sessionId: session.id,
        user: {
          id: activeUser.id,
          email: activeUser.email,
          displayName: activeUser.displayName,
          deviceKeyHash: keyValidation.deviceKeyHash,
          boundAtMs: activeUser.boundAtMs,
        },
        serverTimeMs: nowMs,
      },
    };
  }

  private async verifyBoundDeviceRequestProof(params: {
    user: AppUserRecord;
    sessionId: string;
    method: string;
    path: string;
    timestampMs: number;
    nonce: string;
    bodySha256Hex: string;
    deviceSignature: string;
    nowMs: number;
  }): Promise<ServiceResult<true>> {
    if (!isTimestampFresh(params.timestampMs, params.nowMs)) {
      return {
        ok: false,
        status: 401,
        code: "STALE_TIMESTAMP",
        message: "Request timestamp expired.",
      };
    }
    if (!isNonceFormatValid(params.nonce)) {
      return {
        ok: false,
        status: 400,
        code: "INVALID_NONCE",
        message: "Invalid request nonce.",
      };
    }

    if (!params.user.boundDevicePublicKey || !params.user.boundDeviceKeyHash) {
      return {
        ok: false,
        status: 401,
        code: "DEVICE_UNBOUND",
        message: "Device binding was reset by an administrator. Please sign in again.",
      };
    }

    const parsedKey = validateEcPublicKeySpki(params.user.boundDevicePublicKey);
    if (!parsedKey.valid) {
      return {
        ok: false,
        status: 500,
        code: "CORRUPT_DEVICE_KEY",
        message: "Stored device key is invalid. Contact your administrator.",
      };
    }

    const canonical = buildRequestCanonicalPayload({
      method: params.method,
      path: params.path,
      timestampMs: params.timestampMs,
      nonce: params.nonce,
      bodySha256Hex: params.bodySha256Hex,
      sessionId: params.sessionId,
    });

    const sigValid = verifyDeviceSignature({
      publicKey: parsedKey.publicKey,
      canonicalPayload: canonical,
      signatureBase64: params.deviceSignature,
    });

    if (!sigValid) {
      return {
        ok: false,
        status: 401,
        code: "INVALID_DEVICE_PROOF",
        message: "Device key proof signature verification failed.",
      };
    }

    const nonceAccepted = await this.store.consumeNonce(
      sha256Hex(`req:${params.sessionId}:${params.nonce}`),
      params.nowMs + NONCE_TTL_MS,
      params.nowMs
    );
    if (!nonceAccepted) {
      return {
        ok: false,
        status: 401,
        code: "REPLAY_DETECTED",
        message: "Request nonce already used.",
      };
    }

    return { ok: true, status: 200, data: true };
  }

  async verifyAppSession(input: {
    accessToken: string;
    method: string;
    path: string;
    timestampMs: number;
    nonce: string;
    bodySha256Hex: string;
    deviceSignature: string;
  }): Promise<
    ServiceResult<{
      valid: true;
      user: {
        id: string;
        email: string;
        displayName: string;
        status: UserStatus;
        deviceKeyHash: string;
        boundAtMs: number | null;
      };
      serverTimeMs: number;
    }>
  > {
    const nowMs = this.now();
    const jwtCheck = verifyAppSessionJwt(input.accessToken, nowMs, this.options.jwtSecret);
    if (!jwtCheck.valid) {
      return {
        ok: false,
        status: 401,
        code: jwtCheck.reason === "TOKEN_EXPIRED" ? "ACCESS_TOKEN_EXPIRED" : "INVALID_SESSION",
        message:
          jwtCheck.reason === "TOKEN_EXPIRED"
            ? "Session access token expired."
            : "Invalid session token.",
      };
    }

    const claims = jwtCheck.payload;
    const [user, session] = await Promise.all([
      this.store.getUserById(claims.sub),
      this.store.getSessionById(claims.sid),
    ]);

    if (!user) {
      return {
        ok: false,
        status: 401,
        code: "ACCOUNT_NOT_FOUND",
        message: "This account no longer exists.",
      };
    }

    if (user.status !== "active") {
      return {
        ok: false,
        status: 403,
        code: "ACCOUNT_DISABLED",
        message: "Your account has been disabled by an administrator.",
      };
    }

    if (!user.boundDeviceKeyHash) {
      return {
        ok: false,
        status: 401,
        code: "DEVICE_UNBOUND",
        message: "Device binding was reset by an administrator. Please sign in again.",
      };
    }

    if (user.boundDeviceKeyHash !== claims.dkh) {
      return {
        ok: false,
        status: 403,
        code: "DEVICE_MISMATCH",
        message: "Account is bound to a different device installation.",
      };
    }

    if (
      !session ||
      session.revoked ||
      session.userId !== user.id ||
      session.deviceKeyHash !== claims.dkh ||
      session.tokenVersion !== user.tokenVersion ||
      claims.tv !== user.tokenVersion ||
      session.expiresAtMs <= nowMs
    ) {
      return {
        ok: false,
        status: 401,
        code: "SESSION_REVOKED",
        message: "Your session has been revoked. Please sign in again.",
      };
    }

    const proof = await this.verifyBoundDeviceRequestProof({
      user,
      sessionId: session.id,
      method: input.method,
      path: input.path,
      timestampMs: input.timestampMs,
      nonce: input.nonce,
      bodySha256Hex: input.bodySha256Hex,
      deviceSignature: input.deviceSignature,
      nowMs,
    });
    if (!proof.ok) return proof;

    await Promise.all([
      this.store.updateSession(session.id, { lastUsedAtMs: nowMs }),
      this.store.updateUser(user.id, { lastSeenAtMs: nowMs }),
    ]);

    return {
      ok: true,
      status: 200,
      data: {
        valid: true,
        user: {
          id: user.id,
          email: user.email,
          displayName: user.displayName,
          status: user.status,
          deviceKeyHash: user.boundDeviceKeyHash,
          boundAtMs: user.boundAtMs,
        },
        serverTimeMs: nowMs,
      },
    };
  }

  async refreshAppSession(input: {
    sessionId: string;
    refreshToken: string;
    method: string;
    path: string;
    timestampMs: number;
    nonce: string;
    bodySha256Hex: string;
    deviceSignature: string;
  }): Promise<
    ServiceResult<{
      accessToken: string;
      accessTokenExpiresAtMs: number;
      refreshToken: string;
      sessionId: string;
      user: {
        id: string;
        email: string;
        displayName: string;
        deviceKeyHash: string;
        boundAtMs: number | null;
      };
      serverTimeMs: number;
    }>
  > {
    const nowMs = this.now();
    if (!input.sessionId || !input.refreshToken) {
      return {
        ok: false,
        status: 400,
        code: "INVALID_INPUT",
        message: "sessionId and refreshToken are required.",
      };
    }

    const session = await this.store.getSessionById(input.sessionId);
    if (!session || session.revoked || session.expiresAtMs <= nowMs) {
      return {
        ok: false,
        status: 401,
        code: "SESSION_REVOKED",
        message: "Session is expired or revoked. Please sign in again.",
      };
    }

    const presentedHash = hashOpaqueToken(input.refreshToken);
    if (!timingSafeHexEqual(presentedHash, session.refreshTokenHash)) {
      return {
        ok: false,
        status: 401,
        code: "SESSION_REVOKED",
        message: "Invalid refresh token. Please sign in again.",
      };
    }

    const user = await this.store.getUserById(session.userId);
    if (!user) {
      return {
        ok: false,
        status: 401,
        code: "ACCOUNT_NOT_FOUND",
        message: "Account no longer exists.",
      };
    }

    if (user.status !== "active") {
      return {
        ok: false,
        status: 403,
        code: "ACCOUNT_DISABLED",
        message: "Your account has been disabled by an administrator.",
      };
    }

    if (!user.boundDeviceKeyHash) {
      return {
        ok: false,
        status: 401,
        code: "DEVICE_UNBOUND",
        message: "Device binding was reset by an administrator. Please sign in again.",
      };
    }

    if (
      user.boundDeviceKeyHash !== session.deviceKeyHash ||
      user.tokenVersion !== session.tokenVersion
    ) {
      return {
        ok: false,
        status: 401,
        code: "SESSION_REVOKED",
        message: "Session invalidated by administrator action. Please sign in again.",
      };
    }

    const proof = await this.verifyBoundDeviceRequestProof({
      user,
      sessionId: session.id,
      method: input.method,
      path: input.path,
      timestampMs: input.timestampMs,
      nonce: input.nonce,
      bodySha256Hex: input.bodySha256Hex,
      deviceSignature: input.deviceSignature,
      nowMs,
    });
    if (!proof.ok) return proof;

    const nextRefreshToken = generateOpaqueToken(32);
    const nextRefreshHash = hashOpaqueToken(nextRefreshToken);
    const signedJwt = signAppSessionJwt(
      {
        sub: user.id,
        email: user.email,
        sid: session.id,
        dkh: user.boundDeviceKeyHash,
        tv: user.tokenVersion,
      },
      nowMs,
      undefined,
      this.options.jwtSecret
    );

    await Promise.all([
      this.store.updateSession(session.id, {
        refreshTokenHash: nextRefreshHash,
        lastUsedAtMs: nowMs,
      }),
      this.store.updateUser(user.id, { lastSeenAtMs: nowMs }),
    ]);

    return {
      ok: true,
      status: 200,
      data: {
        accessToken: signedJwt.token,
        accessTokenExpiresAtMs: signedJwt.expiresAtMs,
        refreshToken: nextRefreshToken,
        sessionId: session.id,
        user: {
          id: user.id,
          email: user.email,
          displayName: user.displayName,
          deviceKeyHash: user.boundDeviceKeyHash,
          boundAtMs: user.boundAtMs,
        },
        serverTimeMs: nowMs,
      },
    };
  }

  async logoutAppSession(input: {
    accessToken?: string;
    sessionId?: string;
    refreshToken?: string;
    method: string;
    path: string;
    timestampMs: number;
    nonce: string;
    bodySha256Hex: string;
    deviceSignature: string;
  }): Promise<ServiceResult<{ loggedOut: true }>> {
    const nowMs = this.now();
    let targetSessionId = input.sessionId ?? "";
    let targetUserId = "";

    if (input.accessToken) {
      const jwtCheck = verifyAppSessionJwt(input.accessToken, nowMs, this.options.jwtSecret);
      if (jwtCheck.valid) {
        targetSessionId = jwtCheck.payload.sid;
        targetUserId = jwtCheck.payload.sub;
      }
    }

    if (!targetSessionId) {
      return {
        ok: false,
        status: 401,
        code: "INVALID_SESSION",
        message: "Valid session is required to log out.",
      };
    }

    const session = await this.store.getSessionById(targetSessionId);
    if (!session) {
      return { ok: true, status: 200, data: { loggedOut: true } };
    }

    if (!targetUserId && input.refreshToken) {
      if (!timingSafeHexEqual(hashOpaqueToken(input.refreshToken), session.refreshTokenHash)) {
        return {
          ok: false,
          status: 401,
          code: "INVALID_SESSION",
          message: "Invalid session credentials.",
        };
      }
      targetUserId = session.userId;
    }

    const user = await this.store.getUserById(targetUserId || session.userId);
    if (user && user.boundDevicePublicKey) {
      const proof = await this.verifyBoundDeviceRequestProof({
        user,
        sessionId: session.id,
        method: input.method,
        path: input.path,
        timestampMs: input.timestampMs,
        nonce: input.nonce,
        bodySha256Hex: input.bodySha256Hex,
        deviceSignature: input.deviceSignature,
        nowMs,
      });
      if (!proof.ok) return proof;
    }

    if (!session.revoked) {
      await this.store.updateSession(session.id, {
        revoked: true,
        revokedReason: "USER_LOGOUT",
        revokedAtMs: nowMs,
      });

      await this.store.appendAuditLog({
        eventType: "LOGOUT",
        targetUserId: session.userId,
        targetEmail: user?.email ?? null,
        actorType: "APP_USER",
        actorId: session.userId,
        deviceKeyHash: session.deviceKeyHash,
        details: "User signed out from bound device.",
        createdAtMs: nowMs,
      });
    }

    return { ok: true, status: 200, data: { loggedOut: true } };
  }

  // =========================================================================
  // ADMIN USER MANAGEMENT & AUDIT API
  // =========================================================================

  async adminCreateUser(
    admin: AdminActor,
    input: {
      email: string;
      displayName?: string;
      password?: string;
      generatePassword?: boolean;
    }
  ): Promise<
    ServiceResult<{
      user: AppUserPublicSummary;
      issuedPassword: string;
    }>
  > {
    const nowMs = this.now();
    const emailNormalized = validateEmail(input.email ?? "");
    if (!emailNormalized) {
      return {
        ok: false,
        status: 400,
        code: "INVALID_EMAIL",
        message: "Please provide a valid email / login ID (e.g. user@company.com).",
      };
    }

    const existing = await this.store.getUserByEmail(emailNormalized);
    if (existing) {
      return {
        ok: false,
        status: 409,
        code: "EMAIL_EXISTS",
        message: "An account with this login ID already exists.",
      };
    }

    let plainPassword: string;
    if (input.generatePassword) {
      plainPassword = generateSecurePassword(16);
    } else {
      const candidate = input.password ?? "";
      const pwErr = validatePasswordStrength(candidate);
      if (pwErr) {
        return {
          ok: false,
          status: 400,
          code: "WEAK_PASSWORD",
          message: pwErr,
        };
      }
      plainPassword = candidate;
    }

    const passwordHash = await hashPassword(plainPassword);
    const displayName =
      (input.displayName ?? "").trim().slice(0, 80) ||
      emailNormalized.split("@")[0] ||
      emailNormalized;

    const created = await this.store.createUser({
      email: emailNormalized,
      displayName,
      passwordHash,
      status: "active",
      tokenVersion: 1,
      boundDeviceKeyHash: null,
      boundDevicePublicKey: null,
      boundDeviceLabel: null,
      boundAtMs: null,
      lastLoginAtMs: null,
      lastSeenAtMs: null,
      createdAtMs: nowMs,
      updatedAtMs: nowMs,
      createdByAdminUid: admin.uid,
      createdByAdminEmail: admin.email,
    });

    await this.store.appendAuditLog({
      eventType: "USER_CREATED",
      targetUserId: created.id,
      targetEmail: created.email,
      actorType: "ADMIN",
      actorId: admin.email,
      deviceKeyHash: null,
      details: `Account created by ${admin.email}.`,
      createdAtMs: nowMs,
    });

    return {
      ok: true,
      status: 201,
      data: {
        user: toUserSummary(created, 0),
        issuedPassword: plainPassword,
      },
    };
  }

  async adminListUsers(options?: {
    search?: string;
    status?: "all" | UserStatus;
  }): Promise<ServiceResult<{ users: AppUserPublicSummary[] }>> {
    const [allUsers, sessionCounts] = await Promise.all([
      this.store.listUsers(),
      this.store.listActiveSessionCountsByUser(),
    ]);

    const search = normalizeEmail(options?.search ?? "");
    const statusFilter = options?.status ?? "all";

    const filtered = allUsers.filter((u) => {
      if (statusFilter !== "all" && u.status !== statusFilter) {
        return false;
      }
      if (!search) return true;
      return (
        u.email.includes(search) ||
        u.displayName.toLowerCase().includes(search) ||
        (u.boundDeviceLabel?.toLowerCase().includes(search) ?? false) ||
        (u.boundDeviceKeyHash?.toLowerCase().includes(search) ?? false)
      );
    });

    return {
      ok: true,
      status: 200,
      data: {
        users: filtered.map((u) => toUserSummary(u, sessionCounts[u.id] ?? 0)),
      },
    };
  }

  async adminSetUserStatus(
    admin: AdminActor,
    userId: string,
    status: UserStatus
  ): Promise<ServiceResult<{ user: AppUserPublicSummary; revokedSessions: number }>> {
    const nowMs = this.now();
    const existing = await this.store.getUserById(userId);
    if (!existing) {
      return {
        ok: false,
        status: 404,
        code: "USER_NOT_FOUND",
        message: "User account not found.",
      };
    }

    let revokedSessions = 0;
    const nextTokenVersion =
      status === "disabled" ? existing.tokenVersion + 1 : existing.tokenVersion;

    if (status === "disabled") {
      revokedSessions = await this.store.revokeAllSessionsForUser(
        userId,
        "ADMIN_DISABLED",
        nowMs
      );
    }

    const updated = await this.store.updateUser(userId, {
      status,
      tokenVersion: nextTokenVersion,
      updatedAtMs: nowMs,
    });

    if (!updated) {
      return {
        ok: false,
        status: 404,
        code: "USER_NOT_FOUND",
        message: "User account not found.",
      };
    }

    await this.store.appendAuditLog({
      eventType: status === "disabled" ? "USER_DISABLED" : "USER_ENABLED",
      targetUserId: updated.id,
      targetEmail: updated.email,
      actorType: "ADMIN",
      actorId: admin.email,
      deviceKeyHash: updated.boundDeviceKeyHash,
      details:
        status === "disabled"
          ? `Account disabled by ${admin.email}. Revoked ${revokedSessions} active session(s).`
          : `Account re-enabled by ${admin.email}.`,
      createdAtMs: nowMs,
    });

    const sessions = await this.store.listSessionsForUser(userId);
    const activeCount = sessions.filter((s) => !s.revoked && s.expiresAtMs > nowMs).length;

    return {
      ok: true,
      status: 200,
      data: {
        user: toUserSummary(updated, activeCount),
        revokedSessions,
      },
    };
  }

  async adminDeleteUser(
    admin: AdminActor,
    userId: string
  ): Promise<ServiceResult<{ deleted: true; deletedSessions: number }>> {
    const nowMs = this.now();
    const existing = await this.store.getUserById(userId);
    if (!existing) {
      return {
        ok: false,
        status: 404,
        code: "USER_NOT_FOUND",
        message: "User account not found.",
      };
    }

    const deletedSessions = await this.store.deleteAllSessionsForUser(userId);
    await this.store.deleteUser(userId);

    await this.store.appendAuditLog({
      eventType: "USER_DELETED",
      targetUserId: existing.id,
      targetEmail: existing.email,
      actorType: "ADMIN",
      actorId: admin.email,
      deviceKeyHash: existing.boundDeviceKeyHash,
      details: `Account permanently deleted by ${admin.email}. Removed ${deletedSessions} session(s).`,
      createdAtMs: nowMs,
    });

    return {
      ok: true,
      status: 200,
      data: { deleted: true, deletedSessions },
    };
  }

  async adminResetUserPassword(
    admin: AdminActor,
    userId: string,
    input: { password?: string; generatePassword?: boolean }
  ): Promise<
    ServiceResult<{
      user: AppUserPublicSummary;
      issuedPassword: string;
      revokedSessions: number;
    }>
  > {
    const nowMs = this.now();
    const existing = await this.store.getUserById(userId);
    if (!existing) {
      return {
        ok: false,
        status: 404,
        code: "USER_NOT_FOUND",
        message: "User account not found.",
      };
    }

    let plainPassword: string;
    if (input.generatePassword) {
      plainPassword = generateSecurePassword(16);
    } else {
      const candidate = input.password ?? "";
      const pwErr = validatePasswordStrength(candidate);
      if (pwErr) {
        return {
          ok: false,
          status: 400,
          code: "WEAK_PASSWORD",
          message: pwErr,
        };
      }
      plainPassword = candidate;
    }

    const passwordHash = await hashPassword(plainPassword);
    const revokedSessions = await this.store.revokeAllSessionsForUser(
      userId,
      "ADMIN_PASSWORD_RESET",
      nowMs
    );

    const updated = await this.store.updateUser(userId, {
      passwordHash,
      tokenVersion: existing.tokenVersion + 1,
      updatedAtMs: nowMs,
    });

    if (!updated) {
      return {
        ok: false,
        status: 404,
        code: "USER_NOT_FOUND",
        message: "User account not found.",
      };
    }

    await this.store.appendAuditLog({
      eventType: "PASSWORD_RESET",
      targetUserId: updated.id,
      targetEmail: updated.email,
      actorType: "ADMIN",
      actorId: admin.email,
      deviceKeyHash: updated.boundDeviceKeyHash,
      details: `Password reset by ${admin.email}. Revoked ${revokedSessions} active session(s).`,
      createdAtMs: nowMs,
    });

    return {
      ok: true,
      status: 200,
      data: {
        user: toUserSummary(updated, 0),
        issuedPassword: plainPassword,
        revokedSessions,
      },
    };
  }

  async adminResetDeviceBinding(
    admin: AdminActor,
    userId: string
  ): Promise<
    ServiceResult<{
      user: AppUserPublicSummary;
      revokedSessions: number;
    }>
  > {
    const nowMs = this.now();
    const existing = await this.store.getUserById(userId);
    if (!existing) {
      return {
        ok: false,
        status: 404,
        code: "USER_NOT_FOUND",
        message: "User account not found.",
      };
    }

    const previousHash = existing.boundDeviceKeyHash;
    const revokedSessions = await this.store.revokeAllSessionsForUser(
      userId,
      "ADMIN_DEVICE_BINDING_RESET",
      nowMs
    );

    const updated = await this.store.updateUser(userId, {
      boundDeviceKeyHash: null,
      boundDevicePublicKey: null,
      boundDeviceLabel: null,
      boundAtMs: null,
      tokenVersion: existing.tokenVersion + 1,
      updatedAtMs: nowMs,
    });

    if (!updated) {
      return {
        ok: false,
        status: 404,
        code: "USER_NOT_FOUND",
        message: "User account not found.",
      };
    }

    await this.store.appendAuditLog({
      eventType: "DEVICE_BINDING_RESET",
      targetUserId: updated.id,
      targetEmail: updated.email,
      actorType: "ADMIN",
      actorId: admin.email,
      deviceKeyHash: previousHash,
      details: previousHash
        ? `Released device binding (${previousHash.slice(0, 12)}...) by ${admin.email}. Revoked ${revokedSessions} session(s).`
        : `Device binding reset by ${admin.email}. Revoked ${revokedSessions} session(s).`,
      createdAtMs: nowMs,
    });

    return {
      ok: true,
      status: 200,
      data: {
        user: toUserSummary(updated, 0),
        revokedSessions,
      },
    };
  }

  async adminGetUserHistory(userId: string): Promise<
    ServiceResult<{
      user: AppUserPublicSummary;
      sessions: AppSessionPublicSummary[];
      auditLogs: AuditLogRecord[];
    }>
  > {
    const nowMs = this.now();
    const user = await this.store.getUserById(userId);
    if (!user) {
      return {
        ok: false,
        status: 404,
        code: "USER_NOT_FOUND",
        message: "User account not found.",
      };
    }

    const [sessions, auditLogs] = await Promise.all([
      this.store.listSessionsForUser(userId),
      this.store.listAuditLogs({ targetUserId: userId, limit: 50 }),
    ]);

    const activeCount = sessions.filter((s) => !s.revoked && s.expiresAtMs > nowMs).length;

    return {
      ok: true,
      status: 200,
      data: {
        user: toUserSummary(user, activeCount),
        sessions: sessions.map((s) => ({
          id: s.id,
          deviceKeyHash: s.deviceKeyHash,
          deviceLabel: s.deviceLabel,
          revoked: s.revoked,
          revokedReason: s.revokedReason,
          createdAtMs: s.createdAtMs,
          lastUsedAtMs: s.lastUsedAtMs,
          expiresAtMs: s.expiresAtMs,
        })),
        auditLogs,
      },
    };
  }

  async adminGetAuditLogs(options?: {
    targetUserId?: string;
    limit?: number;
  }): Promise<ServiceResult<{ logs: AuditLogRecord[] }>> {
    const logs = await this.store.listAuditLogs(options);
    return {
      ok: true,
      status: 200,
      data: { logs },
    };
  }
}
