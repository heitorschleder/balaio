import type { Address, Item } from '../api/types';

export const plural = (n: number, one: string, many: string) => `${n} ${n === 1 ? one : many}`;

export const itemCount = (items: Item[]) => items.reduce((sum, item) => sum + item.quantity, 0);

export const streetLine = (a: Address) => `${a.street}, ${a.number}${a.complement ? ` – ${a.complement}` : ''}`;

/** Local time of day, 24 h, as couriers in Brazil read it. */
export function timeOfDay(iso: string | Date, withSeconds = false): string {
  const d = typeof iso === 'string' ? new Date(iso) : iso;
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${pad(d.getHours())}:${pad(d.getMinutes())}${withSeconds ? `:${pad(d.getSeconds())}` : ''}`;
}
