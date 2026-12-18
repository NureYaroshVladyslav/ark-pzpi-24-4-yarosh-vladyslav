import type { Entry, Nutrients, Product } from '../types/common';
export const zeroNutrients = (): Nutrients => ({ calories: 0, protein: 0, carbs: 0, fat: 0 });
export function sumNutrition(entries: Entry[]): Nutrients {
  return entries.reduce((total,e) => ({calories:total.calories + e.calories, protein:total.protein + e.protein, carbs:total.carbs + e.carbs, fat:total.fat + e.fat}),zeroNutrients());
}
export function toEntry(product: Product, grams: number, meal: string, date: string, id: number): Entry {
  const ratio = grams / 100;
  return { id, productId: product.id, name: product.name, meal, grams, date,
    calories: Math.round(product.calories * ratio), protein: +(product.protein * ratio).toFixed(1),
    carbs: +(product.carbs * ratio).toFixed(1), fat: +(product.fat * ratio).toFixed(1) };
}
