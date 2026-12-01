import Link from "next/link";
import { buttonClass, EmptyState, Icon, Notice } from "@heitorschleder/trama";
import { ChevronLeft, ChevronRight, LayoutGrid, SearchX, X } from "lucide-react";
import { ProductImage } from "@/components/ProductImage";
import { categories as getCategories, search } from "@/lib/catalog";
import { categoryIcon } from "@/lib/categories";
import { ApiError } from "@/lib/http";
import { isSampleImage } from "@/lib/media";
import { formatMinor } from "@/lib/money";
import { problemMessage } from "@/lib/problems";
import { MAX_PAGE, PAGE_SIZE, type Sort, type StoreQuery, toSearchUrl } from "@/lib/search-params";
import type { Category, FacetValue, SearchResult } from "@/lib/types";
import styles from "./search.module.css";

const SORT_LABELS: Record<Sort, string> = {
  relevance: "Best match",
  price_asc: "Price, low to high",
  price_desc: "Price, high to low",
  newest: "Newest",
};

/**
 * Search results with facets, sort, a price range and pages. `basePath` is where links point;
 * on a seller's page the seller filter is fixed by the path, so it stays out of the URL.
 */
export async function SearchView({
  query,
  basePath = "/",
  fixedSeller,
}: {
  query: StoreQuery;
  basePath?: string;
  fixedSeller?: string;
}) {
  let result: SearchResult;
  let categories: Category[];
  try {
    [result, categories] = await Promise.all([search(fixedSeller ? { ...query, seller: fixedSeller } : query), getCategories()]);
  } catch (error) {
    if (error instanceof ApiError) return <Notice tone="error">{problemMessage(error)}</Notice>;
    throw error;
  }

  // On a seller's page the seller's name is the page's h1.
  const Heading = fixedSeller ? "h2" : "h1";
  const url = (change: Partial<StoreQuery>) => toSearchUrl(query, change, basePath);
  const pages = Math.min(Math.ceil(result.total / PAGE_SIZE), MAX_PAGE);
  const filtered = Boolean(query.category || query.seller || query.minPrice !== undefined || query.maxPrice !== undefined);
  const sorts: Sort[] = query.q ? ["relevance", "price_asc", "price_desc", "newest"] : ["newest", "price_asc", "price_desc"];

  return (
    <>
    <CategoryNav categories={categories.filter((category) => result.facets.categories.some((facet) => facet.slug === category.slug))} active={query.category} url={(slug) => url({ category: slug })} />
    <div className={styles.layout}>
      <aside className={styles.filters} aria-label="Filters">
        <Facet title="Category" values={result.facets.categories} active={query.category} url={(slug) => url({ category: slug })} />
        {!fixedSeller && (
          <Facet title="Seller" values={result.facets.sellers} active={query.seller} url={(slug) => url({ seller: slug })} />
        )}
        <form action={basePath} className={styles.priceForm} aria-labelledby="price-title">
          <h2 id="price-title" className={styles.filterTitle}>
            Price (R$)
          </h2>
          <Hidden query={query} omit={["minPrice", "maxPrice"]} />
          <div className={styles.priceRow}>
            <label className="tr-visually-hidden" htmlFor="minPrice">
              Minimum price in reais
            </label>
            <input id="minPrice" name="minPrice" inputMode="numeric" pattern="[0-9]*" placeholder="Min" defaultValue={query.minPrice} className="tr-input" />
            <span aria-hidden="true">–</span>
            <label className="tr-visually-hidden" htmlFor="maxPrice">
              Maximum price in reais
            </label>
            <input id="maxPrice" name="maxPrice" inputMode="numeric" pattern="[0-9]*" placeholder="Max" defaultValue={query.maxPrice} className="tr-input" />
            <button type="submit" className={buttonClass("secondary")}>
              Apply
            </button>
          </div>
        </form>
      </aside>

      <section className={styles.results} aria-labelledby="results-title">
        <div className={styles.resultsHead}>
          <Heading id="results-title" className={styles.resultsTitle}>
            {result.total === 1 ? "1 product" : `${result.total} products`}
            {query.q && <span className="tr-muted"> for “{query.q}”</span>}
          </Heading>
          <form action={basePath} className={styles.sortForm}>
            <Hidden query={query} omit={["sort"]} />
            <label htmlFor="sort" className="tr-field__label">
              Sort
            </label>
            <select id="sort" name="sort" defaultValue={query.sort ?? sorts[0]} className="tr-input">
              {sorts.map((sort) => (
                <option key={sort} value={sort}>
                  {SORT_LABELS[sort]}
                </option>
              ))}
            </select>
            <button type="submit" className={buttonClass("secondary")}>
              Apply
            </button>
          </form>
        </div>

        {result.items.length === 0 ? (
          <EmptyState icon={SearchX} title={query.q ? `No products match “${query.q}”` : "No products here yet"}>
            {filtered ? (
              <>
                Some filters are on. <Link href={toSearchUrl({ q: query.q, page: 1 }, {}, basePath)}>Clear the filters</Link> to
                search everything{fixedSeller ? " this seller sells" : ""}.
              </>
            ) : query.q ? (
              "Check the spelling or try a more general word."
            ) : (
              "Sellers have not published any products yet."
            )}
          </EmptyState>
        ) : (
          <ol className={styles.grid}>
            {result.items.map((item) => (
              <li key={item.id} className={styles.card}>
                <ProductImage image={item.image} category={item.category} size="card" />
                <div className={styles.cardBody}>
                  <Link href={`/products/${item.id}`} className={styles.cardTitle}>
                    {item.title}
                  </Link>
                  <p className={styles.cardMeta}>
                    <Link href={url({ category: item.category.slug })} className={styles.cardCategory}>
                      <Icon icon={categoryIcon(item.category.slug)} size="sm" />
                      {item.category.name}
                    </Link>
                    {!fixedSeller && <Link href={`/sellers/${item.seller.slug}`}>{item.seller.name}</Link>}
                  </p>
                  <p className={`tr-num ${styles.price}`}>{formatMinor(item.priceMinor, item.currency)}</p>
                </div>
                {item.image && isSampleImage(item.image.url) && (
                  <span className={styles.sampleTag} aria-hidden="true">
                    Sample image
                  </span>
                )}
              </li>
            ))}
          </ol>
        )}

        {pages > 1 && (
          <nav className="tr-pager" aria-label="Pages">
            {query.page > 1 ? (
              <Link href={url({ page: query.page - 1 })} className={styles.pageLink}>
                <Icon icon={ChevronLeft} size="sm" />
                Previous
              </Link>
            ) : (
              <span />
            )}
            <span className="tr-muted">
              Page {query.page} of {pages}
            </span>
            {query.page < pages ? (
              <Link href={url({ page: query.page + 1 })} className={styles.pageLink}>
                Next
                <Icon icon={ChevronRight} size="sm" />
              </Link>
            ) : (
              <span />
            )}
          </nav>
        )}
      </section>
    </div>
    </>
  );
}

