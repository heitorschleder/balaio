"use client";

import controls from "./controls.module.css";

/** Shown when a page cannot load, typically because the catalog or orders service is down. */
export function LoadError({ retry }: { retry: () => void }) {
  return (
    <section className="stack" aria-labelledby="error-title">
      <h1 id="error-title">This page could not load</h1>
      <p className="muted">
        Balaio could not get data from the catalog or orders service. If you run it with Docker Compose, check that the{" "}
        <code>catalog</code> and <code>orders</code> containers are up, then try again.
      </p>
      <div>
        <button type="button" onClick={retry} className={`${controls.button} ${controls.secondary}`}>
          Try again
        </button>
      </div>
    </section>
  );
}
