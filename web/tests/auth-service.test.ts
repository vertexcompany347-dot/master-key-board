import crypto from "node:crypto";
import { describe, expect, it } from "vitest";
import { SmartKeyAuthService } from "../src/lib/server/auth-service";
import {
  buildLoginCanonicalPayload,
  buildRequestCanonicalPayload,
  sha256Hex,
} from "../src/lib/server/device-proof";
import { verifyAdminBearerToken } from "../src/lib/server/firebase-admin";
import { hashPassword, verifyPassword } from "../src/lib/server/password";
import { InMemoryAuthDataStore } from "./in-memory-store";

const TEST_JWT_SECRET = "test-jwt-secret-key-at-least-32-characters-long-123456";
const ADMIN = { uid: "adm_1", email: "admin@smartkey.test" };

function generateDeviceKeyPair() {
  const { publicKey, privateKey } = crypto.generateKeyPairSync("ec", {
    namedCurve: "prime256v1",
  });
  const spkiDer = publicKey.export({ format: "der", type: "spki" }) as Buffer;
  return {
    privateKey,
    spkiBase64: spkiDer.toString("base64"),
    deviceKeyHash: sha256Hex(spkiDer),
  };
}

function signLogin(
  device: ReturnType<typeof generateDeviceKeyPair>,
  email: string,
  timestampMs: number,
  nonce: string
): string {
  const canonical = buildLoginCanonicalPayload({
    emailNormalized: email.trim().toLowerCase(),
    timestampMs,
    nonce,
    deviceKeyHash: device.deviceKeyHash,
  });
  return crypto.sign("sha256", Buffer.from(canonical, "utf8"), device.privateKey).toString("base64");
}

function signRequest(
  device: ReturnType<typeof generateDeviceKeyPair>,
  params: {
    method: string;
    path: string;
    timestampMs: number;
    nonce: string;
    body: string;
    sessionId: string;
  }
): string {
  const canonical = buildRequestCanonicalPayload({
    method: params.method,
    path: params.path,
    timestampMs: params.timestampMs,
    nonce: params.nonce,
    bodySha256Hex: sha256Hex(params.body),
    sessionId: params.sessionId,
  });
  return crypto.sign("sha256", Buffer.from(canonical, "utf8"), device.privateKey).toString("base64");
}

function randomNonce(): string {
  return crypto.randomBytes(16).toString("hex");
}

