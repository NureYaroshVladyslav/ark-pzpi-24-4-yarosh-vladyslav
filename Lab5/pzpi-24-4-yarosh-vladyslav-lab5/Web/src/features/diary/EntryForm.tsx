import { useState } from 'react';
import type { FormEvent } from 'react';
import type { Entry, Product } from '../../core/types/common';
import { Modal } from '../../core/ui/Modal';
import { Field } from '../../core/ui/Field';
import { Button } from '../../core/ui/Button';
import { Icon } from '../../core/ui/Icon';

export function EntryForm({ products, value, defaultMeal, onClose, onSave }: {
  products: Product[]; value?: Entry; defaultMeal: string; onClose: () => void;
  onSave: (product: Product | undefined, grams: number, meal: string, id?: number | string) => Promise<void>;
}) {
  const measurementLocked = Boolean(value?.measurementId) || value?.measurementSource === 'esp32';
  const matchesOriginal = products.some(p => String(p.id) === String(value?.productId));
  const [productId, setProductId] = useState(value
    ? matchesOriginal ? String(value.productId) : ''
    : String(products[0]?.id ?? ''));
  const [grams, setGrams] = useState(value?.grams ?? 100);
  const [meal, setMeal] = useState(value?.meal ?? defaultMeal);
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);
  const product = products.find(p => String(p.id) === productId);

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!value && !product) return setError('Спочатку створіть продукт у каталозі');
    const savedGrams = measurementLocked && value ? value.grams : grams;
    const savedProduct = measurementLocked && value
      ? products.find(p => String(p.id) === String(value.productId))
      : product;
    if (!Number.isFinite(savedGrams) || savedGrams <= 0 || savedGrams > 10000) return setError('Вкажіть масу від 0 до 10000 г');
    setError(''); setSaving(true);
    try { await onSave(savedProduct, savedGrams, meal, value?.id); }
    catch (err) { setError(err instanceof Error ? err.message : 'Не вдалося зберегти запис'); }
    finally { setSaving(false); }
  }

  return <Modal title={value ? 'Редагувати запис' : 'Додати до щоденника'} onClose={onClose}>
    <form className="form" onSubmit={submit}>
      {error && <div className="error-box" role="alert"><Icon name="warning" size="sm" />{error}</div>}
      {products.length === 0 && <p className="simulation-note">Каталог порожній або недоступний. Додайте продукт у каталозі та поверніться до щоденника.</p>}
      <Field label="Продукт">
        <select value={productId} disabled={measurementLocked} onChange={e => setProductId(e.target.value)}>
          {value && !matchesOriginal && <option value="">{value.name} (збережений запис)</option>}
          {products.map(p => <option value={String(p.id)} key={p.id}>{p.name}</option>)}
        </select>
      </Field>
      <div className="form-grid">
        <Field label="Маса, г">
          <div style={{ position: 'relative', minWidth: 0 }}>
            <input type="number" value={grams} readOnly={measurementLocked} aria-describedby={measurementLocked ? "measurement-lock-note" : undefined} min="0.1" max="10000" step="0.1" onChange={e => setGrams(Number(e.target.value))} style={measurementLocked ? { paddingRight: 40, appearance: 'textfield', MozAppearance: 'textfield' } : undefined} />
            {measurementLocked && <span aria-hidden="true" style={{ position: 'absolute', right: 13, top: '50%', transform: 'translateY(-50%)', display: 'flex', alignItems: 'center', color: 'var(--muted)', pointerEvents: 'none' }}><Icon name="lock" size="sm" /></span>}
          </div>
        </Field>
        <Field label="Прийом їжі"><select value={meal} onChange={e => setMeal(e.target.value)}>{['Сніданок', 'Обід', 'Вечеря', 'Перекус'].map(m => <option key={m}>{m}</option>)}</select></Field>
      </div>
      {measurementLocked && <p className="simulation-note" id="measurement-lock-note">{value?.measurementSource === 'esp32' ? 'Масу отримано з ESP32.' : 'Запис пов’язано зі зважуванням.'} Масу та продукт не можна змінити, щоб зберегти зв’язок із вимірюванням. Ви можете змінити прийом їжі.</p>}
      {product && <div className="calculation"><span>Буде додано</span><b>{Math.round(product.calories * grams / 100)} ккал</b><small>Б {+(product.protein * grams / 100).toFixed(1)} · В {+(product.carbs * grams / 100).toFixed(1)} · Ж {+(product.fat * grams / 100).toFixed(1)}</small></div>}
      {value && !product && !measurementLocked && <p className="simulation-note">Для цього запису збережено харчові показники на сервері. Можна змінити масу та прийом їжі, навіть якщо початковий продукт видалено.</p>}
      <div className="modal-actions"><Button variant="ghost" onClick={onClose}>Скасувати</Button><Button type="submit" disabled={saving || (!value && !product)}>{saving ? 'Зберігаємо…' : value ? 'Оновити' : 'Додати'}</Button></div>
    </form>
  </Modal>;
}
