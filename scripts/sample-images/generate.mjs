#!/usr/bin/env node
// Draws the sample catalog's product images and the seed migration that links them (ADR 0013).
// Every image is a flat drawing marked "Sample image"; none is a photo of a real product.
//   node scripts/sample-images/generate.mjs
// Reads services/catalog/src/main/resources/db/seed/R__sample_catalog.sql (ids, SKUs, titles) and writes
//   services/catalog/src/main/resources/static/media/sample/<sku>-{1,2}.svg
//   services/catalog/src/main/resources/db/seed/R__sample_product_images.sql
import { mkdirSync, readdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "../..");
const resources = join(root, "services/catalog/src/main/resources");
const seedSql = readFileSync(join(resources, "db/seed/R__sample_catalog.sql"), "utf8");
const outDir = join(resources, "static/media/sample");

const INK = "#3b332a";

// Background per category: muted, warm, one family (the Balaio theme's neutrals with a hint of hue).
const BACKGROUNDS = {
  cafe: "#efe4d6",
  casa: "#e9e6df",
  cozinha: "#e4e8e3",
  eletronicos: "#e2e6ea",
  esporte: "#e6eadf",
  ferramentas: "#ece5da",
  moda: "#ece3e1",
  papelaria: "#e8e4ea",
};

// Kind of drawing and main colour for each sample SKU.
const PRODUCTS = {
  "CA-CAF-001": ["bag", "#7a4a2a"],
  "CA-CAF-002": ["bag", "#a0522d"],
  "CA-CAF-003": ["bag", "#5f6b4e"],
  "CA-CHA-001": ["tin", "#6f8f5a"],
  "CA-CHA-002": ["box", "#d9b44a"],
  "CA-COZ-001": ["moka", "#9aa1a6"],
  "CA-COZ-002": ["press", "#c8d3d6"],
  "CA-COZ-003": ["grinder", "#8a5a3c"],
  "CA-COZ-004": ["kettle", "#d9d4cc"],
  "CA-COZ-005": ["filter", "#b88a5a"],
  "CA-COZ-006": ["cups", "#f4f1ea"],
  "CA-COZ-007": ["flask", "#2f5d62"],
  "CA-COZ-008": ["scale", "#2b2b2b"],
  "CA-COZ-009": ["kettle", "#3e6a8a"],
  "ON-FER-001": ["drill", "#c2572b"],
  "ON-FER-002": ["drill", "#2f6e8f"],
  "ON-FER-003": ["screwdrivers", "#c2572b"],
  "ON-FER-004": ["tape", "#e0b630"],
  "ON-FER-005": ["level", "#e0b630"],
  "ON-FER-006": ["pliers", "#b03a2e"],
  "ON-FER-007": ["jigsaw", "#2f6e8f"],
  "ON-FER-008": ["toolbox", "#c2572b"],
  "ON-ELE-001": ["flashlight", "#3a3a3a"],
  "ON-ELE-002": ["multimeter", "#e0b630"],
  "ON-ELE-003": ["powerstrip", "#f4f1ea"],
  "ON-ELE-004": ["headphones", "#3a3a3a"],
  "ON-ELE-005": ["powerbank", "#5a6470"],
  "FT-CAS-001": ["blanket", "#b5654a"],
  "FT-CAS-002": ["cushion", "#c9b79c"],
  "FT-CAS-003": ["sheets", "#dfe6ec"],
  "FT-CAS-004": ["towel", "#6f97a8"],
  "FT-CAS-005": ["curtain", "#d8cdb8"],
  "FT-CAS-006": ["basket", "#c9a25e"],
  "FT-MOD-001": ["shirt", "#f4f1ea"],
  "FT-MOD-002": ["scarf", "#8c3b3b"],
  "FT-MOD-003": ["tote", "#c9b79c"],
  "FT-MOD-004": ["socks", "#6f8f5a"],
  "FT-ESP-001": ["mat", "#5f8f8a"],
  "FT-ESP-002": ["bottle", "#9aa1a6"],
  "FT-PAP-001": ["notebook", "#4f6d8a"],
  "FT-PAP-002": ["pouch", "#c9b79c"],
};

const s = (attrs) =>
  Object.entries(attrs)
    .map(([k, v]) => `${k}="${v}"`)
    .join(" ");
const line = { stroke: INK, "stroke-width": 6, "stroke-linejoin": "round", "stroke-linecap": "round" };
const shape = (tag, attrs, fill = "none") => `<${tag} ${s({ ...line, fill, ...attrs })}/>`;
const rect = (x, y, w, h, fill, rx = 8) => shape("rect", { x, y, width: w, height: h, rx }, fill);
const circle = (cx, cy, r, fill) => shape("circle", { cx, cy, r }, fill);
const ellipse = (cx, cy, rx, ry, fill) => shape("ellipse", { cx, cy, rx, ry }, fill);
const path = (d, fill = "none") => shape("path", { d }, fill);
const lighter = "#ffffff99";

