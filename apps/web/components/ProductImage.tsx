import { Icon } from "@heitorschleder/trama";
import Image from "next/image";
import { categoryIcon } from "@/lib/categories";
import type { Category, ProductImage as Img } from "@/lib/types";
import styles from "./ProductImage.module.css";

const PIXELS = { thumb: 56, card: 320, gallery: 560 } as const;

/**
 * A product's photo, square, or the category's icon with "No photo" when the seller has none
 * (there is no upload yet). Images come through this app's /media proxy.
 */
export function ProductImage({ image, category, size }: { image: Img | null | undefined; category: Category; size: keyof typeof PIXELS }) {
  const className = `${styles.frame} ${styles[size]}`;
  if (!image) {
    return (
      <div className={`${className} ${styles.placeholder}`}>
        <Icon icon={categoryIcon(category.slug)} size={size === "thumb" ? "md" : "xl"} />
        {size !== "thumb" && <span>No photo</span>}
        {size === "thumb" && <span className="tr-visually-hidden">No photo</span>}
      </div>
    );
  }
  return (
    <div className={className}>
      {/* The catalog serves sized SVGs; Next's optimiser would only re-encode them. */}
      <Image src={image.url} alt={image.alt} width={PIXELS[size]} height={PIXELS[size]} unoptimized className={styles.image} />
    </div>
  );
}
