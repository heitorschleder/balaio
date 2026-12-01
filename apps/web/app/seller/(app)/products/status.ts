import type { IconComponent, Tone } from "@heitorschleder/trama";
import { Archive, CircleCheck, FilePen } from "lucide-react";
import type { ProductStatus } from "@/lib/types";

export const STATUS_LABELS: Record<ProductStatus, { label: string; tone: Tone; icon: IconComponent; help: string }> = {
  DRAFT: { label: "Draft", tone: "info", icon: FilePen, help: "Only you can see it." },
  ACTIVE: { label: "Active", tone: "success", icon: CircleCheck, help: "For sale: shoppers can find and buy it." },
  ARCHIVED: { label: "Archived", tone: "neutral", icon: Archive, help: "Off sale and out of search; carts holding it cannot check out." },
};
