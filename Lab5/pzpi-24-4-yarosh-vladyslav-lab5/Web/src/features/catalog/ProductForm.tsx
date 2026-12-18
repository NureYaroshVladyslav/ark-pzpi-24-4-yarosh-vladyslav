import {useState} from 'react';
import type {FormEvent} from 'react';
import type {Product,ProductInput,CategoryOption,ProductCategory} from '../../core/types/common';
import {valueSourceLabel} from '../../core/utils/productProvenance';
import {Modal} from '../../core/ui/Modal';
import {Field} from '../../core/ui/Field';
import {Button} from '../../core/ui/Button';
import {Icon} from '../../core/ui/Icon';
const nutrientKeys = ['calories', 'protein', 'carbs', 'fat'] as const;
type NutrientKey = typeof nutrientKeys[number];

// Keep editable text separate from numeric API values.
function normalizeNumber(value: string): string {
  return value.replace(/^0+(?=[0-9])/, '');
}

function parseNumber(value: string): number {
  const text = value.trim();
  if (text === '') return 0;
  if (!/^(?:[0-9]+(?:[.,][0-9]*)?|[.,][0-9]+)$/.test(text)) return NaN;
  return Number(text.replace(',', '.'));
}

export function ProductForm({ product, categories, onClose, onSave }: {
  product?: Product;
  categories: CategoryOption[];
  onClose: () => void;
  onSave: (p: ProductInput, id?: string | number) => Promise<void>;
}) {
  const [form, setForm] = useState<Omit<ProductInput, NutrientKey>>({
    name: product?.name ?? '', brand: product?.brand ?? '',
    barcode: product?.barcode ?? '', categoryCode: product?.categoryCode ?? 'other',
  });
  const [numbers, setNumbers] = useState<Record<NutrientKey, string>>({
    calories: String(product?.calories ?? 0),
    protein: String(product?.protein ?? 0),
    carbs: String(product?.carbs ?? 0),
    fat: String(product?.fat ?? 0),
  });
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);
  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!form.name.trim()) return setError('Вкажіть назву продукту');
    if (form.name.trim().length > 160) return setError('Назва занадто довга (до 160 символів)');
    const nutrients = {
      calories: parseNumber(numbers.calories),
      protein: parseNumber(numbers.protein),
      carbs: parseNumber(numbers.carbs),
      fat: parseNumber(numbers.fat),
    };
    if (Object.values(nutrients).some(n => !Number.isFinite(n) || n < 0)) return setError('Вкажіть невід’ємні числові значення');
    const barcode = (form.barcode ?? '').trim();
    if (barcode && !/^(?:[0-9]{8}|[0-9]{12}|[0-9]{13}|[0-9]{14})$/.test(barcode)) {
      return setError('Штрихкод має містити 8, 12, 13 або 14 цифр.');
    }
    setError(''); setSaving(true);
    try { await onSave({ ...form, ...nutrients, barcode: barcode || null }, product?.id); }
    catch (err) { setError(err instanceof Error ? err.message : 'Не вдалося зберегти продукт'); }
    finally { setSaving(false); }
  }
  return <Modal title={product ? 'Редагувати продукт' : 'Новий продукт'} onClose={onClose}>
    <form onSubmit={submit} className="form">
      {error && <div className="error-box" role="alert"><Icon name="warning" size="sm" />{error}</div>}
      <div className="form-grid">
        <Field label="Назва продукту" error={!form.name && error ? 'Обов’язкове поле' : undefined}>
          <input maxLength={160} value={form.name} onChange={e => setForm({ ...form, name: e.target.value })} placeholder="Наприклад, яблуко" />
        </Field>
        <Field label="Бренд (за бажанням)">
          <input maxLength={160} value={form.brand ?? ''} onChange={e => setForm({ ...form, brand: e.target.value })} placeholder="Наприклад, власний продукт" />
        </Field>
      </div>
      <Field label="Штрихкод (за бажанням)">
        <input type="text" inputMode="numeric" maxLength={14} value={form.barcode ?? ''}
          onChange={e => setForm({ ...form, barcode: e.target.value })}
          placeholder="Наприклад, 5901234123457" />
      </Field>
      <Field label="Категорія">
        <select value={form.categoryCode} onChange={e => setForm({ ...form, categoryCode: e.target.value as ProductCategory })}>
          {categories.map(c => <option key={c.code} value={c.code}>{c.label}</option>)}
        </select>
      </Field>
      <p className="form-section">Харчова цінність на 100 г</p>
      <p className="source-note">{product ? `Поточне джерело значень: ${valueSourceLabel(product.valueSource)}. Якщо змінити числові значення, джерело буде позначено як ручне введення.` : 'Джерело значень: Ручне введення'}</p>
      <div className="form-grid four">{nutrientKeys.map(key =>
        <Field key={key} label={{ calories: 'Калорії, ккал', protein: 'Білки, г', carbs: 'Вуглеводи, г', fat: 'Жири, г' }[key]}>
          <input type="text" inputMode="decimal" value={numbers[key]} placeholder="0"
            onFocus={e => { if (e.currentTarget.value === '0') e.currentTarget.select(); }}
            onChange={e => {
              const value = normalizeNumber(e.target.value);
              setNumbers(previous => ({ ...previous, [key]: value }));
            }} />
        </Field>
      )}</div>
      <p className="simulation-note"><Icon name="info" size="sm" /> Клітковина: наразі немає даних у API.</p>
      <div className="modal-actions"><Button variant="ghost" onClick={onClose}>Скасувати</Button><Button type="submit" disabled={saving}>{saving ? 'Зберігаємо…' : product ? 'Зберегти зміни' : 'Створити продукт'}</Button></div>
    </form>
  </Modal>;
}
