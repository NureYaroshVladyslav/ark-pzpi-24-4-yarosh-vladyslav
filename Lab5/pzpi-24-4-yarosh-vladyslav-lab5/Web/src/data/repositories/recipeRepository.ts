import {ENDPOINTS} from '../../core/api/endpoints';
import {requestJSON} from '../../core/api/httpClient';
import type {Recipe, RecipeInput} from '../../features/recipes/recipes.types';

export const recipeRepository = {
  listRemote: (): Promise<Recipe[]> => requestJSON<Recipe[]>(ENDPOINTS.recipes),
  createRemote: (input: RecipeInput): Promise<Recipe> => requestJSON<Recipe>(ENDPOINTS.recipes, {
    method: 'POST', body: JSON.stringify(input),
  }),
  updateRemote: (id: string, input: RecipeInput): Promise<Recipe> => requestJSON<Recipe>(
    `${ENDPOINTS.recipes}/${encodeURIComponent(id)}`, {method: 'PATCH', body: JSON.stringify(input)},
  ),
  deleteRemote: (id: string): Promise<void> => requestJSON<void>(
    `${ENDPOINTS.recipes}/${encodeURIComponent(id)}`, {method: 'DELETE'},
  ),
};
