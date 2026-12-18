/** Only same-origin /api requests receive the current session token. */
export class ApiError extends Error {
  constructor(message: string, public readonly status?: number) { super(message); this.name = 'ApiError'; }
}
const STORAGE_KEY = 'smartnutrition:session:v1';
let token: string | null = null;
try { token = sessionStorage.getItem(STORAGE_KEY); } catch { /* storage disabled */ }
let generation = 0;
let controller = new AbortController();
const listeners = new Set<() => void>();
export const getSessionToken = () => token;
export const sessionVersion = () => generation;
export function setSessionToken(value: string | null) {
  // Clear advisor data on logout or a different authenticated session, not on reload.
  if (!value || value !== token) {
    try { sessionStorage.removeItem('smartnutrition:advisor-session:v1'); } catch { /* storage disabled */ }
  }
  controller.abort(); controller = new AbortController(); generation++;
  token = value;
  try { if (value) sessionStorage.setItem(STORAGE_KEY, value); else sessionStorage.removeItem(STORAGE_KEY); } catch { /* in-memory session */ }
  listeners.forEach(listener => listener());
}
export function subscribeSession(listener: () => void) {
  listeners.add(listener); return () => { listeners.delete(listener); };
}
export function assertSession(version: number) {
  if (version !== generation) throw new ApiError('Сеанс завершено.');
}
export async function requestResponse(url: string, options: RequestInit = {}, authenticated = true): Promise<Response> {
  const version = generation;
  const headers = new Headers(options.headers);
  if (!headers.has('Accept')) headers.set('Accept', 'application/json');
  if (options.body && !(options.body instanceof FormData) && !headers.has('Content-Type')) headers.set('Content-Type', 'application/json');
  if (authenticated && token && url.startsWith('/api/') && !url.startsWith('//')) headers.set('Authorization', `Bearer ${token}`);
  let response: Response;
  try {
    response = await fetch(url, {...options, headers, cache: 'no-store', signal: authenticated ? controller.signal : options.signal});
  } catch {
    if (authenticated) assertSession(version);
    throw new ApiError('Немає з’єднання з API. Перевірте, чи працює FastAPI на 127.0.0.1:8000.');
  }
  if (authenticated) assertSession(version);
  if (!response.ok) {
    let detail = '';
    try {
      const body: unknown = await response.json();
      if (typeof body === 'object' && body !== null && 'detail' in body) {
        const d = (body as {detail: unknown}).detail;
        if (typeof d === 'string') detail = d;
        else if (Array.isArray(d)) detail = 'Перевірте правильність заповнення полів.';
      }
    } catch { /* non-JSON proxy error */ }
    if (authenticated) {
      assertSession(version);
      if (response.status === 401) setSessionToken(null);
    }
    throw new ApiError(detail || (response.status >= 500 ? 'Сервер недоступний або сталася внутрішня помилка.' : `Сервер повернув HTTP ${response.status}.`), response.status);
  }
  return response;
}
export async function requestJSON<T>(url: string, options: RequestInit = {}, authenticated = true): Promise<T> {
  const version = generation;
  const response = await requestResponse(url, options, authenticated);
  const result = response.status === 204 ? undefined : await response.json();
  if (authenticated) assertSession(version);
  return result as T;
}
export const getJSON = <T,>(url: string) => requestJSON<T>(url);
