import { useEffect, useState } from 'react';
import type { CSSProperties } from 'react';
import type { Nutrients } from '../../core/types/common';
import { addDays, formatDate } from '../../core/utils/dates';
import { analyticsRepository, type DailySummary, type HistorySummary } from '../../data/repositories/analyticsRepository';
import { Card } from '../../core/ui/Card';
import { Icon } from '../../core/ui/Icon';
import { Macro } from './components/Macro';
import { Metric } from './components/Metric';

type Props = {
  goals: Nutrients;
  date: string;
  setDate: (date: string) => void;
  revision: number;
  goDiary: () => void;
};

export function OverviewPage({ goals, date, setDate, revision, goDiary }: Props) {
  const [day, setDay] = useState<DailySummary | null>(null);
  const [week, setWeek] = useState<HistorySummary | null>(null);
  const [status, setStatus] = useState<'loading' | 'ready' | 'error'>('loading');
  const [error, setError] = useState('');
  const [reload, setReload] = useState(0);
  const startDate = addDays(date, -6);

  useEffect(() => {
    let cancelled = false;
    setStatus('loading');
    setError('');
    setDay(null);
    setWeek(null);
    Promise.all([
      analyticsRepository.dailyRemote(date),
      analyticsRepository.historyRemote(startDate, date),
    ]).then(([daily, history]) => {
      if (cancelled) return;
      setDay(daily);
      setWeek(history);
      setStatus('ready');
    }).catch((e: unknown) => {
      if (cancelled) return;
      setStatus('error');
      setError(e instanceof Error ? e.message : 'Не вдалося отримати підсумки з API');
    });
    return () => { cancelled = true; };
  }, [date, startDate, revision, reload]);

  const totals = day?.totals;
  const weekDays = week?.days ?? [];
  const peak7 = Math.max(1, ...weekDays.map(d => d.totals.calories));
  const average7 = week ? Math.round(week.totals.calories / 7) : 0;
  const percent = totals && goals.calories > 0
    ? Math.min(totals.calories / goals.calories * 100, 100)
    : 0;

  return <div className="page-stack">
    <div className="welcome">
      <div><h2>Вітаємо у SmartNutrition</h2><p>Підсумки за вибраний день та історія з SmartNutrition API.</p></div>
      <span className="date-chip"><Icon name="calendar" size="sm" /> {formatDate(date)}</span>
    </div>
    <div className="analytics-toolbar">
      <div className="analytics-date-controls">
        <button className="round-btn" onClick={() => setDate(addDays(date, -1))} aria-label="Попередній день"><Icon name="back" size="sm" /></button>
        <label htmlFor="overview-date">Дата огляду</label>
        <input id="overview-date" type="date" value={date} onChange={e => { if (e.target.value) setDate(e.target.value); }} />
        <button className="round-btn" onClick={() => setDate(addDays(date, 1))} aria-label="Наступний день"><Icon name="chevron" size="sm" /></button>
      </div>
      <button className="text-btn" onClick={() => setReload(v => v + 1)} disabled={status === 'loading'}>Оновити з API</button>
    </div>
    {status === 'loading' && <div className="catalog-status" role="status">Завантаження підсумків із SmartNutrition API…</div>}
    {status === 'error' && <div className="catalog-status analytics-error" role="alert"><div><b>Підсумки тимчасово недоступні</b><small>{error}</small></div><button className="text-btn" onClick={() => setReload(v => v + 1)}>Спробувати знову</button></div>}
    {status === 'ready' && totals && week && <>
      <div className="catalog-status" role="status"><div><b>Показники отримано з FastAPI</b><small>За {formatDate(date)}: {day?.entry_count ?? 0} записів у {day?.meal_count ?? 0} прийомах їжі</small></div><span className="success-chip">API</span></div>
      <div className="overview-grid">
        <Card className="calorie-card">
          <div className="card-title"><div><span className="eyebrow">Записи за день</span><h3>Калорії</h3></div><span className="success-chip">SmartNutrition API</span></div>
          <div className="calorie-layout">
            <div className="cal-ring" style={{ '--progress': `${percent}%` } as CSSProperties}>
              <div><strong>{Math.round(totals.calories)}</strong><span>ккал записано</span></div>
            </div>
            <div className="cal-stats">
              <div><span>За вибрану дату</span><b>{Math.round(totals.calories)} ккал</b></div>
              <div><span>Орієнтир (налаштування)</span><b>{goals.calories} ккал</b></div>
              <div><span>Активність</span><b>Не підключено</b></div>
            </div>
          </div>
        </Card>
        <Card className="macro-card">
          <div className="card-title"><div><span className="eyebrow">Записи за день</span><h3>Макронутрієнти</h3></div><button className="text-btn" onClick={goDiary}>Щоденник <Icon name="chevron" size="sm" /></button></div>
          <Macro label="Білки" value={totals.protein} goal={goals.protein} color="purple" />
          <Macro label="Вуглеводи" value={totals.carbs} goal={goals.carbs} color="orange" />
          <Macro label="Жири" value={totals.fat} goal={goals.fat} color="blue" />
        </Card>
      </div>
      <div className="metric-grid">
        <Metric icon="target" label="Середнє за 7 днів" value={`${average7} ккал`} note="На календарний день" trend="API" />
        <Metric icon="monitoring" label="Днів із записами" value={`${week.active_days} із 7`} note="До вибраної дати включно" trend="API" />
        <Metric icon="food" label="Прийомів за дату" value={`${day?.meal_count ?? 0} з 4`} note={`${day?.entry_count ?? 0} записів за день`} trend="API" />
      </div>
      <Card>
        <div className="card-title"><div><span className="eyebrow">{formatDate(startDate)} — {formatDate(date)}</span><h3>Історія за 7 днів</h3></div><span className="success-chip">API</span></div>
        <div className="bar-chart">{weekDays.map(({date: dayDate, totals: nutrientValues}) => <div className="bar-col" key={dayDate}><div className="bar-wrap"><span title={`${formatDate(dayDate)}: ${nutrientValues.calories} ккал`} style={{ height: `${nutrientValues.calories / peak7 * 100}%` }} /></div><small>{formatDate(dayDate, {weekday: 'short'})}</small></div>)}</div>
        {week.entry_count === 0 && <p className="muted">За ці 7 днів записів поки немає.</p>}
      </Card>
    </>}
  </div>;
}
