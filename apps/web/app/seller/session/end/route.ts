import { NextResponse } from "next/server";
import { isSignInReason, SELLER_COOKIE, SELLER_COOKIE_PATH } from "@/lib/seller-session";

/**
 * Ends the seller session and opens sign-in; used where a page cannot change cookies itself.
 * The Location is relative: behind Docker, request.url carries the container's own address.
 */
export function GET(request: Request): NextResponse {
  const reason = new URL(request.url).searchParams.get("reason");
  const location = isSignInReason(reason) ? `/seller/login?reason=${reason}` : "/seller/login";
  const response = new NextResponse(null, { status: 303, headers: { Location: location } });
  response.cookies.set(SELLER_COOKIE, "", { path: SELLER_COOKIE_PATH, maxAge: 0 });
  return response;
}
