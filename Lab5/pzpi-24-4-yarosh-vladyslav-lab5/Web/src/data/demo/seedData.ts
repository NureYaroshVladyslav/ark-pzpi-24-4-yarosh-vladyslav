import type { Entry, Goals, Product } from '../../core/types/common';
import { addDays, todayISO } from '../../core/utils/dates';
export const productsSeed: Product[] = [
  { id: 1, name: "Гречка варена", category: "Крупи", calories: 110, protein: 4.2, carbs: 21.3, fat: 1.1, fiber: 2.7, source: "USDA FoodData Central" },
  { id: 2, name: "Філе куряче запечене", category: "М’ясо", calories: 165, protein: 31, carbs: 0, fat: 3.6, fiber: 0, source: "Власний запис" },
  { id: 3, name: "Авокадо", category: "Фрукти", calories: 160, protein: 2, carbs: 8.5, fat: 14.7, fiber: 6.7, source: "USDA FoodData Central" },
  { id: 4, name: "Йогурт грецький 2%", category: "Молочне", calories: 73, protein: 9.9, carbs: 3.9, fat: 2, fiber: 0, source: "Етикетка виробника" },
  { id: 5, name: "Лосось запечений", category: "Риба", calories: 206, protein: 22, carbs: 0, fat: 12, fiber: 0, source: "USDA FoodData Central" },
  { id: 6, name: "Броколі на парі", category: "Овочі", calories: 35, protein: 2.4, carbs: 7.2, fat: 0.4, fiber: 3.3, source: "USDA FoodData Central" },
  { id: 7, name: "Банан", category: "Фрукти", calories: 89, protein: 1.1, carbs: 22.8, fat: 0.3, fiber: 2.6, source: "USDA FoodData Central" },
];

export const goalsSeed: Goals = { calories: 2000, protein: 110, carbs: 240, fat: 67 };
const today = todayISO();
export const entriesSeed: Entry[] = [
  { id: 1, productId: 4, name: "Йогурт грецький 2%", meal: "Сніданок", grams: 180, date: today, calories: 131, protein: 17.8, carbs: 7, fat: 3.6 },
  { id: 2, productId: 7, name: "Банан", meal: "Сніданок", grams: 120, date: today, calories: 107, protein: 1.3, carbs: 27.4, fat: 0.4 },
  { id: 3, productId: 1, name: "Гречка варена", meal: "Обід", grams: 220, date: today, calories: 242, protein: 9.2, carbs: 46.9, fat: 2.4 },
  { id: 4, productId: 2, name: "Філе куряче запечене", meal: "Обід", grams: 160, date: today, calories: 264, protein: 49.6, carbs: 0, fat: 5.8 },
  { id: 5, productId: 6, name: "Броколі на парі", meal: "Вечеря", grams: 180, date: today, calories: 63, protein: 4.3, carbs: 13, fat: 0.7 },
  { id: 6, productId: 5, name: "Лосось запечений", meal: "Вечеря", grams: 140, date: today, calories: 288, protein: 30.8, carbs: 0, fat: 16.8 },
  { id: 7, productId: 3, name: "Авокадо", meal: "Перекус", grams: 70, date: addDays(today, -1), calories: 112, protein: 1.4, carbs: 6, fat: 10.3 },
];
