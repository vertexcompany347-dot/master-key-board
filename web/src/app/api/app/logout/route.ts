import { NextResponse, type NextRequest } from "next/server";
import { sha256Hex } from "@/lib/server/device-proof";
import {
  getAuthService,
  getBearerToken,
  getDeviceProofHeaders,
  readRawAndParseJson,
  respondWithResult,
} from "@/lib/server/http";

interface LogoutBody {
  sessionId?: string;
  refreshToken?: string;
}

export async function POST(req: NextRequest) {
  const parsed = await readRawAndParseJson<LogoutBody>(req);
  if (!parsed) {
    return NextResponse.json(
      { error: "INVALID_JSON", message: "Malformed JSON request body." },
      { status: 400 }
    );
  }

  const proof = getDeviceProofHeaders(req);
  const service = getAuthService();
  const result = await service.logoutAppSession({
    accessToken: getBearerToken(req) ?? undefined,
    sessionId: parsed.json.sessionId,
    refreshToken: parsed.json.refreshToken,
    method: "POST",
    path: "/api/app/logout",
    timestampMs: proof.timestampMs,
    nonce: proof.nonce,
    bodySha256Hex: sha256Hex(parsed.raw),
    deviceSignature: proof.deviceSignature,
  });

  return respondWithResult(result);
}
