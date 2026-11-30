/** The storefront's search state, as it lives in the URL. Prices are whole reais. */

export const SORTS = ["relevance", "price_asc", "price_desc", "newest"] as const;
export type Sort = (typeof SORTS)[number];

export const PAGE_SIZE = 20;
/** The catalog refuses page × size above 1000 (SearchQuery.MAX_WINDOW). */
export const MAX_PAGE = 1000 / PAGE_SIZE;
/** The catalog caps product prices at R$ 10.000.000,00. */
const MAX_PRICE_REAIS = 10_000_000;

export interface StoreQuery {
  q?: string;
  category?: string;
  seller?: string;
  sort?: Sort;
  minPrice?: number;
  maxPrice?: number;
  page: number;
}

type RawParams = Record<string, string | string[] | undefined>;

function first(raw: RawParams, name: string): string | undefined {
  const value = raw[name];
  const text = (Array.isArray(value) ? value[0] : value)?.trim();
  return text ? text : undefined;
}

function reais(text: string | undefined): number | undefined {
  if (!text || !/^\d{1,9}$/.test(text)) return undefined;
  const value = Number(text);
  return value <= MAX_PRICE_REAIS ? value : undefined;
}

export function parseSearchParams(raw: RawParams): StoreQuery {
  const query: StoreQuery = { page: 1 };
  const q = first(raw, "q");
  if (q) query.q = q.slice(0, 200);
  const category = first(raw, "category");
  if (category) query.category = category;
  const seller = first(raw, "seller");
  if (seller) query.seller = seller;
  const sort = first(raw, "sort");
  if (sort && (SORTS as readonly string[]).includes(sort)) query.sort = sort as Sort;
  const min = reais(first(raw, "minPrice"));
  const max = reais(first(raw, "maxPrice"));
  if (max !== undefined) query.maxPrice = max;
  if (min !== undefined && (max === undefined || min <= max)) query.minPrice = min;
  const page = Number(first(raw, "page"));
  if (Number.isInteger(page)) query.page = Math.min(Math.max(page, 1), MAX_PAGE);
  return query;
}

const ORDER: (keyof StoreQuery)[] = ["q", "category", "seller", "sort", "minPrice", "maxPrice", "page"];

/** A storefront URL for `query` with `change` applied. Changing anything but the page goes back to page 1. */
export function toSearchUrl(query: StoreQuery, change: Partial<StoreQuery>, basePath = "/"): string {
  const next: StoreQuery = { ...query, ...change };
  if (!("page" in change)) next.page = 1;
  const params = new URLSearchParams();
  for (const name of ORDER) {
    const value = next[name];
    if (value === undefined || (name === "page" && value === 1)) continue;
    params.set(name, String(value));
  }
  const search = params.toString();
  return search ? `${basePath}?${search}` : basePath;
}
