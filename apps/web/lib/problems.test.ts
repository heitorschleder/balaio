import { describe, expect, it } from "vitest";
import { ApiError } from "./http";
import { problemMessage } from "./problems";

describe("problemMessage", () => {
  it("shows the service's detail for validation problems", () => {
    expect(problemMessage(new ApiError(422, "validation", "title size must be between 3 and 120"))).toBe(
      "title size must be between 3 and 120",
    );
  });

  it("explains known problems in plain words", () => {
    expect(problemMessage(new ApiError(409, "out-of-stock", "x"))).toMatch(/stock/i);
    expect(problemMessage(new ApiError(0, "unavailable", "ECONNREFUSED"))).toMatch(/cannot be reached/);
  });

  it("names the status for a problem it does not know", () => {
    expect(problemMessage(new ApiError(418, "teapot", ""))).toContain("418");
  });
});
