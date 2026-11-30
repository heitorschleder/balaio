import { serviceFetch } from "./http";
import { idSegment } from "./ids";
import { PAGE_SIZE, type StoreQuery } from "./search-params";
import type { Category, PublicProduct, SearchResult, SellerView } from "./types";

/** Public catalog reads for the storefront. Seller calls live in lib/seller-api.ts. */

/** The catalog's /search path for a storefront query; prices go out in centavos. */
export function searchPath(query: StoreQuery): string {
  const params = new URLSearchParams();
  if (query.q) params.set("q", query.q);
  if (query.category) params.set("category", query.category);
  if (query.seller) params.set("seller", query.seller);
  if (query.sort) params.set("sort", query.sort);
  if (query.minPrice !== undefined) params.set("minPrice", String(query.minPrice * 100));
  if (query.maxPrice !== undefined) params.set("maxPrice", String(query.maxPrice * 100));
  params.set("page", String(query.page));
  params.set("size", String(PAGE_SIZE));
  return `/search?${params}`;
}

export async function search(query: StoreQuery): Promise<SearchResult> {
  return (await serviceFetch<SearchResult>("catalog", searchPath(query))).data;
}

export async function product(id: string): Promise<PublicProduct> {
  return (await serviceFetch<PublicProduct>("catalog", `/products/${idSegment(id)}`)).data;
}

export async function categories(): Promise<Category[]> {
  return (await serviceFetch<Category[]>("catalog", "/categories")).data;
}

export async function seller(slug: string): Promise<SellerView> {
  return (await serviceFetch<SellerView>("catalog", `/sellers/${encodeURIComponent(slug)}`)).data;
}
