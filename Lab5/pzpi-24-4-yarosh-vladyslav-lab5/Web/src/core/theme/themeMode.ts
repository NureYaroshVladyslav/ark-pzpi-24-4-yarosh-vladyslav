export type ThemeMode = 'system' | 'light' | 'dark';
export const THEME_STORAGE_KEY = 'smartnutrition:theme-mode:v2';

export function normalizeThemeMode(value: unknown): ThemeMode {
  return value === 'light' || value === 'dark' ? value : 'system';
}

export function resolveDark(mode: ThemeMode, systemDark: boolean): boolean {
  return mode === 'system' ? systemDark : mode === 'dark';
}
