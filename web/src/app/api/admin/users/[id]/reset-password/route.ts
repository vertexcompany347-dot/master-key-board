import { NextResponse, type NextRequest } from "next/server";
import {
  getAuthService,
  readRawAndParseJson,
  requireAdmin,
  respondWithResult,
} from "@/lib/server/http";

interface ResetPasswordBody {
  password?: string;
  generatePassword?: boolean;
}

export async function POST(
  req: NextRequest,
  context: { params: Promise<{ id: string }> }
) {
  const adminCheck = await requireAdmin(req);
  if (!adminCheck.ok) return adminCheck.response;

  const { id } = await context.params;
  const parsed = await readRawAndParseJson<ResetPasswordBody>(req);
  if (!parsed) {
    return NextResponse.json(
      { error: "INVALID_JSON", message: "Malformed JSON request body." },
      { status: 400 }
    );
  }

  const service = getAuthService();
  const result = await service.adminResetUserPassword(adminCheck.admin, id, {
    password: parsed.json.password,
    generatePassword: Boolean(parsed.json.generatePassword),
  });
  return respondWithResult(result);
}
