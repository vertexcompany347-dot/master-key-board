import crypto from "node:crypto";

export const PROOF_MAX_SKEW_MS = 5 * 60 * 1000; // +/- 5 minutes

export function sha256Hex(input: string | Buffer): string {
  return crypto.createHash("sha256").update(input).digest("hex");
}

export function validateEcPublicKeySpki(spkiBase64: string): {
  valid: true;
  publicKey: crypto.KeyObject;
  deviceKeyHash: string;
  canonicalSpkiBase64: string;
} | {
  valid: false;
  reason: string;
} {
  try {
    if (typeof spkiBase64 !== "string" || spkiBase64.length < 40 || spkiBase64.length > 1024) {
      return { valid: false, reason: "Invalid device public key length." };
    }
    const der = Buffer.from(spkiBase64.trim(), "base64");
    if (der.length < 40 || der.length > 512) {
      return { valid: false, reason: "Invalid SPKI DER encoding." };
    }
    const publicKey = crypto.createPublicKey({
      key: der,
      format: "der",
      type: "spki",
    });

    if (publicKey.asymmetricKeyType !== "ec") {
      return { valid: false, reason: "Device key must be an EC public key." };
    }
    const curve = publicKey.asymmetricKeyDetails?.namedCurve;
    if (curve !== "prime256v1" && curve !== "secp256r1") {
      return { valid: false, reason: "Device key must use EC P-256 (secp256r1)." };
    }

    const canonicalDer = publicKey.export({ format: "der", type: "spki" }) as Buffer;
    return {
      valid: true,
      publicKey,
      deviceKeyHash: sha256Hex(canonicalDer),
      canonicalSpkiBase64: canonicalDer.toString("base64"),
    };
  } catch {
    return { valid: false, reason: "Unable to parse device public key." };
  }
}

export function buildLoginCanonicalPayload(params: {
  emailNormalized: string;
  timestampMs: number;
  nonce: string;
  deviceKeyHash: string;
}): string {
  return `LOGIN\n${params.emailNormalized}\n${params.timestampMs}\n${params.nonce}\n${params.deviceKeyHash}`;
}

export function buildRequestCanonicalPayload(params: {
  method: string;
  path: string;
  timestampMs: number;
  nonce: string;
  bodySha256Hex: string;
  sessionId: string;
}): string {
  return `REQ\n${params.method.toUpperCase()}\n${params.path}\n${params.timestampMs}\n${params.nonce}\n${params.bodySha256Hex}\n${params.sessionId}`;
}

export function verifyDeviceSignature(params: {
  publicKey: crypto.KeyObject;
  canonicalPayload: string;
  signatureBase64: string;
}): boolean {
  try {
    if (typeof params.signatureBase64 !== "string" || params.signatureBase64.length < 16 || params.signatureBase64.length > 512) {
      return false;
    }
    const sigBytes = Buffer.from(params.signatureBase64.trim(), "base64");
    if (sigBytes.length < 32) {
      return false;
    }
    return crypto.verify(
      "sha256",
      Buffer.from(params.canonicalPayload, "utf8"),
      params.publicKey,
      sigBytes
    );
  } catch {
    return false;
  }
}

export function isTimestampFresh(timestampMs: number, nowMs = Date.now()): boolean {
  if (!Number.isFinite(timestampMs)) return false;
  return Math.abs(nowMs - timestampMs) <= PROOF_MAX_SKEW_MS;
}

export function isNonceFormatValid(nonce: string): boolean {
  return typeof nonce === "string" && /^[A-Za-z0-9_-]{16,128}$/.test(nonce);
}
