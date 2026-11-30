import { NextResponse, type NextRequest } from "next/server";
import { sha256Hex } from "@/lib/server/device-proof";
import {
  getAuthService,
  getBearerToken,
  getDeviceProofHeaders,
  respondWithResult,
} from "@/lib/server/http";

export async function POST(req: NextRequest) {
  const accessToken = getBearerToken(req);
  if (!accessToken) {
    return NextResponse.json(
      { error: "MISSING_TOKEN", message: "Bearer session token is required." },
      { status: 401, headers: { "Cache-Control": "no-store" } }
    );
  }

  const rawBody = await req.text();
  const proof = getDeviceProofHeaders(req);
  const service = getAuthService();

  const result = await service.verifyAppSession({
    accessToken,
    method: "POST",
    path: "/api/app/session/verify",
    timestampMs: proof.timestampMs,
    nonce: proof.nonce,
    bodySha256Hex: sha256Hex(rawBody),
    deviceSignature: proof.deviceSignature,
  });

  return respondWithResult(result);
}
