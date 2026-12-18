import type { ProductValueSource } from '../types/common';

export function normalizeValueSource(value: unknown): ProductValueSource {
  return value === 'manual' || value === 'ocr_reviewed' ? value : 'unknown';
}

export function valueSourceLabel(value: unknown): string {
  switch (normalizeValueSource(value)) {
    case 'manual': return 'Ручне введення';
    case 'ocr_reviewed': return 'OCR · перевірено користувачем';
    default: return 'Невідоме джерело';
  }
}
