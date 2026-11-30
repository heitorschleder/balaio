import { describe, expect, it } from "vitest";
import { GET } from "./route";

describe("GET /seller/session/end", () => {
  it("deletes the seller cookie and opens sign-in with the reason", () => {
    const response = GET(new Request("http://web.test/seller/session/end?reason=invalid-key"));

    expect(response.status).toBe(303);
    // Relative: behind Docker, request.url carries the container address, not the host's.
    expect(response.headers.get("location")).toBe("/seller/login?reason=invalid-key");
    expect(response.headers.get("set-cookie")).toMatch(/^balaio_seller=;.*Path=\/seller.*Max-Age=0|^balaio_seller=;.*Max-Age=0.*Path=\/seller/);
  });

  it("drops reasons it does not know", () => {
    expect(GET(new Request("http://web.test/seller/session/end?reason=<script>")).headers.get("location")).toBe("/seller/login");
  });
});
