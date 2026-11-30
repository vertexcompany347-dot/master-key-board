import { type NextRequest } from "next/server";
import {
  getAuthService,
  requireAdmin,
  respondWithResult,
} from "@/lib/server/http";

export async function GET(req: NextRequest) {
  const adminCheck = await requireAdmin(req);
  if (!adminCheck.ok) return adminCheck.response;

  const { searchParams } = new URL(req.url);
  const targetUserId = searchParams.get("userId") ?? undefined;
  const limitRaw = Number(searchParams.get("limit") ?? "60");
  const limit = Number.isFinite(limitRaw) ? limitRaw : 60;

  const service = getAuthService();
  const result = await service.adminGetAuditLogs({ targetUserId, limit });
  return respondWithResult(result);
}
