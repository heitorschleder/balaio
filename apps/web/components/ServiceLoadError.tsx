"use client";

import { LoadError } from "@heitorschleder/trama";

/** Shown when a page cannot load, typically because the catalog or orders service is down. */
export function ServiceLoadError({ retry }: { retry: () => void }) {
  return (
    <LoadError retry={retry}>
      Balaio could not get data from the catalog or orders service. If you run it with Docker Compose, check that the{" "}
      <code>catalog</code> and <code>orders</code> containers are up, then try again.
    </LoadError>
  );
}
