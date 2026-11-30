import { describe, expect, it } from "vitest";
import { idSegment } from "./ids";

describe("idSegment", () => {
  it("passes a UUID through", () => {
    expect(idSegment("00000000-0000-4000-b200-000000000002")).toBe("00000000-0000-4000-b200-000000000002");
  });

  it("refuses anything else as not found, so a route param never becomes '..' in a service URL", () => {
    for (const value of ["..", ".", "abc", "../payments", "00000000-0000-4000-b200-00000000000Z"]) {
      expect(() => idSegment(value)).toThrow(expect.objectContaining({ status: 404, type: "not-found" }));
    }
  });
});
