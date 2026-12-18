export type Page = 'overview' | 'diary' | 'measurements' | 'catalog' | 'recipes' | 'history' | 'export' | 'settings';
export type Nutrients = { calories: number; protein: number; carbs: number; fat: number };
// Demo products retain numeric IDs; FastAPI uses UUID strings.
export type ProductValueSource = 'unknown' | 'manual' | 'ocr_reviewed';
export type ProductCategory = 'vegetables' | 'fruit' | 'meat' | 'fish' | 'dairy' | 'grain' | 'bakery' | 'drinks' | 'sweets' | 'other';
export type CategoryOption = { code: ProductCategory; label: string };
export type ProductFilters = { category?: ProductCategory; valueSources?: ProductValueSource[]; q?: string };
export type Product = Nutrients & {
  id: number | string;
  name: string;
  brand?: string | null;
  barcode?: string | null;
  category: string;
  categoryCode?: ProductCategory;
  source: string;
  valueSource?: ProductValueSource;
  fiber: number;
};
export type ProductInput = Pick<Product, 'name' | 'calories' | 'protein' | 'carbs' | 'fat'> & { brand: string | null; barcode?: string | null; categoryCode?: ProductCategory };
export type Entry = Nutrients & {
  id: number | string;
  productId: number | string | null;
  name: string;
  meal: string;
  grams: number;
  date: string;
  measurementId?: string | null;
  measurementSource?: string | null;
};
export type Goals = Nutrients;
