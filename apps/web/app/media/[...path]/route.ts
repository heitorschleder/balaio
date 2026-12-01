import { serviceUrl } from "@/lib/http";
import { mediaPath } from "@/lib/media";

/** Product images, streamed from the catalog so the browser never talks to it (ADR 0006, ADR 0012). */
export async function GET(_request: Request, { params }: { params: Promise<{ path: string[] }> }): Promise<Response> {
  const path = mediaPath((await params).path);
  if (!path) return new Response("Not found", { status: 404 });

  let upstream: Response;
  try {
    upstream = await fetch(serviceUrl("catalog", path), { signal: AbortSignal.timeout(10_000) });
  } catch {
    return new Response("Catalog unavailable", { status: 502 });
  }
  if (!upstream.ok) {
    await upstream.body?.cancel();
    return new Response("Not found", { status: upstream.status === 404 ? 404 : 502 });
  }

  return new Response(upstream.body, {
    headers: {
      "Content-Type": upstream.headers.get("Content-Type") ?? "application/octet-stream",
      "Cache-Control": "public, max-age=86400",
      "X-Content-Type-Options": "nosniff",
      // Opened directly, an SVG is a document: it may draw with inline styles but never run anything.
      "Content-Security-Policy": "default-src 'none'; style-src 'unsafe-inline'",
    },
  });
}
