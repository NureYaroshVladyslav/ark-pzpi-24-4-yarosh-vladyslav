export type Nutrients = { calories: number; protein: number; carbs: number; fat: number };
export type ProductValueSource = 'unknown' | 'manual' | 'ocr_reviewed';
export type ProductCategory = 'vegetables' | 'fruit' | 'meat' | 'fish' | 'dairy' | 'grain' | 'bakery' | 'drinks' | 'sweets' | 'other';
export type Product = Nutrients & {
  id: number | string;
  name: string;
  brand?: string | null;
  barcode?: string | null;
  category: string;
  categoryCode?: ProductCategory;
  source: string;
  valueSource?: ProductValueSource;
  fiber: number;
};
export type Entry = Nutrients & {
  id: number | string;
  productId: number | string | null;
  name: string;
  meal: string;
  grams: number;
  date: string;
  measurementId?: string | null;
  measurementSource?: string | null;
};

// В.1
export function todayISO(date = new Date()): string {
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2,'0')}-${String(date.getDate()).padStart(2,'0')}`;
}
export function addDaysBefore(iso: string, count: number): string {
  const [y,m,d] = iso.split('-').map(Number);
  const dt = new Date(y, m - 1, d + count);
  return todayISO(dt);
}
export function formatDateBefore(iso: string, options: Intl.DateTimeFormatOptions = {day: 'numeric', month: 'long', year: 'numeric'}): string {
  const [y,m,d] = iso.split('-').map(Number);
  return new Intl.DateTimeFormat('uk-UA', options).format(new Date(y,m-1,d));
}
export function weekDatesBefore(iso: string): {iso: string; weekday: string; num: number}[] {
  const [y,m,d] = iso.split('-').map(Number);
  const dt = new Date(y,m-1,d);
  const offset = (dt.getDay() + 6) % 7;
  return Array.from({length: 7}, (_,i) => {
    const date = addDaysBefore(iso, i-offset);
    return {iso:date, weekday:formatDateBefore(date,{weekday:'short'}),num:Number(date.slice(-2))};
  });
}

// В.2
class LocalCalendarDate {
  private readonly year: number;
  private readonly month: number;
  private readonly day: number;

  private constructor(year: number, month: number, day: number) {
    this.year = year;
    this.month = month;
    this.day = day;
  }

  static fromISO(iso: string): LocalCalendarDate {
    const [year, month, day] = iso.split('-').map(Number);
    return new LocalCalendarDate(year, month, day);
  }

  private asDate(offset = 0): Date {
    return new Date(this.year, this.month - 1, this.day + offset);
  }

  shiftedISO(days: number): string {
    return todayISO(this.asDate(days));
  }

  format(options: Intl.DateTimeFormatOptions): string {
    return new Intl.DateTimeFormat('uk-UA', options).format(this.asDate());
  }

  weekdayIndex(): number {
    return this.asDate().getDay();
  }
}

export function addDays(iso: string, count: number): string {
  return LocalCalendarDate.fromISO(iso).shiftedISO(count);
}

export function formatDate(
  iso: string,
  options: Intl.DateTimeFormatOptions = {
    day: 'numeric', month: 'long', year: 'numeric',
  },
): string {
  return LocalCalendarDate.fromISO(iso).format(options);
}

export function weekDates(iso: string): {
  iso: string; weekday: string; num: number;
}[] {
  const base = LocalCalendarDate.fromISO(iso);
  const offset = (base.weekdayIndex() + 6) % 7;

  return Array.from({length: 7}, (_, index) => {
    const date = base.shiftedISO(index - offset);
    return {
      iso: date,
      weekday: formatDate(date, {weekday: 'short'}),
      num: Number(date.slice(-2)),
    };
  });
}

// В.3
export type ExportRange = '7' | '30' | 'all';
export type ExportPeriod = { start: string | null; end: string | null };

export function getExportPeriodBefore(
  range: ExportRange, end: string,
): ExportPeriod {
  const start = range === 'all' ? null
    : addDaysBefore(end, range === '7' ? -6 : -29);
  return {start, end: range === 'all' ? null : end};
}

// В.4
export function getExportPeriod(
  range: ExportRange, end: string,
): ExportPeriod {
  if (range === 'all') {
    return {start: null, end: null};
  }

  const days = range === '7' ? 7 : 30;
  return {start: addDays(end, 1 - days), end};
}

// В.5
function quoted(value: string|number): string {
 const text = String(value);
 const safe = /^[=+@\t\r]/.test(text) ? "'"+text : text;
 return '"'+safe.replace(/"/g,'""')+'"';
}
export function makeExportBefore(format:'csv'|'json',entries:Entry[],products:Product[]):string {
 if(format==='json')return JSON.stringify({exportedAt:new Date().toISOString(),source:"SmartNutrition API",entries,products},null,2);
 const csv=['date,meal,product,grams,calories,protein,carbs,fat',...entries.map(e=>[e.date,e.meal,e.name,e.grams,e.calories,e.protein,e.carbs,e.fat].map(quoted).join(','))].join('\r\n');
 return '\ufeff'+csv;
}

// В.6
export type ExportFormat = 'csv' | 'json';

type ExportStrategy = (entries: Entry[], products: Product[]) => string;

function serializeCsv(entries: Entry[]): string {
  const header = 'date,meal,product,grams,calories,protein,carbs,fat';
  const rows = entries.map(entry => [
    entry.date, entry.meal, entry.name, entry.grams,
    entry.calories, entry.protein, entry.carbs, entry.fat,
  ].map(quoted).join(','));
  return '\ufeff' + [header, ...rows].join('\r\n');
}

function serializeJson(entries: Entry[], products: Product[]): string {
  return JSON.stringify({
    exportedAt: new Date().toISOString(),
    source: 'SmartNutrition API',
    entries,
    products,
  }, null, 2);
}

const exportStrategies: Record<ExportFormat, ExportStrategy> = {
  csv: serializeCsv,
  json: serializeJson,
};

export function makeExport(
  format: ExportFormat, entries: Entry[], products: Product[],
): string {
  return exportStrategies[format](entries, products);
}
