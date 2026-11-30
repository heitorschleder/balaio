"use client";

import { useSearchParams } from "next/navigation";
import controls from "@/components/controls.module.css";
import styles from "./shop.module.css";

function SearchForm({ q }: { q: string }) {
  return (
    <form action="/" role="search" className={styles.search}>
      <label htmlFor="header-q" className="visually-hidden">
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
        className={`${controls.input} ${styles.searchInput}`}
      />
      <button type="submit" className={`${controls.button} ${controls.primary}`}>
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