// Each drawing fits roughly in x 110–370, y 110–380 of a 480 × 480 canvas.
const DRAW = {
  bag: (c) =>
    path("M150 150 L330 150 L350 380 L130 380 Z", c) +
    path("M150 150 L170 120 L310 120 L330 150") +
    rect(185, 220, 110, 90, "#f4f1ea", 6) +
    ellipse(225, 262, 14, 20, c) +
    ellipse(255, 262, 14, 20, c),
  tin: (c) => rect(160, 150, 160, 230, c, 12) + rect(150, 130, 180, 36, c, 8) + rect(185, 220, 110, 80, "#f4f1ea", 6) + path("M240 235 C215 255 220 280 240 285 C260 280 265 255 240 235 Z", c),
  box: (c) => path("M130 190 L240 150 L350 190 L350 360 L240 400 L130 360 Z", c) + path("M130 190 L240 230 L350 190 M240 230 L240 400") + rect(160, 260, 50, 40, "#f4f1ea", 4),
  moka: (c) =>
    path("M180 380 L300 380 L285 270 L195 270 Z", c) +
    path("M200 270 L190 200 L290 200 L280 270") +
    path("M195 200 L210 140 L270 140 L285 200 Z", c) +
    path("M285 160 C330 170 330 240 290 250") +
    path("M210 140 L240 120 L270 140"),
  press: (c) => rect(175, 160, 130, 220, c, 10) + rect(170, 140, 140, 24, INK, 6) + path("M240 140 L240 100 M220 100 L260 100") + path("M305 200 C350 200 350 320 305 320") + path("M175 300 L305 300", "none"),
  grinder: (c) => rect(175, 250, 130, 130, c, 8) + path("M180 250 L200 170 L280 170 L300 250 Z", "#c9b79c") + path("M240 170 L240 130 L320 120") + circle(325, 118, 12, INK) + rect(215, 300, 50, 40, "#f4f1ea", 4),
  kettle: (c) => path("M150 380 C140 290 170 210 240 210 C310 210 340 290 330 380 Z", c) + path("M190 215 C190 150 290 150 290 215") + path("M150 300 L105 250") + rect(220, 190, 40, 20, INK, 6),
  filter: (c) => path("M150 140 L330 140 L270 290 L210 290 Z", "#f4f1ea") + path("M150 140 L130 380 M330 140 L350 380 M120 380 L360 380", "none") + rect(205, 300, 70, 70, c, 6),
  cups: (c) => [150, 250].map((x, i) => path(`M${x} ${220 + i * 40} L${x + 80} ${220 + i * 40} L${x + 70} ${320 + i * 40} L${x + 10} ${320 + i * 40} Z`, c) + path(`M${x + 78} ${240 + i * 40} C${x + 110} ${240 + i * 40} ${x + 110} ${290 + i * 40} ${x + 74} ${295 + i * 40}`)).join("") + ellipse(190, 325, 60, 10, "none") + ellipse(290, 365, 60, 10, "none"),
  flask: (c) => rect(185, 150, 110, 230, c, 26) + rect(200, 115, 80, 40, INK, 10) + rect(185, 230, 110, 60, lighter, 0),
  scale: (c) => rect(120, 260, 240, 90, c, 14) + rect(140, 240, 200, 24, "#9aa1a6", 6) + rect(160, 290, 90, 36, "#cfe3c8", 4) + circle(300, 308, 14, "#9aa1a6"),
  drill: (c) => path("M130 180 L300 180 L300 250 L130 250 Z", c) + path("M300 200 L360 200 L360 230 L300 230") + path("M360 215 L400 215") + path("M190 250 L170 360 L240 360 L250 250 Z", c) + rect(160, 360, 100, 30, INK, 6),
  screwdrivers: (c) => [0, 1, 2].map((i) => rect(150 + i * 70, 140, 40, 110, c, 14) + path(`M${170 + i * 70} 250 L${170 + i * 70} 370`)).join("") + rect(130, 370, 220, 16, INK, 4),
  tape: (c) => rect(150, 170, 180, 180, c, 30) + circle(240, 260, 40, "#f4f1ea") + path("M330 320 L390 320 L390 340 L330 340", "#f4f1ea"),
  level: (c) => rect(90, 220, 300, 70, c, 8) + rect(205, 235, 70, 40, "#cfe3c8", 18) + circle(240, 255, 8, "#ffffff") + path("M140 240 L140 270 M340 240 L340 270"),
  pliers: (c) => path("M240 260 L170 380 M240 260 L310 380", "none") + path("M170 380 L150 375 L215 260", c) + path("M310 380 L330 375 L265 260", c) + path("M220 260 L230 140 L240 135 L250 140 L260 260 Z", "#9aa1a6") + circle(240, 255, 12, INK),
  jigsaw: (c) => path("M130 170 L330 170 C350 170 360 190 360 210 L360 280 L130 280 Z", c) + path("M180 170 C180 130 290 130 290 170", "none") + path("M300 280 L300 360") + rect(130, 280, 230, 20, "#9aa1a6", 4),
  toolbox: (c) => rect(120, 220, 240, 150, c, 10) + path("M190 220 L190 180 L290 180 L290 220") + path("M120 270 L360 270") + rect(220, 260, 40, 24, "#e0b630", 4),
  flashlight: (c) => path("M140 220 L260 220 L320 190 L320 300 L260 270 L140 270 Z", c) + ellipse(320, 245, 14, 55, "#f6e7a6") + rect(180, 232, 40, 26, "#e0b630", 6),
  multimeter: (c) => rect(170, 120, 140, 260, c, 18) + rect(190, 145, 100, 60, "#cfe3c8", 6) + circle(240, 270, 36, "#3a3a3a") + path("M240 270 L260 250", "none") + circle(205, 345, 10, "#b03a2e") + circle(275, 345, 10, INK),
  powerstrip: (c) => rect(110, 230, 260, 80, c, 16) + [0, 1, 2].map((i) => circle(160 + i * 70, 270, 20, "#e9e6df")).join("") + path("M110 270 C60 270 70 360 120 360 L170 380"),
  headphones: (c) => path("M150 300 C140 160 340 160 330 300", "none") + rect(125, 270, 50, 100, c, 20) + rect(305, 270, 50, 100, c, 20),
  powerbank: (c) => rect(170, 140, 140, 240, c, 20) + [0, 1, 2, 3].map((i) => circle(215 + i * 17, 330, 5, "#cfe3c8")).join("") + rect(220, 130, 40, 14, INK, 4),
  blanket: (c) => path("M120 200 L360 200 L360 360 L120 360 Z", c) + path("M120 250 L360 250 M120 300 L360 300") + path("M130 360 L130 385 M160 360 L160 385 M190 360 L190 385 M290 360 L290 385 M320 360 L320 385 M350 360 L350 385"),
  cushion: (c) => path("M130 170 Q240 200 350 170 Q320 270 350 370 Q240 340 130 370 Q160 270 130 170 Z", c) + circle(240, 270, 10, INK),
  sheets: (c) => rect(110, 290, 260, 70, c, 10) + rect(130, 240, 220, 60, c, 10) + rect(150, 190, 180, 60, c, 10) + path("M150 220 L330 220", "none"),
  towel: (c) => rect(150, 140, 180, 240, c, 10) + path("M150 330 L330 330 M150 345 L330 345"),
  curtain: (c) => path("M120 130 L360 130") + path("M140 130 C150 220 120 300 150 380 L230 380 C215 300 235 220 230 130 Z", c) + path("M250 130 C255 220 240 300 250 380 L330 380 C350 300 330 220 340 130 Z", c),
  basket: (c) => path("M130 230 L350 230 L320 380 L160 380 Z", c) + path("M140 270 L340 270 M150 310 L330 310 M155 345 L325 345") + path("M175 230 C175 160 305 160 305 230"),
  shirt: (c) => path("M190 130 L150 150 L100 210 L140 250 L170 220 L170 380 L310 380 L310 220 L340 250 L380 210 L330 150 L290 130 C280 160 200 160 190 130 Z", c),
  scarf: (c) => path("M170 130 L310 130 L310 200 L270 230 L270 390 L210 390 L210 230 L170 200 Z", c) + path("M220 390 L220 410 M240 390 L240 410 M260 390 L260 410") + path("M170 165 L310 165"),
  tote: (c) => path("M140 210 L340 210 L320 390 L160 390 Z", c) + path("M190 210 C190 120 290 120 290 210") + rect(205, 290, 70, 50, lighter, 4),
  socks: (c) => [150, 250].map((x) => path(`M${x} 140 L${x + 60} 140 L${x + 60} 300 C${x + 60} 330 ${x + 90} 340 ${x + 90} 365 C${x + 90} 390 ${x + 20} 390 ${x} 360 Z`, c) + path(`M${x} 170 L${x + 60} 170`)).join(""),
  mat: (c) => rect(120, 240, 200, 120, c, 8) + ellipse(330, 300, 40, 60, c) + ellipse(330, 300, 18, 30, "none"),
  bottle: (c) => rect(190, 160, 100, 220, c, 24) + rect(210, 115, 60, 50, INK, 10) + path("M270 125 C310 125 310 160 280 160"),
  notebook: (c) => rect(150, 130, 180, 250, c, 8) + path("M175 130 L175 380") + rect(205, 180, 100, 40, "#f4f1ea", 4) + path("M330 160 L345 160 L345 350 L330 350"),
  pouch: (c) => rect(110, 220, 260, 120, c, 30) + path("M130 240 L350 240") + rect(330, 232, 26, 18, INK, 4),
};

