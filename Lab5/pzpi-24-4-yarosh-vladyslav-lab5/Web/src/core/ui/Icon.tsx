const icons: Record<string, string> = {
  overview: 'dashboard', diary: 'calendar_month', catalog: 'grocery', recipes: 'menu_book',
  history: 'monitoring', export: 'download', settings: 'settings', search: 'search',
  add: 'add', edit: 'edit', delete: 'delete', more: 'more_horiz', close: 'close',
  theme: 'dark_mode', chevron: 'chevron_right', back: 'arrow_back', check: 'check',
  wifi: 'cloud_off', info: 'info', food: 'restaurant', filter: 'tune', sync: 'sync',
  warning: 'warning', menu: 'menu', calendar: 'calendar_today', target: 'track_changes',
};
export function Icon({ name, size = 'md' }: { name: string; size?: 'sm' | 'md' | 'lg' }) {
  return <span className={`material-symbols-rounded icon-${size}`} aria-hidden="true">{icons[name] || name}</span>;
}
