import type {Nutrients} from '../../core/types/common';

export type RecipeIngredient = {product_id: string | null; name: string; grams: number};
export type RecipeIngredientInput = {product_id: string; grams: number};
export type RecipeInput = {
  name: string;
  description: string;
  prep_minutes: number;
  servings: number;
  ingredients: RecipeIngredientInput[];
};
export type Recipe = Nutrients & {
  id: string;
  name: string;
  description: string;
  prep_minutes: number;
  servings: number;
  ingredients: RecipeIngredient[];
  grams: number;
  created_at: string;
};
