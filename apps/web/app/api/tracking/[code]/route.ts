import { NextResponse } from "next/server";
import { ApiError } from "@/lib/http";
import { getTracking } from "@/lib/shipping";
import { isTrackingCode } from "@/lib/tracking";

/**
 * One package, read by the server. The order page polls this when its tracking socket cannot be
 * opened (ADR 0011), so the browser still never needs shipping's HTTP API.
 */
export async function GET(_request: Request, { params }: { params: Promise<{ code: string }> }): Promise<NextResponse> {
  const { code } = await params;
  const headers = { "Cache-Control": "no-store" };
  if (!isTrackingCode(code)) return NextResponse.json({ error: "unknown tracking code" }, { status: 404, headers });
  try {
    return NextResponse.json(await getTracking(code), { headers });
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) {
      return NextResponse.json({ error: "unknown tracking code" }, { status: 404, headers });
    }
    if (error instanceof ApiError) return NextResponse.json({ error: "tracking unavailable" }, { status: 503, headers });
    throw error;
  }
}
