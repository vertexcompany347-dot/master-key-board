import { NextResponse, type NextRequest } from "next/server";
import {
  getAuthService,
  getClientIp,
  readRawAndParseJson,
  respondWithResult,
} from "@/lib/server/http";

interface LoginBody {
  email?: string;
  password?: string;
  devicePublicKey?: string;
  deviceLabel?: string;
  timestampMs?: number;
  nonce?: string;
  deviceSignature?: string;
}

export async function POST(req: NextRequest) {
  const parsed = await readRawAndParseJson<LoginBody>(req);
  if (!parsed) {
    return NextResponse.json(
      { error: "INVALID_JSON", message: "Malformed JSON request body." },
      { status: 400 }
    );
  }

  const body = parsed.json;
  const service = getAuthService();
  const result = await service.loginAppUser({
    email: body.email ?? "",
    password: body.password ?? "",
    devicePublicKey: body.devicePublicKey ?? "",
    deviceLabel: body.deviceLabel,
    timestampMs: Number(body.timestampMs),
    nonce: body.nonce ?? "",
    deviceSignature: body.deviceSignature ?? "",
    clientIp: getClientIp(req),
  });

  return respondWithResult(result);
}
