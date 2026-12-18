import type { ProductCategory } from '../types/common';
// Fallback for legacy records; the selector itself uses the server dictionary.
const labels: Record<ProductCategory, string> = {
  vegetables: 'Овочі та зелень', fruit: 'Фрукти та ягоди', meat: 'М’ясо та птиця',
  fish: 'Риба та морепродукти', dairy: 'Молочні продукти', grain: 'Крупи та макаронні вироби',
  bakery: 'Хлібобулочні вироби', drinks: 'Напої', sweets: 'Солодощі', other: 'Інше',
};
export function normalizeCategory(value: unknown): ProductCategory {
  return typeof value === 'string' && Object.prototype.hasOwnProperty.call(labels, value) ? value as ProductCategory : 'other';
}
export function categoryLabel(value: unknown): string { return labels[normalizeCategory(value)]; }
