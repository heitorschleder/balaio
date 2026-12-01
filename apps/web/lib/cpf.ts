/** `529.982.247-25` or `52998224725`; the dots and the dash are each optional. */
const SHAPE = /^\d{3}\.?\d{3}\.?\d{3}-?\d{2}$/;

/**
 * The 11 digits of a CPF, or null when `input` is not one. Same rule as the orders service's `Cpf`:
 * the right shape, not all digits equal (those pass the check digits but are never issued), and both
 * check digits right.
 */
export function normalizeCpf(input: string): string | null {
  const trimmed = input.trim();
  if (!SHAPE.test(trimmed)) return null;
  const digits = trimmed.replace(/[.-]/g, "");
  if (new Set(digits).size === 1) return null;
  if (checkDigit(digits, 9) !== Number(digits[9]) || checkDigit(digits, 10) !== Number(digits[10])) return null;
  return digits;
}

/** The check digit after the first `length` digits: weights length+1 down to 2, mod 11. */
function checkDigit(digits: string, length: number): number {
  let sum = 0;
  for (let i = 0; i < length; i++) sum += Number(digits[i]) * (length + 1 - i);
  const rest = sum % 11;
  return rest < 2 ? 0 : 11 - rest;
}
