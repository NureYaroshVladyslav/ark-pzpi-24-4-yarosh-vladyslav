import type {Entry,Nutrients,Product} from '../../core/types/common';
import {addDays,todayISO,weekDates} from '../../core/utils/dates';
import {Card} from '../../core/ui/Card';
import {Icon} from '../../core/ui/Icon';
import {EmptyState} from '../../core/ui/EmptyState';
function measurementSourceLabel(entry: Entry): string {
  if (entry.measurementSource === 'esp32') {
    return 'Джерело маси: ESP32';
  }
  if (entry.measurementSource === 'simulation') {
    return 'Джерело маси: симуляція';
  }
  if (entry.measurementId === null && entry.measurementSource === null) {
    return 'Джерело маси: ручне введення';
  }
  return 'Джерело маси: невідоме';
}

export function DiaryPage({ entries, date, setDate, add, edit, remove, totals, goals, status, error, retry, busy }: {
  entries: Entry[]; products: Product[]; date: string; setDate: (s: string) => void;
  add: (s: string) => void; edit: (e: Entry) => void; remove: (n: number | string) => void; totals: Nutrients; goals: Nutrients;
  status: 'loading' | 'ready' | 'error'; error: string; retry: () => void; busy: boolean;
}) {
  const meals = ["Сніданок", "Обід", "Вечеря", "Перекус"];
  const dates = weekDates(date);
  return <div className="page-stack">
    <div className="catalog-status" role="status"><div><Icon name="sync" size="sm" /> <b>{status === 'loading' ? 'Завантаження щоденника…' : status === 'error' ? 'Немає з’єднання з API' : 'Щоденник підключено до SmartNutrition API'}</b><small>{status === 'error' ? error : 'Записи зберігаються на сервері'}</small></div><button className="text-btn" onClick={retry} disabled={busy || status === 'loading'}>Оновити</button></div>
    <div className="calendar-strip">
      <button className="round-btn" onClick={()=>setDate(addDays(date,-7))} aria-label="Попередній тиждень"><Icon name="back" /></button>
      <div className="dates">{dates.map(({weekday, num, iso}) => <button key={iso} className={date === iso ? "selected" : ""} onClick={() => setDate(iso)}><span>{weekday}</span><b>{num}</b>{iso === todayISO() && <i />}</button>)}</div>
      <button className="round-btn" onClick={()=>setDate(addDays(date,7))} aria-label="Наступний тиждень"><Icon name="chevron" /></button>
    </div>
    <Card className="day-summary">
      <div><span>Калорії</span><b>{Math.round(totals.calories)} <small>/ {goals.calories} ккал</small></b></div>
      <div><span>Білки</span><b>{Math.round(totals.protein)} <small>/ {goals.protein} г</small></b></div>
      <div><span>Вуглеводи</span><b>{Math.round(totals.carbs)} <small>/ {goals.carbs} г</small></b></div>
      <div><span>Жири</span><b>{Math.round(totals.fat)} <small>/ {goals.fat} г</small></b></div>
    </Card>
    {status === 'ready' && entries.length === 0 && <EmptyState title="На цю дату записів немає" text="Додайте перший прийом їжі, щоб почати відстеження." action={() => add("Сніданок")} />}
    <div className="meal-grid">{meals.map((meal) => {
      const items = entries.filter((e) => e.meal === meal);
      const kcal = items.reduce((s, e) => s + e.calories, 0);
      return <Card className="meal-card" key={meal}>
        <div className="meal-head"><div><div className="meal-icon"><Icon name="food" /></div><div><h3>{meal}</h3><span>{Math.round(kcal)} ккал · {items.length} {items.length === 1 ? "продукт" : "продукти"}</span></div></div><button className="icon-btn soft" onClick={() => add(meal)}><Icon name="add" /></button></div>
        <div className="meal-list">{items.map((item) => <div className="food-row" key={item.id}>
          <div className="food-avatar">{item.name.slice(0, 1)}</div><div className="food-info"><b>{item.name}</b><span>{item.grams} г · Б {item.protein} · В {item.carbs} · Ж {item.fat}</span><span style={{ whiteSpace: 'normal', overflowWrap: 'anywhere' }}>{measurementSourceLabel(item)}</span></div><strong>{item.calories} ккал</strong>
          <button className="icon-btn mini" disabled={busy} onClick={() => edit(item)}><Icon name="edit" size="sm" /></button>
          <button className="icon-btn mini danger-icon" disabled={busy} onClick={() => remove(item.id)}><Icon name="delete" size="sm" /></button>
        </div>)}</div>
        {items.length === 0 && <button className="empty-meal" onClick={() => add(meal)}><Icon name="add" size="sm" /> Додати продукт</button>}
      </Card>;
    })}</div>
  </div>;
}
