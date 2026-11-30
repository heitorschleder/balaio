import type { Tone } from "@/components/StatusBadge";
import type { ProductStatus } from "@/lib/types";

export const STATUS_LABELS: Record<ProductStatus, { label: string; tone: Tone; help: string }> = {
  DRAFT: { label: "Draft", tone: "info", help: "Only you can see it." },
  ACTIVE: { label: "Active", tone: "success", help: "For sale: shoppers can find and buy it." },
  ARCHIVED: { label: "Archived", tone: "neutral", help: "Off sale and out of search; carts holding it cannot check out." },
};
