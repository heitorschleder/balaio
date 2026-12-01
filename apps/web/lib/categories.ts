import type { IconComponent } from "@heitorschleder/trama";
import { Coffee, CookingPot, Dumbbell, Headphones, NotebookPen, Shirt, Sofa, Tag, Wrench } from "lucide-react";

/** The catalog's categories (V1 migration) and the icon each one shows next to its name. */
const ICONS: Record<string, IconComponent> = {
  cafe: Coffee,
  casa: Sofa,
  cozinha: CookingPot,
  eletronicos: Headphones,
  esporte: Dumbbell,
  ferramentas: Wrench,
  moda: Shirt,
  papelaria: NotebookPen,
};

/** A category's icon; a category added to the catalog later gets a plain tag until it has one. */
export function categoryIcon(slug: string): IconComponent {
  return Object.hasOwn(ICONS, slug) ? ICONS[slug]! : Tag;
}
