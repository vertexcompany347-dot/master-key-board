import { NextResponse, type NextRequest } from "next/server";
import { requireAdmin } from "@/lib/server/http";

export async function GET(req: NextRequest) {
  const adminCheck = await requireAdmin(req);
  if (!adminCheck.ok) return adminCheck.response;

  return NextResponse.json(
    {
      ok: true,
      admin: adminCheck.admin,
    },
    { headers: { "Cache-Control": "no-store" } }
  );
}
