import { ApiError, serviceUrl } from "@/lib/http";
import { idSegment } from "@/lib/ids";
import { getOrder } from "@/lib/orders";

const HEADERS = { "Cache-Control": "no-store" };

const notFound = () => new Response("No invoice XML here", { status: 404, headers: HEADERS });
const unavailable = () =>
  new Response("Invoices are unavailable right now. Try again in a moment.", { status: 503, headers: HEADERS });

/**
 * The XML of a seller's invoice for an order, as a download. The browser never talks to orders
 * (ADR 0006), so this streams it from there. The order is read first: it holds the access key the
 * file is named after (an NF-e XML is filed by its key), and it shows whether the seller has a
 * numbered invoice at all before Talão is asked for one.
 */
export async function GET(
  _request: Request,
  { params }: { params: Promise<{ id: string; sellerId: string }> },
): Promise<Response> {
  const { id, sellerId: rawSellerId } = await params;
  // idSegment accepts a UUID in either case, so the comparison below ignores case too.
  const sellerId = rawSellerId.toLowerCase();
  let accessKey: string | undefined;
  try {
    idSegment(id);
    idSegment(sellerId);
    const order = await getOrder(id);
    accessKey = order.invoices?.find((invoice) => invoice.sellerId.toLowerCase() === sellerId)?.accessKey;
  } catch (error) {
    if (error instanceof ApiError) return error.status === 404 ? notFound() : unavailable();
    throw error;
  }
  if (!accessKey) return notFound();

  let upstream: Response;
  try {
    upstream = await fetch(serviceUrl("orders", `/orders/${id}/invoices/${sellerId}/xml`), {
      headers: { Accept: "application/xml" },
      cache: "no-store",
      signal: AbortSignal.timeout(10_000),
    });
  } catch {
    return unavailable();
  }
  if (!upstream.ok) {
    await upstream.body?.cancel();
    return upstream.status === 404 ? notFound() : unavailable();
  }
  return new Response(upstream.body, {
    headers: {
      ...HEADERS,
      "Content-Type": "application/xml",
      "Content-Disposition": `attachment; filename="nfe-${accessKey}.xml"`,
      "X-Content-Type-Options": "nosniff",
    },
  });
}