function esc(text) {
  return text.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
}

const FONT = `font-family="ui-sans-serif, system-ui, -apple-system, 'Segoe UI', Roboto, Arial, sans-serif"`;

function sampleMark() {
  return (
    `<rect x="16" y="16" width="132" height="30" rx="15" fill="#ffffffcc"/>` +
    `<text x="82" y="36" ${FONT} font-size="15" font-weight="600" fill="${INK}" text-anchor="middle">Sample image</text>`
  );
}

function svg(body, background, title) {
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 480 480" width="480" height="480" role="img" aria-label="${esc(title)}">
<title>${esc(title)}</title>
<rect width="480" height="480" fill="${background}"/>
${body}
${sampleMark()}
</svg>
`;
}

/** Wraps a title into lines of at most `max` characters. */
function wrap(text, max) {
  const lines = [];
  let current = "";
  for (const word of text.split(" ")) {
    if (current && (current + " " + word).length > max) {
      lines.push(current);
      current = word;
    } else {
      current = current ? `${current} ${word}` : word;
    }
  }
  if (current) lines.push(current);
  return lines;
}

function fullView(kind, colour, background, title) {
  const drawing = DRAW[kind](colour);
  return svg(`<ellipse cx="240" cy="400" rx="150" ry="18" fill="#00000014"/>\n<g>${drawing}</g>`, background, `Sample image: ${title}`);
}

function closeUp(kind, colour, background, title, sku) {
  const drawing = DRAW[kind](colour);
  const lines = wrap(title, 34).slice(0, 2);
  const cardTop = 480 - 40 - lines.length * 26 - 34;
  const text = lines
    .map((l, i) => `<text x="40" y="${cardTop + 34 + i * 26}" ${FONT} font-size="21" font-weight="600" fill="${INK}">${esc(l)}</text>`)
    .join("");
  return svg(
    `<g transform="translate(-130 -120) scale(1.5)">${drawing}</g>\n` +
      `<rect x="24" y="${cardTop}" width="432" height="${480 - 24 - cardTop}" rx="10" fill="#ffffffe6"/>` +
      text +
      `<text x="40" y="${480 - 44}" ${FONT} font-size="15" fill="#5e5850">SKU ${esc(sku)}</text>`,
    background,
    `Sample image: ${title}, close-up`,
  );
}

const rows = [...seedSql.matchAll(/\('([0-9a-f-]{36})', '[0-9a-f-]{36}', '([A-Z0-9-]+)', '([^']+)',\s*'(?:[^']|'')*', '([a-z]+)'/g)];
if (rows.length === 0) throw new Error("no products found in the seed");

rmSync(outDir, { recursive: true, force: true });
mkdirSync(outDir, { recursive: true });
const values = [];
for (const [, id, sku, title, category] of rows) {
  const spec = PRODUCTS[sku];
  if (!spec) throw new Error(`no drawing for ${sku}; add it to PRODUCTS`);
  const [kind, colour] = spec;
  const background = BACKGROUNDS[category];
  if (!background) throw new Error(`no background for category ${category}`);
  const base = sku.toLowerCase();
  writeFileSync(join(outDir, `${base}-1.svg`), fullView(kind, colour, background, title));
  writeFileSync(join(outDir, `${base}-2.svg`), closeUp(kind, colour, background, title, sku));
  const sqlTitle = title.replace(/'/g, "''");
  values.push(`    ('${id}', 0, '/media/sample/${base}-1.svg', 'Sample image: ${sqlTitle}')`);
  values.push(`    ('${id}', 1, '/media/sample/${base}-2.svg', 'Sample image: ${sqlTitle}, close-up')`);
}

writeFileSync(
  join(resources, "db/seed/R__sample_product_images.sql"),
  `-- Generated by scripts/sample-images/generate.mjs; do not edit by hand. Safe to re-run.
-- Links the sample catalog's products to their drawn sample images (static/media/sample/).
INSERT INTO product_image (product_id, position, url, alt) VALUES
${values.join(",\n")}
ON CONFLICT (product_id, position) DO NOTHING;
`,
);
console.log(`${rows.length} products, ${readdirSync(outDir).length} images written to ${outDir}`);
