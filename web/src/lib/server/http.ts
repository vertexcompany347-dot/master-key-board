import { NextResponse, type NextRequest } from "next/server";
import { verifyAdminBearerToken } from "./firebase-admin";
import { getFirestoreStore } from "./firestore-store";
import { SmartKeyAuthService } from "./auth-service";
import type { AdminActor, ServiceResult } from "./types";

let cachedService: SmartKeyAuthService | null = null;

export function getAuthService(): SmartKeyAuthService {
  if (!cachedService) {
    cachedService = new SmartKeyAuthService(getFirestoreStore());
  }
  return cachedService;
}

export function getClientIp(req: NextRequest): string {
  const xff = req.headers.get("x-forwarded-for");
  if (xff) {
    const first = xff.split(",")[0]?.trim();
    if (first) return first;
  }
  const realIp = req.headers.get("x-real-ip")?.trim();
  if (realIp) return realIp;
  return "unknown";
}

export function getBearerToken(req: NextRequest): string | null {
  const auth = req.headers.get("authorization");
  if (!auth || !auth.startsWith("Bearer ")) return null;
  const token = auth.slice("Bearer ".length).trim();
  return token.length > 0 ? token : null;
}

export function getDeviceProofHeaders(req: NextRequest): {
  timestampMs: number;
  nonce: string;
  deviceSignature: string;
} {
  const tsRaw = req.headers.get("x-device-timestamp") ?? "";
  const timestampMs = Number(tsRaw);
  const nonce = req.headers.get("x-device-nonce") ?? "";
  const deviceSignature = req.headers.get("x-device-signature") ?? "";
  return { timestampMs, nonce, deviceSignature };
}

export function respondWithResult<T>(result: ServiceResult<T>): NextResponse {
  if (result.ok) {
    return NextResponse.json(result.data, {
      status: result.status,
      headers: { "Cache-Control": "no-store" },
    });
  }

  const headers: Record<string, string> = { "Cache-Control": "no-store" };
  if (result.retryAfterSeconds && result.retryAfterSeconds > 0) {
    headers["Retry-After"] = String(result.retryAfterSeconds);
  }

  return NextResponse.json(
    {
      error: result.code,
      message: result.message,
      ...(result.retryAfterSeconds ? { retryAfterSeconds: result.retryAfterSeconds } : {}),
    },
    { status: result.status, headers }
  );
}

export async function requireAdmin(
  req: NextRequest
): Promise<{ ok: true; admin: AdminActor } | { ok: false; response: NextResponse }> {
  const authResult = await verifyAdminBearerToken(req.headers.get("authorization"));
  if (!authResult.ok) {
    return {
      ok: false,
      response: NextResponse.json(
        { error: authResult.code, message: authResult.message },
        { status: authResult.status, headers: { "Cache-Control": "no-store" } }
      ),
    };
  }
  return { ok: true, admin: authResult.admin };
}

export async function readRawAndParseJson<T>(
  req: NextRequest
): Promise<{ raw: string; json: T } | null> {
  try {
    const raw = await req.text();
    const json = raw.trim().length === 0 ? ({} as T) : (JSON.parse(raw) as T);
    return { raw, json };
  } catch {
    return null;
  }
}
