import { NextResponse, type NextRequest } from "next/server";
import {
  getAuthService,
  readRawAndParseJson,
  requireAdmin,
  respondWithResult,
} from "@/lib/server/http";
import type { UserStatus } from "@/lib/server/types";

export async function GET(req: NextRequest) {
  const adminCheck = await requireAdmin(req);
  if (!adminCheck.ok) return adminCheck.response;

  const { searchParams } = new URL(req.url);
  const search = searchParams.get("search") ?? "";
  const statusParam = searchParams.get("status") ?? "all";
  const status: "all" | UserStatus =
    statusParam === "active" || statusParam === "disabled" ? statusParam : "all";

  const service = getAuthService();
  const result = await service.adminListUsers({ search, status });
  return respondWithResult(result);
}

interface CreateUserBody {
  email?: string;
  displayName?: string;
  password?: string;
  generatePassword?: boolean;
}

export async function POST(req: NextRequest) {
  const adminCheck = await requireAdmin(req);
  if (!adminCheck.ok) return adminCheck.response;

  const parsed = await readRawAndParseJson<CreateUserBody>(req);
  if (!parsed) {
    return NextResponse.json(
      { error: "INVALID_JSON", message: "Malformed JSON request body." },
      { status: 400 }
    );
  }

  const service = getAuthService();
  const result = await service.adminCreateUser(adminCheck.admin, {
    email: parsed.json.email ?? "",
    displayName: parsed.json.displayName,
    password: parsed.json.password,
    generatePassword: Boolean(parsed.json.generatePassword),
  });

  return respondWithResult(result);
}
