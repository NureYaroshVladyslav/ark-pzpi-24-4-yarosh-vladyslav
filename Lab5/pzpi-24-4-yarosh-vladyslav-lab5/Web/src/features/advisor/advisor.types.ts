export type AdvisorCuisine = 'any' | 'ukrainian' | 'italian' | 'asian' | 'mediterranean';
export type AdvisorMessage = { role: 'user' | 'assistant'; content: string };
export type AdvisorChatResponse = { reply: string; source: 'gemini' | 'local'; model: string };
export type AdvisorContextRequest = {
  date: string;
  product_ids: string[];
  cuisine: AdvisorCuisine;
  share_with_ai: boolean;
};
export type AdvisorIdea = { title: string; description: string; ingredients: string[] };
export type AdvisorContextResponse = {
  date: string;
  entry_count: number;
  meal_count: number;
  cuisine: AdvisorCuisine;
  summary: string;
  source: 'gemini' | 'local';
  ideas: AdvisorIdea[];
};
