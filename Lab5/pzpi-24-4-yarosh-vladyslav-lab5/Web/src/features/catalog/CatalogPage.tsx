import {useEffect, useState} from 'react';
import {productRepository} from '../../data/repositories/productRepository';
import type {Product, CategoryOption, ProductCategory, ProductValueSource} from '../../core/types/common';
import {valueSourceLabel} from '../../core/utils/productProvenance';
import {Icon} from '../../core/ui/Icon';
import {Card} from '../../core/ui/Card';
import {Button} from '../../core/ui/Button';
import {EmptyState} from '../../core/ui/EmptyState';
export function CatalogPage({ products, query, setQuery, category, setCategory, categories, valueSources, setValueSources, open, edit, create, remove, status, error, retry, busy }: {
  products: Product[]; query: string; setQuery: (s: string) => void; category: ProductCategory | ''; setCategory: (s: ProductCategory | '') => void;
  categories: CategoryOption[]; valueSources: ProductValueSource[]; setValueSources: (s: ProductValueSource[]) => void;
  open: (p: Product) => void; edit: (p: Product) => void; create: () => void; remove: (id: number | string) => void;
  status: 'loading' | 'ready' | 'error'; error: string; retry: () => void; busy: boolean;
}) {
  const search = query.trim();
  const sourceKey = valueSources.join(',');
  const hasFilters = Boolean(search || category || sourceKey);
  const filterKey = JSON.stringify([category, sourceKey, search]);
  // Keep filtered results separate from the full catalog used by recipes and diary.
  const [result, setResult] = useState<{key: string; base: Product[]; items: Product[]; error: string} | null>(null);
  useEffect(() => {
    if (!hasFilters || status !== 'ready' || busy) return;
    let active = true;
    const timer = window.setTimeout(() => {
      productRepository.listRemote({category: category || undefined, valueSources: sourceKey ? sourceKey.split(',') as ProductValueSource[] : [], q: search})
        .then(items => { if (active) setResult({key: filterKey, base: products, items, error: ''}); })
        .catch(err => { if (active) setResult({key: filterKey, base: products, items: [], error: err instanceof Error ? err.message : 'Не вдалося застосувати фільтри'}); });
    }, 180);
    return () => { active = false; window.clearTimeout(timer); };
  }, [hasFilters, status, busy, category, sourceKey, search, filterKey, products]);
  const current = result?.key === filterKey && result.base === products ? result : null;
  const filtering = hasFilters && !current;
  const filterError = hasFilters ? current?.error ?? '' : '';
  const filtered = hasFilters ? current?.items ?? [] : products;
  const reset = () => { setQuery(''); setCategory(''); setValueSources([]); };
  return <div className="page-stack">
    <div className="catalog-status" role="status">
      <div><Icon name="sync" size="sm" /> <b>{status === 'loading' ? 'Завантаження каталогу…' : status === 'ready' ? 'Підключено до SmartNutrition API' : 'Каталог недоступний'}</b>
        <small>{status === 'error' ? error : status === 'ready' ? 'Продукти зберігаються на сервері. Щоденник також підключено до API.' : 'Підключаємося до 127.0.0.1:8000'}</small></div>
      <button className="text-btn" onClick={retry} disabled={status === 'loading' || busy}>Оновити</button>
    </div>
    <div className="toolbar">
      <div className="search"><Icon name="search" /><input aria-label="Пошук продуктів" maxLength={160} value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Пошук за назвою або штрихкодом..." /></div>
      <label className="select-wrap"><Icon name="filter" size="sm" /><select aria-label="Категорія" value={category} onChange={(e) => setCategory(e.target.value as ProductCategory | '')}><option value="">Усі категорії</option>{categories.map(c => <option key={c.code} value={c.code}>{c.label}</option>)}</select></label>
      <Button icon="add" onClick={create} disabled={status !== 'ready' || busy}>Створити продукт</Button>
    </div>
    <div className="catalog-source-filters" aria-label="Фільтри за джерелом значень">
      <span>Джерело значень:</span>
      {(['manual','ocr_reviewed','unknown'] as const).map(source => <label key={source}><input type="checkbox" checked={valueSources.includes(source)} onChange={e => setValueSources(e.target.checked ? [...valueSources,source] : valueSources.filter(v => v !== source))}/>{valueSourceLabel(source)}</label>)}
      <Button variant="ghost" onClick={reset} disabled={!hasFilters}>Скинути фільтри</Button>
    </div>
    <div className="catalog-meta"><div><b>{status !== 'ready' || filtering || filterError ? '—' : filtered.length} продуктів</b><span>Нутрієнти вказані на 100 г</span></div><span className="source-note"><Icon name="info" size="sm" /> Джерело: SmartNutrition API</span></div>
    {status === 'loading' ? <Card><p>Завантажуємо продукти з сервера…</p></Card> : status === 'error' ?
      <EmptyState title="Немає з’єднання із сервером" text="Запустіть FastAPI в окремому терміналі (порт 8000), а потім натисніть «Оновити»." action={retry} actionLabel="Повторити" /> :
      filtering ? <Card><p>Застосовуємо фільтри…</p></Card> : filterError ? <EmptyState title="Не вдалося застосувати фільтри" text={filterError} action={retry} actionLabel="Повторити" /> :
      filtered.length === 0 ? <EmptyState title={hasFilters ? 'Нічого не знайдено' : 'Каталог поки порожній'} text={hasFilters ? 'Спробуйте змінити пошуковий запит або скинути фільтр.' : 'Створіть перший продукт — він збережеться на сервері.'}
        action={hasFilters ? reset : create} actionLabel={hasFilters ? 'Скинути фільтри' : 'Створити продукт'} /> :
      <Card className="table-card"><div className="product-table">
        <div className="table-row table-head"><span>Продукт</span><span>Ккал</span><span>Білки</span><span>Вуглеводи</span><span>Жири</span><span>Джерело значень</span><span /></div>
        {filtered.map(p => <div className="table-row" key={p.id} onClick={() => open(p)}>
          <span className="product-name"><i>{p.name.slice(0, 1)}</i><span><b>{p.name}</b><small>{p.brand ? `${p.brand} · ${p.category}` : p.category}</small>{p.barcode && <small>Штрихкод: {p.barcode}</small>}</span></span>
          <span><b>{p.calories}</b></span><span>{p.protein} г</span><span>{p.carbs} г</span><span>{p.fat} г</span>
          <span><span className="value-source-label">{valueSourceLabel(p.valueSource)}</span></span>
          <span className="row-actions"><button disabled={busy} aria-label={`Редагувати ${p.name}`} className="icon-btn mini" onClick={(e) => { e.stopPropagation(); edit(p); }}><Icon name="edit" size="sm" /></button><button disabled={busy} aria-label={`Видалити ${p.name}`} className="icon-btn mini danger-icon" onClick={(e) => { e.stopPropagation(); remove(p.id); }}><Icon name="delete" size="sm" /></button></span>
        </div>)}
      </div></Card>}
  </div>;
}
