/**
 * Product images live in the catalog under /media/ (ADR 0012). The browser asks this app, which
 * forwards only paths that are plainly image files: lower-case names, no dots except the extension.
 */
const SEGMENT = /^[a-z0-9][a-z0-9-]*$/;
const FILE = /^[a-z0-9][a-z0-9-]*\.(svg|png|jpg|webp)$/;

/** The catalog path for the segments after /media/, or null when they do not name an image file. */
export function mediaPath(segments: string[]): string | null {
  if (segments.length === 0) return null;
  const folders = segments.slice(0, -1);
  const file = segments[segments.length - 1]!;
  if (!FILE.test(file) || !folders.every((folder) => SEGMENT.test(folder))) return null;
  return `/media/${segments.join("/")}`;
}

/** The generated drawings of the sample catalog, which the UI labels as sample images. */
export function isSampleImage(url: string): boolean {
  return url.startsWith("/media/sample/");
}
