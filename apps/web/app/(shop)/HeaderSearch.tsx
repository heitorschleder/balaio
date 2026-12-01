"use client";

import { useSearchParams } from "next/navigation";
import { buttonClass } from "@heitorschleder/trama";
import styles from "./shop.module.css";

function SearchForm({ q }: { q: string }) {
  return (
    <form action="/" role="search" className={styles.search}>
      <label htmlFor="header-q" className="tr-visually-hidden">
        Search products
      </label>
      <input
        key={q}
        id="header-q"
        name="q"
        type="search"
        defaultValue={q}
        placeholder="Search products"
        maxLength={200}
        className={`tr-input ${styles.searchInput}`}
      />
      <button type="submit" className={buttonClass("primary")}>
        Search
      </button>
    </form>
  );
}

/** The header search box, filled with the current query on the results page. */
export function HeaderSearch() {
  return <SearchForm q={useSearchParams().get("q") ?? ""} />;
}

HeaderSearch.Fallback = function HeaderSearchFallback() {
  return <SearchForm q="" />;
};
