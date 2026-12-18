import {useState} from 'react';
import type {Product} from '../../core/types/common';
import {valueSourceLabel} from '../../core/utils/productProvenance';
import {Modal} from '../../core/ui/Modal';
import {Field} from '../../core/ui/Field';
import {Button} from '../../core/ui/Button';
import {Icon} from '../../core/ui/Icon';
export function ProductDetail({ product, onClose, onAdd }: { product: Product; onClose: () => void; onAdd: (g: number) => void }) {
  const [grams, setGrams] = useState(150);
  const ratio = grams / 100;
  return <Modal title="Картка продукту" onClose={onClose}>
    <div className="detail-hero"><div className="detail-icon">{product.name.slice(0, 1)}</div><div><span className="eyebrow">{product.category}</span><h3>{product.name}</h3><p><Icon name="info" size="sm" /> {product.source}</p><p className="value-source-label">Джерело значень: {valueSourceLabel(product.valueSource)}</p></div></div>
    <div className="portion-control"><Field label="Маса порції, г"><input type="number" min="1" max="2000" value={grams} onChange={e => setGrams(Math.max(1, +e.target.value))} /></Field><div className="quick-grams">{[50, 100, 150, 200].map(g => <button className={grams === g ? "active" : ""} onClick={() => setGrams(g)} key={g}>{g} г</button>)}</div></div>
    <div className="nutrient-grid">
      <div className="primary-nutrient"><span>Калорії</span><b>{Math.round(product.calories * ratio)}</b><small>ккал</small></div>
      {[["Білки", product.protein], ["Вуглеводи", product.carbs], ["Жири", product.fat], ["Клітковина", product.fiber]].map(([l, v]) => <div key={l as string}><span>{l}</span><b>{+(Number(v) * ratio).toFixed(1)} г</b></div>)}
    </div>
    <p className="simulation-note"><Icon name="info" size="sm" /> Продукт отримано з API. Розрахунок порції виконується локально; запис до щоденника зберігається через FastAPI.</p>
    <div className="modal-actions"><Button variant="ghost" onClick={onClose}>Закрити</Button><Button icon="add" onClick={() => onAdd(grams)}>Додати до перекусу</Button></div>
  </Modal>;
}
