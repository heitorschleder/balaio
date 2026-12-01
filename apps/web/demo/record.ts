import type { Page } from "@playwright/test";
import { execFileSync } from "node:child_process";
import { mkdtempSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

const repoRoot = fileURLToPath(new URL("../../..", import.meta.url));

/**
 * Closes the page, then turns its recorded video into docs/images/<name>.gif. Lower `fps` for long
 * recordings with product photos, which compress worse, to stay under the README size budget.
 */
export async function saveGif(page: Page, name: string, width: number, fps = 10): Promise<string> {
  const video = page.video();
  if (!video) throw new Error("No video for this page: run with playwright.demo.config.ts");
  await page.close();
  const webm = join(mkdtempSync(join(tmpdir(), "balaio-demo-")), `${name}.webm`);
  await video.saveAs(webm);
  const gif = join(repoRoot, "docs", "images", `${name}.gif`);
  execFileSync("bash", [join(repoRoot, "scripts", "demo-gif.sh"), webm, gif, String(width), String(fps)], { stdio: "inherit" });
  return gif;
}

/** Holds the current screen long enough for a viewer to read it. */
export const hold = (page: Page, ms = 1500) => page.waitForTimeout(ms);
