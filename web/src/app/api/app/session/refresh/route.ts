import { NextResponse, type NextRequest } from "next/server";
import { sha256Hex } from "@/lib/server/device-proof";
import {
  getAuthService,
  getDeviceProofHeaders,
  readRawAndParseJson,
  respondWithResult,
} from "@/lib/server/http";

interface RefreshBody {
  sessionId?: string;
  refreshToken?: string;
}

export async function POST(req: NextRequest) {
  const parsed = await readRawAndParseJson<RefreshBody>(req);
  if (!parsed) {
    return NextResponse.json(
      { error: "INVALID_JSON", message: "Malformed JSON request body." },
      { status: 400 }
    );
  }

  const proof = getDeviceProofHeaders(req);
  const service = getAuthService();
  const result = await service.refreshAppSession({
    sessionId: parsed.json.sessionId ?? "",
    refreshToken: parsed.json.refreshToken ?? "",
    method: "POST",
    path: "/api/app/session/refresh",
    timestampMs: proof.timestampMs,
    nonce: proof.nonce,
    bodySha256Hex: sha256Hex(parsed.raw),
    deviceSignature: proof.deviceSignature,
  });

  return respondWithResult(result);
}
