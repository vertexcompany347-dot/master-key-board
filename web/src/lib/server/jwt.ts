import crypto from "node:crypto";

export interface AppSessionJwtPayload {
  sub: string;
  email: string;
  sid: string;
  dkh: string;
  tv: number;
  iat: number;
  exp: number;
}

function getSigningSecret(): string {
  const secret = process.env.SESSION_JWT_SECRET;
  if (!secret || secret.length < 32) {
    throw new Error(
      "SESSION_JWT_SECRET environment variable must be configured and at least 32 characters long."
    );
  }
  return secret;
}

export function getAccessTokenTtlSeconds(): number {
  const raw = Number(process.env.APP_ACCESS_TOKEN_TTL_SECONDS ?? "900");
  if (!Number.isFinite(raw) || raw < 60 || raw > 86400) {
    return 900; // Default 15 minutes
  }
  return Math.floor(raw);
}

export function getRefreshSessionTtlMs(): number {
  const days = Number(process.env.APP_REFRESH_SESSION_TTL_DAYS ?? "30");
  const safeDays = Number.isFinite(days) && days >= 1 && days <= 90 ? days : 30;
  return safeDays * 24 * 60 * 60 * 1000;
}

export function generateOpaqueToken(bytes = 32): string {
  return crypto.randomBytes(bytes).toString("base64url");
}

export function hashOpaqueToken(token: string): string {
  return crypto.createHash("sha256").update(token, "utf8").digest("hex");
}

export function signAppSessionJwt(
  claims: Omit<AppSessionJwtPayload, "iat" | "exp">,
  nowMs = Date.now(),
  ttlSeconds = getAccessTokenTtlSeconds(),
  secretOverride?: string
): { token: string; expiresAtMs: number } {
  const secret = secretOverride ?? getSigningSecret();
  const iat = Math.floor(nowMs / 1000);
  const exp = iat + ttlSeconds;

  const header = Buffer.from(JSON.stringify({ alg: "HS256", typ: "JWT" }), "utf8").toString("base64url");
  const payload: AppSessionJwtPayload = {
    ...claims,
    iat,
    exp,
  };
  const payloadB64 = Buffer.from(JSON.stringify(payload), "utf8").toString("base64url");
  const signingInput = `${header}.${payloadB64}`;
  const sig = crypto
    .createHmac("sha256", secret)
    .update(signingInput, "utf8")
    .digest("base64url");

  return {
    token: `${signingInput}.${sig}`,
    expiresAtMs: exp * 1000,
  };
}

export function verifyAppSessionJwt(
  token: string,
  nowMs = Date.now(),
  secretOverride?: string
): { valid: true; payload: AppSessionJwtPayload } | { valid: false; reason: string } {
  try {
    const secret = secretOverride ?? getSigningSecret();
    const parts = token.split(".");
    if (parts.length !== 3) {
      return { valid: false, reason: "MALFORMED_TOKEN" };
    }
    const [headerB64, payloadB64, sigB64] = parts;
    const headerJson = JSON.parse(Buffer.from(headerB64, "base64url").toString("utf8"));
    if (headerJson.alg !== "HS256" || headerJson.typ !== "JWT") {
      return { valid: false, reason: "UNSUPPORTED_ALG" };
    }

    const expectedSig = crypto
      .createHmac("sha256", secret)
      .update(`${headerB64}.${payloadB64}`, "utf8")
      .digest();
    const actualSig = Buffer.from(sigB64, "base64url");

    if (actualSig.length !== expectedSig.length || !crypto.timingSafeEqual(actualSig, expectedSig)) {
      return { valid: false, reason: "INVALID_SIGNATURE" };
    }

    const payload = JSON.parse(Buffer.from(payloadB64, "base64url").toString("utf8")) as AppSessionJwtPayload;
    if (
      !payload.sub ||
      !payload.sid ||
      !payload.dkh ||
      typeof payload.tv !== "number" ||
      typeof payload.exp !== "number"
    ) {
      return { valid: false, reason: "INVALID_CLAIMS" };
    }

    const nowSec = Math.floor(nowMs / 1000);
    if (payload.exp <= nowSec) {
      return { valid: false, reason: "TOKEN_EXPIRED" };
    }

    return { valid: true, payload };
  } catch {
    return { valid: false, reason: "TOKEN_PARSE_ERROR" };
  }
}
