/** Use local calendar dates, avoiding UTC day shifts. */
export function todayISO(date = new Date()): string {
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2,'0')}-${String(date.getDate()).padStart(2,'0')}`;
}
export function addDays(iso: string, count: number): string {
  const [y,m,d] = iso.split('-').map(Number);
  const dt = new Date(y, m - 1, d + count);
  return todayISO(dt);
}
export function formatDate(iso: string, options: Intl.DateTimeFormatOptions = {day: 'numeric', month: 'long', year: 'numeric'}): string {
  const [y,m,d] = iso.split('-').map(Number);
  return new Intl.DateTimeFormat('uk-UA', options).format(new Date(y,m-1,d));
}
export function weekDates(iso: string): {iso: string; weekday: string; num: number}[] {
  const [y,m,d] = iso.split('-').map(Number);
  const dt = new Date(y,m-1,d);
  const offset = (dt.getDay() + 6) % 7;
  return Array.from({length: 7}, (_,i) => {
    const date = addDays(iso, i-offset);
    return {iso:date, weekday:formatDate(date,{weekday:'short'}),num:Number(date.slice(-2))};
  });
}
