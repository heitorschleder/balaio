import { describe, expect, it } from "vitest";
import { searchPath } from "./catalog";
import { parseSearchParams, toSearchUrl } from "./search-params";

describe("parseSearchParams", () => {
  it("reads text, filters, sort, prices in reais and page", () => {
    expect(
      parseSearchParams({ q: " cafe ", category: "cozinha", seller: "casa-aroma", sort: "price_asc", minPrice: "50", maxPrice: "120", page: "2" }),
    ).toEqual({ q: "cafe", category: "cozinha", seller: "casa-aroma", sort: "price_asc", minPrice: 50, maxPrice: 120, page: 2 });
  });

  it("drops values the catalog would reject", () => {
    expect(parseSearchParams({ q: "  ", sort: "bogus", minPrice: "-1", maxPrice: "abc", page: "x" })).toEqual({ page: 1 });
  });

  it("keeps the page inside the catalog's 1000-result window", () => {
    expect(parseSearchParams({ page: "0" }).page).toBe(1);
    expect(parseSearchParams({ page: "99" }).page).toBe(50);
  });

  it("drops a minimum above the maximum", () => {
    expect(parseSearchParams({ minPrice: "200", maxPrice: "100" })).toEqual({ maxPrice: 100, page: 1 });
  });

  it("uses the first value of a repeated parameter", () => {
    expect(parseSearchParams({ q: ["cafe", "cha"] }).q).toBe("cafe");
  });
});

describe("toSearchUrl", () => {
  it("resets to page 1 when a filter changes", () => {
    expect(toSearchUrl({ q: "cafe", page: 3 }, { category: "cozinha" })).toBe("/?q=cafe&category=cozinha");
  });

  it("keeps filters when only the page changes", () => {
    expect(toSearchUrl({ q: "cafe", category: "cozinha", page: 1 }, { page: 2 })).toBe("/?q=cafe&category=cozinha&page=2");
  });

  it("removes a filter set to undefined and builds on another base path", () => {
    expect(toSearchUrl({ category: "cozinha", sort: "newest", page: 1 }, { category: undefined }, "/sellers/casa-aroma")).toBe(
      "/sellers/casa-aroma?sort=newest",
    );
  });
});

describe("searchPath", () => {
  it("sends prices in centavos and a fixed page size", () => {
    expect(searchPath({ q: "café", minPrice: 50, maxPrice: 120, page: 2 })).toBe(
      "/search?q=caf%C3%A9&minPrice=5000&maxPrice=12000&page=2&size=20",
    );
  });
});
