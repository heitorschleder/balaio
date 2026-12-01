import { describe, expect, it } from "vitest";
import { isSampleImage, mediaPath } from "./media";

describe("mediaPath", () => {
  it("maps an image under /media to the catalog's path", () => {
    expect(mediaPath(["sample", "ca-caf-001-1.svg"])).toBe("/media/sample/ca-caf-001-1.svg");
    expect(mediaPath(["photo.webp"])).toBe("/media/photo.webp");
  });

  it("rejects traversal, encoded dots and odd characters", () => {
    expect(mediaPath(["..", "admin"])).toBeNull();
    expect(mediaPath(["sample", "..", "x.svg"])).toBeNull();
    expect(mediaPath(["%2e%2e", "x.svg"])).toBeNull();
    expect(mediaPath(["sample", "A.svg"])).toBeNull();
    expect(mediaPath(["sample", "x y.svg"])).toBeNull();
    expect(mediaPath([])).toBeNull();
  });

  it("only serves image files", () => {
    expect(mediaPath(["sample"])).toBeNull();
    expect(mediaPath(["sample", "x.html"])).toBeNull();
    expect(mediaPath(["sample.svg", "x"])).toBeNull();
  });
});

describe("isSampleImage", () => {
  it("is true for the generated sample set only", () => {
    expect(isSampleImage("/media/sample/ca-caf-001-1.svg")).toBe(true);
    expect(isSampleImage("/media/uploads/x.jpg")).toBe(false);
  });
});
