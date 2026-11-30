import { notFound } from "next/navigation";
import { PageHeader } from "@/components/PageHeader";
import { seller as getSeller } from "@/lib/catalog";
import { isNotFound } from "@/lib/http";
import { parseSearchParams } from "@/lib/search-params";
import { SearchView } from "../../SearchView";

type Props = {
  params: Promise<{ slug: string }>;
  searchParams: Promise<Record<string, string | string[] | undefined>>;
};

async function load(slug: string) {
  try {
    return await getSeller(slug);
  } catch (error) {
    if (isNotFound(error)) notFound();
    throw error;
  }
}

export async function generateMetadata({ params }: Props) {
  return { title: (await load((await params).slug)).name };
}

export default async function SellerPage({ params, searchParams }: Props) {
  const { slug } = await params;
  const seller = await load(slug);
  // The path fixes the seller; a ?seller= in the URL is ignored.
  const query = { ...parseSearchParams(await searchParams), seller: undefined };
  return (
    <>
      <PageHeader
        title={seller.name}
        description={seller.activeProducts === 1 ? "1 product for sale" : `${seller.activeProducts} products for sale`}
      />
      <SearchView query={query} basePath={`/sellers/${seller.slug}`} fixedSeller={seller.slug} />
    </>
  );
}
