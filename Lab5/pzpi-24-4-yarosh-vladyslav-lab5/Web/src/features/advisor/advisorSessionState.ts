import type { AdvisorCuisine, AdvisorMessage, AdvisorContextResponse } from './advisor.types';

const KEY = 'smartnutrition:advisor-session:v1';
const cuisines = new Set(['any', 'ukrainian', 'italian', 'asian', 'mediterranean']);
const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export type AdvisorSessionState = {
  open: boolean;
  tab: 'chat' | 'ideas';
  messages: AdvisorMessage[];
  draft: string;
  query: string;
  selected: string[];
  cuisine: AdvisorCuisine;
  date: string;
  result: { key: string; value: AdvisorContextResponse } | null;
};
export const advisorContextKey = (date: string, cuisine: AdvisorCuisine, selected: string[]) => JSON.stringify([date, cuisine, selected]);
const empty = (date: string): AdvisorSessionState => ({ open: false, tab: 'chat', messages: [], draft: '', query: '', selected: [], cuisine: 'any', date, result: null });
const object = (v: unknown): v is Record<string, unknown> => typeof v === 'object' && v !== null && !Array.isArray(v);
const validDate = (v: unknown): v is string => typeof v === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(v) && !Number.isNaN(Date.parse(v)) && new Date(v).toISOString().slice(0,10) === v;
const validMessage = (v: unknown): v is AdvisorMessage => object(v) && (v.role === 'user' || v.role === 'assistant') && typeof v.content === 'string' && v.content.length <= 60000;
const validResult = (v: unknown): v is AdvisorContextResponse => object(v) && validDate(v.date) && typeof v.cuisine === 'string' && cuisines.has(v.cuisine) && typeof v.summary === 'string' && (v.source === 'local' || v.source === 'gemini') && Number.isInteger(v.entry_count) && Number.isInteger(v.meal_count) && Array.isArray(v.ideas) && v.ideas.length <= 30 && v.ideas.every(i => object(i) && typeof i.title === 'string' && typeof i.description === 'string' && Array.isArray(i.ingredients) && i.ingredients.every(x => typeof x === 'string'));

export function readAdvisorState(accountKey: string, initialDate: string): AdvisorSessionState {
  const defaults = empty(initialDate);
  try {
    const raw = sessionStorage.getItem(KEY);
    if (!raw || raw.length > 2_000_000) return defaults;
    const envelope: unknown = JSON.parse(raw);
    if (!object(envelope) || envelope.owner !== accountKey || !object(envelope.state)) return defaults;
    const s = envelope.state;
    const date = validDate(s.date) ? s.date : initialDate;
    const cuisine = typeof s.cuisine === 'string' && cuisines.has(s.cuisine) ? s.cuisine as AdvisorCuisine : 'any';
    const selected = Array.isArray(s.selected) ? [...new Set(s.selected.filter((x): x is string => typeof x === 'string' && uuid.test(x)))].slice(0,12) : [];
    const messages = Array.isArray(s.messages) && s.messages.every(validMessage) ? s.messages.slice(-14) : [];
    const key = advisorContextKey(date, cuisine, selected);
    const result = object(s.result) && s.result.key === key && validResult(s.result.value) && s.result.value.date === date && s.result.value.cuisine === cuisine && selected.length > 0 ? { key, value: s.result.value } : null;
    return { open: s.open === true, tab: s.tab === 'ideas' ? 'ideas' : 'chat', messages, draft: typeof s.draft === 'string' ? s.draft.slice(0,3000) : '', query: typeof s.query === 'string' ? s.query.slice(0,1000) : '', selected, cuisine, date, result };
  } catch { return defaults; }
}

export function writeAdvisorState(accountKey: string, state: AdvisorSessionState): void {
  try {
    // Explicit whitelist: no token, consent, request state or API error is saved.
    const { open, tab, messages, draft, query, selected, cuisine, date, result } = state;
    sessionStorage.setItem(KEY, JSON.stringify({ owner: accountKey, state: { open, tab, messages: messages.slice(-14), draft, query, selected, cuisine, date, result } }));
  } catch { /* In-memory state continues if storage is unavailable. */ }
}