/**
 * The categories that have products for the rest of the query (a seller's page lists only what that
 * seller sells), in catalog order, with their icons; "All" clears the filter.
 */
function CategoryNav({ categories, active, url }: { categories: Category[]; active?: string; url: (slug: string | undefined) => string }) {
  return (
    <nav aria-label="Categories" className={styles.categories}>
      <ul className={styles.categoryList}>
        <li>
          <Link href={url(undefined)} className={styles.category} aria-current={active ? undefined : "page"}>
            <Icon icon={LayoutGrid} size="lg" />
            All
          </Link>
        </li>
        {categories.map((category) => (
          <li key={category.slug}>
            <Link href={url(category.slug)} className={styles.category} aria-current={category.slug === active ? "page" : undefined}>
              <Icon icon={categoryIcon(category.slug)} size="lg" />
              {category.name}
            </Link>
          </li>
        ))}
      </ul>
    </nav>
  );
}

function Facet({
  title,
  values,
  active,
  url,
}: {
  title: string;
  values: FacetValue[];
  active?: string;
  url: (slug: string | undefined) => string;
}) {
  if (values.length === 0) return null;
  return (
    <div className={styles.facet}>
      <h2 className={styles.filterTitle}>{title}</h2>
      <ul className={styles.facetList}>
        {values.map((value) => {
          const selected = value.slug === active;
          return (
            <li key={value.slug}>
              <Link
                href={url(selected ? undefined : value.slug)}
                className={styles.facetLink}
                aria-current={selected ? "true" : undefined}
                aria-label={selected ? `Remove the ${value.name} filter` : undefined}
                title={selected ? `Remove the ${value.name} filter` : undefined}
              >
                <span>{value.name}</span>
                <span className={styles.facetCount}>{selected ? <Icon icon={X} size="sm" /> : value.count}</span>
              </Link>
            </li>
          );
        })}
      </ul>
    </div>
  );
}

/** Keeps the rest of the query when one form changes part of it. */
function Hidden({ query, omit }: { query: StoreQuery; omit: (keyof StoreQuery)[] }) {
  const names = (["q", "category", "seller", "sort", "minPrice", "maxPrice"] as const).filter((name) => !omit.includes(name));
  return names.map((name) =>
    query[name] === undefined ? null : <input key={name} type="hidden" name={name} value={String(query[name])} />,
  );
}
