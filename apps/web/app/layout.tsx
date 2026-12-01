import type { Metadata } from "next";
import type { ReactNode } from "react";
import "@heitorschleder/trama/styles.css";
import "@heitorschleder/trama/themes/balaio.css";
import "./globals.css";

export const metadata: Metadata = {
  title: { default: "Balaio", template: "%s · Balaio" },
  description: "Balaio marketplace sandbox: storefront and seller dashboard.",
};

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang="en">
      <body>{children}</body>
    </html>
  );
}
