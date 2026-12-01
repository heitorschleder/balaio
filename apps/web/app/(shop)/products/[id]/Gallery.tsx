"use client";

import Image from "next/image";
import { useState } from "react";
import { ProductImage } from "@/components/ProductImage";
import { isSampleImage } from "@/lib/media";
import type { Category, ProductImage as Img } from "@/lib/types";
import styles from "./product.module.css";

/** The product's photos: a large one and, when there are several, thumbnails that switch it. */
export function Gallery({ images, category }: { images: Img[]; category: Category }) {
  const [shown, setShown] = useState(0);
  const main = images[shown] ?? null;
  return (
    <div className={styles.gallery}>
      <ProductImage image={main} category={category} size="gallery" />
      {main && isSampleImage(main.url) && <p className={styles.sampleNote}>Sample image, drawn for the sandbox catalog.</p>}
      {images.length > 1 && (
        <ul className={styles.thumbs} aria-label="Photos">
          {images.map((image, index) => (
            <li key={image.url}>
              <button
                type="button"
                className={styles.thumb}
                aria-pressed={index === shown}
                aria-label={`Show photo ${index + 1} of ${images.length}`}
                onClick={() => setShown(index)}
              >
                <Image src={image.url} alt="" width={64} height={64} unoptimized />
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
