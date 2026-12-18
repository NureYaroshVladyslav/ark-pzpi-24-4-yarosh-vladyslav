import type { Entry, Product, Nutrients } from '../../core/types/common';
import { ENDPOINTS } from '../../core/api/endpoints';
import { requestJSON } from '../../core/api/httpClient';

type ApiEntry = Nutrients & {
  id: string;
  product_id: string | null;
  name: string;
  meal: string;
  grams: number;
  date: string;
  created_at: string;
  measurement_id?: string | null;
  measurement_source?: string | null;
};

function fromApiEntry(e: ApiEntry): Entry {
  return {
    id: e.id, productId: e.product_id, name: e.name, meal: e.meal,
    date: e.date, grams: e.grams, calories: e.calories,
    protein: e.protein, fat: e.fat, carbs: e.carbs,
    measurementId: e.measurement_id,
    measurementSource: e.measurement_source,
  };
}

export const diaryRepository = {
  listRemote: async (): Promise<Entry[]> => (await requestJSON<ApiEntry[]>(ENDPOINTS.diaryEntries)).map(fromApiEntry),
  createRemote: async (product: Product, grams: number, meal: string, date: string): Promise<Entry> =>
    fromApiEntry(await requestJSON<ApiEntry>(ENDPOINTS.diaryEntries, {
      method: 'POST', body: JSON.stringify({ product_id: String(product.id), grams, meal, date }),
    })),
  createRecipeRemote: async (recipe: Omit<Entry, 'id' | 'date' | 'meal' | 'productId'>, date: string, meal = 'Обід'): Promise<Entry> =>
    fromApiEntry(await requestJSON<ApiEntry>(ENDPOINTS.diaryEntries, {
      method: 'POST', body: JSON.stringify({
        date, meal, grams: recipe.grams,
        custom_product: {
          name: recipe.name, brand: null,
          calories_per_100g: recipe.calories * 100 / recipe.grams,
          protein_per_100g: recipe.protein * 100 / recipe.grams,
          fat_per_100g: recipe.fat * 100 / recipe.grams,
          carbs_per_100g: recipe.carbs * 100 / recipe.grams,
        },
      }),
    })),
  updateRemote: async (id: string, patch: { grams: number; meal: string; product_id?: string }): Promise<Entry> =>
    fromApiEntry(await requestJSON<ApiEntry>(`${ENDPOINTS.diaryEntries}/${encodeURIComponent(id)}`, {
      method: 'PATCH', body: JSON.stringify(patch),
    })),
  deleteRemote: async (id: string): Promise<void> =>
    requestJSON<void>(`${ENDPOINTS.diaryEntries}/${encodeURIComponent(id)}`, { method: 'DELETE' }),
};

// Browser-only preferences are retained separately from API-backed diary entries.
export function readStored<T>(key: string, fallback: T): T {
  try { const raw = localStorage.getItem(key); return raw === null ? fallback : JSON.parse(raw) as T; }
  catch { return fallback; }
}
export function store<T>(key: string, value: T) {
  try { localStorage.setItem(key, JSON.stringify(value)); } catch { /* private browsing / storage disabled */ }
}
