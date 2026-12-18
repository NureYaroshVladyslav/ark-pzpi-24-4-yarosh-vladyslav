import type { Product, ProductInput, ProductValueSource, ProductCategory, CategoryOption, ProductFilters } from '../../core/types/common';
import { normalizeCategory, categoryLabel } from '../../core/utils/productCategories';
import { normalizeValueSource } from '../../core/utils/productProvenance';
import { ENDPOINTS } from '../../core/api/endpoints';
import { requestJSON } from '../../core/api/httpClient';
import { productsSeed } from '../demo/seedData';
import { readStored, store } from './diaryRepository';

/** Demo products are kept separately: the diary/recipes have not yet been migrated to FastAPI. */
const DEMO_KEY = 'smartnutrition:products:v1';

/** Current FastAPI product contract. Fiber is not in its database yet. */
type ApiProduct = {
  id: string;
  name: string;
  brand: string | null;
  barcode?: string | null;
  calories_per_100g: number;
  protein_per_100g: number;
  fat_per_100g: number;
  carbs_per_100g: number;
  created_at: string;
  value_source?: ProductValueSource;
  category?: ProductCategory;
};

type ApiProductInput = Omit<ApiProduct, 'id' | 'created_at'>;

export function fromApiProduct(p: ApiProduct): Product {
  return {
    id: p.id, name: p.name, brand: p.brand,
    barcode: p.barcode ?? null,
    calories: p.calories_per_100g, protein: p.protein_per_100g,
    fat: p.fat_per_100g, carbs: p.carbs_per_100g,
    category: categoryLabel(p.category), categoryCode: normalizeCategory(p.category), fiber: 0, source: 'SmartNutrition API',
    valueSource: normalizeValueSource(p.value_source),
  };
}

function toApiProduct(p: ProductInput): ApiProductInput {
  return {
    name: p.name.trim(), brand: p.brand?.trim() || null,
    ...(p.barcode !== undefined ? { barcode: p.barcode?.trim() || null } : {}),
    ...(p.categoryCode !== undefined ? { category: p.categoryCode } : {}),
    calories_per_100g: p.calories, protein_per_100g: p.protein,
    fat_per_100g: p.fat, carbs_per_100g: p.carbs,
  };
}

// Compare with the values shown in the edit form, not a later refreshed snapshot.
// Do not send unchanged fields or relabel values on a metadata-only edit.
export function toApiProductPatch(p: ProductInput, original: Product): Partial<ApiProductInput> {
  const next = toApiProduct(p);
  const patch: Partial<ApiProductInput> = {};
  if (next.category !== undefined && next.category !== normalizeCategory(original.categoryCode)) patch.category = next.category;
  if (next.name !== original.name) patch.name = next.name;
  if (next.brand !== (original.brand ?? null)) patch.brand = next.brand;
  if (next.barcode !== undefined && next.barcode !== (original.barcode ?? null)) patch.barcode = next.barcode;
  if (next.calories_per_100g !== original.calories) patch.calories_per_100g = next.calories_per_100g;
  if (next.protein_per_100g !== original.protein) patch.protein_per_100g = next.protein_per_100g;
  if (next.fat_per_100g !== original.fat) patch.fat_per_100g = next.fat_per_100g;
  if (next.carbs_per_100g !== original.carbs) patch.carbs_per_100g = next.carbs_per_100g;
  if (patch.calories_per_100g !== undefined || patch.protein_per_100g !== undefined ||
      patch.fat_per_100g !== undefined || patch.carbs_per_100g !== undefined) {
    patch.value_source = 'manual';
  }
  return patch;
}

export const productRepository = {
  // Previous local products remain intact. They are only used for demo diary/recipes.
  load: (): Product[] => readStored(DEMO_KEY, productsSeed),
  save: (products: Product[]) => store(DEMO_KEY, products),
  listCategories: async (): Promise<CategoryOption[]> => requestJSON<CategoryOption[]>(`${ENDPOINTS.products}/categories`),
  listRemote: async (filters: ProductFilters = {}): Promise<Product[]> => {
    const params = new URLSearchParams();
    if (filters.category) params.set('category', filters.category);
    for (const source of new Set(filters.valueSources ?? [])) params.append('value_source', source);
    if (filters.q?.trim()) params.set('q', filters.q.trim());
    const query = params.toString();
    return (await requestJSON<ApiProduct[]>(`${ENDPOINTS.products}${query ? `?${query}` : ''}`)).map(fromApiProduct);
  },
  createRemote: async (p: ProductInput): Promise<Product> => fromApiProduct(
    await requestJSON<ApiProduct>(ENDPOINTS.products, { method: 'POST', body: JSON.stringify({ ...toApiProduct(p), value_source: 'manual' }) }),
  ),
  updateRemote: async (id: string, p: ProductInput, original: Product): Promise<Product> => fromApiProduct(
    await requestJSON<ApiProduct>(`${ENDPOINTS.products}/${encodeURIComponent(id)}`, { method: 'PATCH', body: JSON.stringify(toApiProductPatch(p, original)) }),
  ),
  deleteRemote: async (id: string): Promise<void> => requestJSON<void>(
    `${ENDPOINTS.products}/${encodeURIComponent(id)}`, { method: 'DELETE' },
  ),
};