describe("Password hashing & SmartKeyAuthService", () => {
  it("hashes passwords with per-user random salt using scrypt", async () => {
    const h1 = await hashPassword("SecretPass#2026");
    const h2 = await hashPassword("SecretPass#2026");
    expect(h1).not.toBe(h2);
    expect(h1.startsWith("scrypt$")).toBe(true);
    expect(h1).not.toContain("SecretPass#2026");
    expect(await verifyPassword("SecretPass#2026", h1)).toBe(true);
    expect(await verifyPassword("WrongPassword!", h1)).toBe(false);
  });

  it("rejects missing admin bearer token", async () => {
    const res = await verifyAdminBearerToken(null);
    expect(res.ok).toBe(false);
    if (!res.ok) {
      expect(res.status).toBe(401);
    }
  });

  it("enforces admin-only user creation, one-device binding, re-login, blocking, and reset", async () => {
    let fakeNow = 1_750_000_000_000;
    const store = new InMemoryAuthDataStore();
    const service = new SmartKeyAuthService(store, {
      jwtSecret: TEST_JWT_SECRET,
      nowFn: () => fakeNow,
    });

    // 1. Admin creates user
    const created = await service.adminCreateUser(ADMIN, {
      email: "Agent01@Example.com",
      displayName: "Agent 01",
      generatePassword: true,
    });
    expect(created.ok).toBe(true);
    if (!created.ok) throw new Error("expected ok");
    expect(created.data.user.email).toBe("agent01@example.com");
    expect(created.data.issuedPassword.length).toBeGreaterThanOrEqual(12);
    expect("passwordHash" in created.data.user).toBe(false);

    const password = created.data.issuedPassword;
    const userId = created.data.user.id;

    // Duplicate email rejected
    const dup = await service.adminCreateUser(ADMIN, {
      email: "agent01@example.com",
      generatePassword: true,
    });
    expect(dup.ok).toBe(false);
    if (!dup.ok) expect(dup.status).toBe(409);

    // Admin list never leaks passwordHash
    const list = await service.adminListUsers();
    expect(list.ok).toBe(true);
    if (list.ok) {
      expect(list.data.users).toHaveLength(1);
      expect("passwordHash" in list.data.users[0]!).toBe(false);
    }

    // 2. First login on Device A binds Device A
    const deviceA = generateDeviceKeyPair();
    const nonce1 = randomNonce();
    const loginA = await service.loginAppUser({
      email: "agent01@example.com",
      password,
      devicePublicKey: deviceA.spkiBase64,
      deviceLabel: "Pixel 8 • Android 14",
      timestampMs: fakeNow,
      nonce: nonce1,
      deviceSignature: signLogin(deviceA, "agent01@example.com", fakeNow, nonce1),
      clientIp: "203.0.113.10",
    });
    expect(loginA.ok).toBe(true);
    if (!loginA.ok) throw new Error("expected loginA ok");

    // Replaying exact same login nonce fails
    const replay = await service.loginAppUser({
      email: "agent01@example.com",
      password,
      devicePublicKey: deviceA.spkiBase64,
      timestampMs: fakeNow,
      nonce: nonce1,
      deviceSignature: signLogin(deviceA, "agent01@example.com", fakeNow, nonce1),
      clientIp: "203.0.113.10",
    });
    expect(replay.ok).toBe(false);
    if (!replay.ok) expect(replay.code).toBe("REPLAY_DETECTED");

    // 3. Verify protected endpoint with Device A proof
    const verifyNonce = randomNonce();
    const verified = await service.verifyAppSession({
      accessToken: loginA.data.accessToken,
      method: "POST",
      path: "/api/app/session/verify",
      timestampMs: fakeNow,
      nonce: verifyNonce,
      bodySha256Hex: sha256Hex(""),
      deviceSignature: signRequest(deviceA, {
        method: "POST",
        path: "/api/app/session/verify",
        timestampMs: fakeNow,
        nonce: verifyNonce,
        body: "",
        sessionId: loginA.data.sessionId,
      }),
    });
    expect(verified.ok).toBe(true);

    // 4. Logout & re-login on SAME installation A succeeds
    const logoutNonce = randomNonce();
    const logoutBody = JSON.stringify({
      sessionId: loginA.data.sessionId,
      refreshToken: loginA.data.refreshToken,
    });
    const loggedOut = await service.logoutAppSession({
      accessToken: loginA.data.accessToken,
      sessionId: loginA.data.sessionId,
      refreshToken: loginA.data.refreshToken,
      method: "POST",
      path: "/api/app/logout",
      timestampMs: fakeNow,
      nonce: logoutNonce,
      bodySha256Hex: sha256Hex(logoutBody),
      deviceSignature: signRequest(deviceA, {
        method: "POST",
        path: "/api/app/logout",
        timestampMs: fakeNow,
        nonce: logoutNonce,
        body: logoutBody,
        sessionId: loginA.data.sessionId,
      }),
    });
    expect(loggedOut.ok).toBe(true);

    // Old token after logout is revoked
    const verifyAfterLogoutNonce = randomNonce();
    const afterLogoutVerify = await service.verifyAppSession({
      accessToken: loginA.data.accessToken,
      method: "POST",
      path: "/api/app/session/verify",
      timestampMs: fakeNow,
      nonce: verifyAfterLogoutNonce,
      bodySha256Hex: sha256Hex(""),
      deviceSignature: signRequest(deviceA, {
        method: "POST",
        path: "/api/app/session/verify",
        timestampMs: fakeNow,
        nonce: verifyAfterLogoutNonce,
        body: "",
        sessionId: loginA.data.sessionId,
      }),
    });
    expect(afterLogoutVerify.ok).toBe(false);
    if (!afterLogoutVerify.ok) expect(afterLogoutVerify.code).toBe("SESSION_REVOKED");

    // Re-login on same Device A succeeds
    fakeNow += 5_000;
    const nonce2 = randomNonce();
    const reloginA = await service.loginAppUser({
      email: "agent01@example.com",
      password,
      devicePublicKey: deviceA.spkiBase64,
      timestampMs: fakeNow,
      nonce: nonce2,
      deviceSignature: signLogin(deviceA, "agent01@example.com", fakeNow, nonce2),
      clientIp: "203.0.113.10",
    });
    expect(reloginA.ok).toBe(true);
    if (!reloginA.ok) throw new Error("expected reloginA ok");

    // 5. Second installation (Device B) is blocked
    const deviceB = generateDeviceKeyPair();
    const nonceB = randomNonce();
    const loginBBlocked = await service.loginAppUser({
      email: "agent01@example.com",
      password,
      devicePublicKey: deviceB.spkiBase64,
      deviceLabel: "Samsung S24 • Android 15",
      timestampMs: fakeNow,
      nonce: nonceB,
      deviceSignature: signLogin(deviceB, "agent01@example.com", fakeNow, nonceB),
      clientIp: "203.0.113.11",
    });
    expect(loginBBlocked.ok).toBe(false);
    if (!loginBBlocked.ok) {
      expect(loginBBlocked.status).toBe(403);
      expect(loginBBlocked.code).toBe("DEVICE_MISMATCH");
    }

    // 6. Admin resets device binding -> Device A session is revoked & Device B can bind
    fakeNow += 5_000;
    const resetDev = await service.adminResetDeviceBinding(ADMIN, userId);
    expect(resetDev.ok).toBe(true);
    if (resetDev.ok) {
      expect(resetDev.data.revokedSessions).toBe(1);
      expect(resetDev.data.user.isDeviceBound).toBe(false);
    }

    // Device A's existing session is now rejected
    const verifyRevokedNonce = randomNonce();
    const verifyDeviceA = await service.verifyAppSession({
      accessToken: reloginA.data.accessToken,
      method: "POST",
      path: "/api/app/session/verify",
      timestampMs: fakeNow,
      nonce: verifyRevokedNonce,
      bodySha256Hex: sha256Hex(""),
      deviceSignature: signRequest(deviceA, {
        method: "POST",
        path: "/api/app/session/verify",
        timestampMs: fakeNow,
        nonce: verifyRevokedNonce,
        body: "",
        sessionId: reloginA.data.sessionId,
      }),
    });
    expect(verifyDeviceA.ok).toBe(false);

    // Device B can now sign in and bind!
    const nonceB2 = randomNonce();
    const loginBAllowed = await service.loginAppUser({
      email: "agent01@example.com",
      password,
      devicePublicKey: deviceB.spkiBase64,
      deviceLabel: "Samsung S24 • Android 15",
      timestampMs: fakeNow,
      nonce: nonceB2,
      deviceSignature: signLogin(deviceB, "agent01@example.com", fakeNow, nonceB2),
      clientIp: "203.0.113.11",
    });
    expect(loginBAllowed.ok).toBe(true);
    if (!loginBAllowed.ok) throw new Error("expected loginBAllowed ok");

    // 7. Admin resets password -> old session revoked, old password fails, new password works
    fakeNow += 5_000;
    const pwReset = await service.adminResetUserPassword(ADMIN, userId, {
      password: "NewAdminPassword#99",
    });
    expect(pwReset.ok).toBe(true);
    if (!pwReset.ok) throw new Error("expected pwReset ok");
    expect(pwReset.data.revokedSessions).toBe(1);

    const oldPwNonce = randomNonce();
    const oldPwLogin = await service.loginAppUser({
      email: "agent01@example.com",
      password,
      devicePublicKey: deviceB.spkiBase64,
      timestampMs: fakeNow,
      nonce: oldPwNonce,
      deviceSignature: signLogin(deviceB, "agent01@example.com", fakeNow, oldPwNonce),
      clientIp: "203.0.113.11",
    });
    expect(oldPwLogin.ok).toBe(false);

    const newPwNonce = randomNonce();
    const newPwLogin = await service.loginAppUser({
      email: "agent01@example.com",
      password: "NewAdminPassword#99",
      devicePublicKey: deviceB.spkiBase64,
      timestampMs: fakeNow,
      nonce: newPwNonce,
      deviceSignature: signLogin(deviceB, "agent01@example.com", fakeNow, newPwNonce),
      clientIp: "203.0.113.11",
    });
    expect(newPwLogin.ok).toBe(true);
    if (!newPwLogin.ok) throw new Error("expected newPwLogin ok");

    // 8. Admin disables user -> online session verify fails & login blocked
    fakeNow += 5_000;
    const disabled = await service.adminSetUserStatus(ADMIN, userId, "disabled");
    expect(disabled.ok).toBe(true);

    const verifyDisabledNonce = randomNonce();
    const verifyDisabled = await service.verifyAppSession({
      accessToken: newPwLogin.data.accessToken,
      method: "POST",
      path: "/api/app/session/verify",
      timestampMs: fakeNow,
      nonce: verifyDisabledNonce,
      bodySha256Hex: sha256Hex(""),
      deviceSignature: signRequest(deviceB, {
        method: "POST",
        path: "/api/app/session/verify",
        timestampMs: fakeNow,
        nonce: verifyDisabledNonce,
        body: "",
        sessionId: newPwLogin.data.sessionId,
      }),
    });
    expect(verifyDisabled.ok).toBe(false);
    if (!verifyDisabled.ok) {
      expect(verifyDisabled.status).toBe(403);
      expect(verifyDisabled.code).toBe("ACCOUNT_DISABLED");
    }

    const disabledLoginNonce = randomNonce();
    const disabledLogin = await service.loginAppUser({
      email: "agent01@example.com",
      password: "NewAdminPassword#99",
      devicePublicKey: deviceB.spkiBase64,
      timestampMs: fakeNow,
      nonce: disabledLoginNonce,
      deviceSignature: signLogin(deviceB, "agent01@example.com", fakeNow, disabledLoginNonce),
      clientIp: "203.0.113.11",
    });
    expect(disabledLogin.ok).toBe(false);
    if (!disabledLogin.ok) expect(disabledLogin.code).toBe("ACCOUNT_DISABLED");

    // 9. History contains audit events for binding, reset, password reset, disable
    const history = await service.adminGetUserHistory(userId);
    expect(history.ok).toBe(true);
    if (history.ok) {
      const eventTypes = history.data.auditLogs.map((l) => l.eventType);
      expect(eventTypes).toContain("USER_CREATED");
      expect(eventTypes).toContain("DEVICE_BOUND");
      expect(eventTypes).toContain("LOGIN_REJECTED_DEVICE_MISMATCH");
      expect(eventTypes).toContain("DEVICE_BINDING_RESET");
      expect(eventTypes).toContain("PASSWORD_RESET");
      expect(eventTypes).toContain("USER_DISABLED");
    }
  });

  it("enforces persistent brute-force rate limiting across service instances", async () => {
    let fakeNow = 1_750_000_000_000;
    const store = new InMemoryAuthDataStore();
    const service1 = new SmartKeyAuthService(store, {
      jwtSecret: TEST_JWT_SECRET,
      nowFn: () => fakeNow,
    });

    await service1.adminCreateUser(ADMIN, {
      email: "locked@example.com",
      password: "CorrectPassword#123",
    });

    const device = generateDeviceKeyPair();
    for (let i = 0; i < 5; i++) {
      fakeNow += 1_000;
      const nonce = randomNonce();
      const attempt = await service1.loginAppUser({
        email: "locked@example.com",
        password: "WrongPassword",
        devicePublicKey: device.spkiBase64,
        timestampMs: fakeNow,
        nonce,
        deviceSignature: signLogin(device, "locked@example.com", fakeNow, nonce),
        clientIp: "198.51.100.5",
      });
      expect(attempt.ok).toBe(false);
      if (i < 4 && !attempt.ok) {
        expect(attempt.status).toBe(401);
      } else if (i === 4 && !attempt.ok) {
        expect(attempt.status).toBe(429);
        expect(attempt.code).toBe("RATE_LIMITED");
      }
    }

    // Even with correct password on a fresh service instance sharing the persistent store, lockout holds!
    const service2 = new SmartKeyAuthService(store, {
      jwtSecret: TEST_JWT_SECRET,
      nowFn: () => fakeNow + 5_000,
    });
    const nonceAfterLock = randomNonce();
    const blocked = await service2.loginAppUser({
      email: "locked@example.com",
      password: "CorrectPassword#123",
      devicePublicKey: device.spkiBase64,
      timestampMs: fakeNow + 5_000,
      nonce: nonceAfterLock,
      deviceSignature: signLogin(device, "locked@example.com", fakeNow + 5_000, nonceAfterLock),
      clientIp: "198.51.100.5",
    });
    expect(blocked.ok).toBe(false);
    if (!blocked.ok) {
      expect(blocked.status).toBe(429);
      expect(blocked.code).toBe("RATE_LIMITED");
    }
  });

  it("supports short-lived JWT refresh with rotating refresh token", async () => {
    let fakeNow = 1_750_000_000_000;
    const store = new InMemoryAuthDataStore();
    const service = new SmartKeyAuthService(store, {
      jwtSecret: TEST_JWT_SECRET,
      nowFn: () => fakeNow,
    });

    const created = await service.adminCreateUser(ADMIN, {
      email: "refresh@example.com",
      password: "RefreshPass#2026",
    });
    if (!created.ok) throw new Error("create failed");

    const device = generateDeviceKeyPair();
    const n1 = randomNonce();
    const loginRes = await service.loginAppUser({
      email: "refresh@example.com",
      password: "RefreshPass#2026",
      devicePublicKey: device.spkiBase64,
      timestampMs: fakeNow,
      nonce: n1,
      deviceSignature: signLogin(device, "refresh@example.com", fakeNow, n1),
      clientIp: "198.51.100.9",
    });
    if (!loginRes.ok) throw new Error("login failed");

    // Simulate 20 minutes offline (15-min access JWT expired)
    fakeNow += 20 * 60 * 1000;
    const vNonce = randomNonce();
    const expiredVerify = await service.verifyAppSession({
      accessToken: loginRes.data.accessToken,
      method: "POST",
      path: "/api/app/session/verify",
      timestampMs: fakeNow,
      nonce: vNonce,
      bodySha256Hex: sha256Hex(""),
      deviceSignature: signRequest(device, {
        method: "POST",
        path: "/api/app/session/verify",
        timestampMs: fakeNow,
        nonce: vNonce,
        body: "",
        sessionId: loginRes.data.sessionId,
      }),
    });
    expect(expiredVerify.ok).toBe(false);
    if (!expiredVerify.ok) expect(expiredVerify.code).toBe("ACCESS_TOKEN_EXPIRED");

    // Refresh issues fresh JWT and rotates refresh token
    const rNonce = randomNonce();
    const rBody = JSON.stringify({
      sessionId: loginRes.data.sessionId,
      refreshToken: loginRes.data.refreshToken,
    });
    const refreshed = await service.refreshAppSession({
      sessionId: loginRes.data.sessionId,
      refreshToken: loginRes.data.refreshToken,
      method: "POST",
      path: "/api/app/session/refresh",
      timestampMs: fakeNow,
      nonce: rNonce,
      bodySha256Hex: sha256Hex(rBody),
      deviceSignature: signRequest(device, {
        method: "POST",
        path: "/api/app/session/refresh",
        timestampMs: fakeNow,
        nonce: rNonce,
        body: rBody,
        sessionId: loginRes.data.sessionId,
      }),
    });
    expect(refreshed.ok).toBe(true);
    if (!refreshed.ok) throw new Error("refresh failed");
    expect(refreshed.data.refreshToken).not.toBe(loginRes.data.refreshToken);

    // Old refresh token cannot be reused
    const rNonce2 = randomNonce();
    const rBody2 = JSON.stringify({
      sessionId: loginRes.data.sessionId,
      refreshToken: loginRes.data.refreshToken,
    });
    const reused = await service.refreshAppSession({
      sessionId: loginRes.data.sessionId,
      refreshToken: loginRes.data.refreshToken,
      method: "POST",
      path: "/api/app/session/refresh",
      timestampMs: fakeNow,
      nonce: rNonce2,
      bodySha256Hex: sha256Hex(rBody2),
      deviceSignature: signRequest(device, {
        method: "POST",
        path: "/api/app/session/refresh",
        timestampMs: fakeNow,
        nonce: rNonce2,
        body: rBody2,
        sessionId: loginRes.data.sessionId,
      }),
    });
    expect(reused.ok).toBe(false);
  });
});
