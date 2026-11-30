import { parseSearchParams } from "@/lib/search-params";
import { SearchView } from "./SearchView";

type Props = { searchParams: Promise<Record<string, string | string[] | undefined>> };

export async function generateMetadata({ searchParams }: Props) {
  const { q } = parseSearchParams(await searchParams);
  return { title: q ? `“${q}”` : "Products" };
}

export default async function SearchPage({ searchParams }: Props) {
  return <SearchView query={parseSearchParams(await searchParams)} />;
}
