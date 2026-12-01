import { Coffee, CookingPot, Dumbbell, Headphones, NotebookPen, Shirt, Sofa, Tag, Wrench } from "lucide-react";
import { describe, expect, it } from "vitest";
import { categoryIcon } from "./categories";

describe("categoryIcon", () => {
  it("has an icon for every category of the catalog", () => {
    expect(categoryIcon("cafe")).toBe(Coffee);
    expect(categoryIcon("casa")).toBe(Sofa);
    expect(categoryIcon("cozinha")).toBe(CookingPot);
    expect(categoryIcon("eletronicos")).toBe(Headphones);
    expect(categoryIcon("esporte")).toBe(Dumbbell);
    expect(categoryIcon("ferramentas")).toBe(Wrench);
    expect(categoryIcon("moda")).toBe(Shirt);
    expect(categoryIcon("papelaria")).toBe(NotebookPen);
  });

  it("falls back to a tag for a category added later", () => {
    expect(categoryIcon("brinquedos")).toBe(Tag);
    expect(categoryIcon("")).toBe(Tag);
    expect(categoryIcon("constructor")).toBe(Tag);
  });
});
