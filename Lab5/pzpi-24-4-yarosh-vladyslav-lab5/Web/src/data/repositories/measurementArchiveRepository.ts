import { ApiError, requestJSON } from '../../core/api/httpClient';

export type ArchiveMeasurement = {
  id: string;
  measurement_id: string;
  device_id: string;
  mass_grams: number;
  unit: 'g';
  source: 'esp32' | 'simulation';
  created_at: string;
};
export type ArchiveFilter = 'all' | ArchiveMeasurement['source'];
export const ARCHIVE_PAGE_SIZE = 100;
const uuid = (v: unknown): v is string => typeof v === 'string' && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(v);

export function parseArchiveMeasurement(value: unknown): ArchiveMeasurement {
  if (!value || typeof value !== 'object' || Array.isArray(value)) throw new ApiError('Некоректні дані зважування.');
  const m = value as Record<string, unknown>;
  if (!uuid(m.id) || !uuid(m.measurement_id) || typeof m.device_id !== 'string' || !m.device_id.trim() || m.device_id.length > 80 ||
      typeof m.mass_grams !== 'number' || !Number.isFinite(m.mass_grams) || m.mass_grams <= 0 || m.mass_grams > 100000 || m.unit !== 'g' ||
      (m.source !== 'esp32' && m.source !== 'simulation') || typeof m.created_at !== 'string' || !Number.isFinite(Date.parse(m.created_at))) {
    throw new ApiError('Некоректні дані зважування.');
  }
  return { id: m.id, measurement_id: m.measurement_id, device_id: m.device_id, mass_grams: m.mass_grams, unit: m.unit, source: m.source, created_at: m.created_at };
}
export const measurementArchiveRepository = {
  async list(offset = 0): Promise<ArchiveMeasurement[]> {
    if (!Number.isSafeInteger(offset) || offset < 0) throw new ApiError('Некоректна сторінка архіву.');
    const result = await requestJSON<unknown>(`/api/measurements?limit=${ARCHIVE_PAGE_SIZE}&offset=${offset}`);
    if (!Array.isArray(result) || result.length > ARCHIVE_PAGE_SIZE) throw new ApiError('Некоректний список зважувань.');
    const rows = result.map(parseArchiveMeasurement);
    if (new Set(rows.map(row => row.id)).size !== rows.length) throw new ApiError('Некоректний список зважувань.');
    return rows;
  },
};
export function mergeArchiveRows(previous: ArchiveMeasurement[], next: ArchiveMeasurement[]): ArchiveMeasurement[] {
  const known = new Set(previous.map(row => row.id));
  return [...previous, ...next.filter(row => !known.has(row.id))];
}
export function filterArchiveRows(rows: ArchiveMeasurement[], filter: ArchiveFilter) {
  return filter === 'all' ? rows : rows.filter(row => row.source === filter);
}
export function archiveSourceLabel(row: ArchiveMeasurement): string {
  if (row.source === 'simulation') return 'Симуляція';
  if (row.device_id === 'QA-WEB-ESP32-TEST') return 'ESP32 · QA-тест';
  return 'ESP32 · заявлене джерело';
}
