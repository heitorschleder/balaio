import { describe, expect, it } from "vitest";
import { normalizeCpf } from "./cpf";

describe("normalizeCpf", () => {
  it("accepts a CPF formatted or not, and gives its 11 digits", () => {
    expect(normalizeCpf("529.982.247-25")).toBe("52998224725");
    expect(normalizeCpf("52998224725")).toBe("52998224725");
    expect(normalizeCpf("  529.982.247-25 ")).toBe("52998224725");
    expect(normalizeCpf("529982247-25")).toBe("52998224725");
  });

  it("refuses wrong check digits", () => {
    expect(normalizeCpf("529.982.247-26")).toBeNull();
    expect(normalizeCpf("529.982.247-35")).toBeNull();
  });

  it("refuses the all-equal sequences, whose check digits match", () => {
    expect(normalizeCpf("111.111.111-11")).toBeNull();
    expect(normalizeCpf("00000000000")).toBeNull();
  });

  it("refuses anything not shaped like a CPF", () => {
    expect(normalizeCpf("")).toBeNull();
    expect(normalizeCpf("5299822472")).toBeNull();
    expect(normalizeCpf("529 982 247 25")).toBeNull();
    expect(normalizeCpf("529..982.247-25")).toBeNull();
    expect(normalizeCpf("abc")).toBeNull();
  });
});
