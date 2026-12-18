import {useEffect, useState} from 'react';
import {resolveDark} from './themeMode';
import type {ThemeMode} from './themeMode';

const systemThemeQuery = '(prefers-color-scheme: dark)';

export function useAppTheme() {
  // Start from the device on every mount; manual overrides are session-local.
  const [themeMode, setThemeMode] = useState<ThemeMode>('system');
  const [systemDark, setSystemDark] = useState(() => window.matchMedia(systemThemeQuery).matches);

  useEffect(() => {
    const preference = window.matchMedia(systemThemeQuery);
    const handleChange = (event: MediaQueryListEvent) => {
      setSystemDark(event.matches);
      setThemeMode('system');
    };
    preference.addEventListener('change', handleChange);
    setSystemDark(preference.matches);
    return () => preference.removeEventListener('change', handleChange);
  }, []);

  const dark = resolveDark(themeMode, systemDark);
  const setDark = (value: boolean) => setThemeMode(value ? 'dark' : 'light');
  return {dark, themeMode, setThemeMode, setDark};
}
