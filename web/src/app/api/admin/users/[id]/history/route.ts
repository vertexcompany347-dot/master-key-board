import { type NextRequest } from "next/server";
import {
  getAuthService,
  requireAdmin,
  respondWithResult,
} from "@/lib/server/http";

export async function GET(
  req: NextRequest,
  context: { params: Promise<{ id: string }> }
) {
  const adminCheck = await requireAdmin(req);
  if (!adminCheck.ok) return adminCheck.response;

  const { id } = await context.params;
  const service = getAuthService();
  const result = await service.adminGetUserHistory(id);
  return respondWithResult(result);
}
