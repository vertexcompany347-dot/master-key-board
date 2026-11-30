import { NextResponse, type NextRequest } from "next/server";
import {
  getAuthService,
  readRawAndParseJson,
  requireAdmin,
  respondWithResult,
} from "@/lib/server/http";

interface PatchUserBody {
  status?: "active" | "disabled";
}

export async function PATCH(
  req: NextRequest,
  context: { params: Promise<{ id: string }> }
) {
  const adminCheck = await requireAdmin(req);
  if (!adminCheck.ok) return adminCheck.response;

  const { id } = await context.params;
  const parsed = await readRawAndParseJson<PatchUserBody>(req);
  if (!parsed || (parsed.json.status !== "active" && parsed.json.status !== "disabled")) {
    return NextResponse.json(
      { error: "INVALID_INPUT", message: "status must be 'active' or 'disabled'." },
      { status: 400 }
    );
  }

  const service = getAuthService();
  const result = await service.adminSetUserStatus(
    adminCheck.admin,
    id,
    parsed.json.status
  );
  return respondWithResult(result);
}

export async function DELETE(
  req: NextRequest,
  context: { params: Promise<{ id: string }> }
) {
  const adminCheck = await requireAdmin(req);
  if (!adminCheck.ok) return adminCheck.response;

  const { id } = await context.params;
  const service = getAuthService();
  const result = await service.adminDeleteUser(adminCheck.admin, id);
  return respondWithResult(result);
}
