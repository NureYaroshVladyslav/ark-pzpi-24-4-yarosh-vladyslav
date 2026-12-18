import { useEffect, useState } from 'react';
import type { Nutrients } from '../../core/types/common';
import { addDays, formatDate } from '../../core/utils/dates';
import { analyticsRepository, type HistorySummary } from '../../data/repositories/analyticsRepository';
import { Card } from '../../core/ui/Card';
import { Metric } from '../overview/components/Metric';
import { Macro } from '../overview/components/Macro';
import { Icon } from '../../core/ui/Icon';
import { MeasurementArchive } from './MeasurementArchive';

type HistoryProps = {
  date: string;
  setDate: (day: string) => void;
  revision: number;
  goals: Nutrients;
};

export function HistoryPage(props: HistoryProps) {
  const [tab, setTab] = useState<'diary' | 'measurements'>('diary');
  return <div className="page-stack">
    <div className="sn-history-tabs" role="group" aria-label="Розділи історії">
      <button type="button" aria-pressed={tab === 'diary'} onClick={() => setTab('diary')}><Icon name="history"/>Щоденник</button>
      <button type="button" aria-pressed={tab === 'measurements'} onClick={() => setTab('measurements')}><Icon name="scale"/>Зважування</button>
    </div>
    <div hidden={tab !== 'diary'}><DiaryHistory {...props}/></div>
    {tab === 'measurements' && <MeasurementArchive/>}
  </div>;
}

function DiaryHistory({ date, setDate, revision, goals }: HistoryProps) {
  const [period, setPeriod] = useState<'7 днів' | '30 днів' | '3 місяці'>('7 днів');
  const [loadedHistory, setHistory] = useState<HistorySummary | null>(null);
  const [status, setStatus] = useState<'loading' | 'ready' | 'error'>('loading');
  const [error, setError] = useState('');
  const [reload, setReload] = useState(0);
  const days = period === '7 днів' ? 7 : period === '30 днів' ? 30 : 90;
  const start = addDays(date, -(days - 1));
  // A period/date change renders before useEffect clears the previous API result.
  // Never display or group a response from a different date range.
  const history = loadedHistory?.start_date === start && loadedHistory.end_date === date
    ? loadedHistory
    : null;

  useEffect(() => {
    let cancelled = false;
    setStatus('loading');
    setHistory(null);
    setError('');
    analyticsRepository.historyRemote(start, date).then(result => {
      if (cancelled) return;
      setHistory(result);
      setStatus('ready');
    }).catch((e: unknown) => {
      if (cancelled) return;
      setError(e instanceof Error ? e.message : 'Помилка завантаження історії');
      setStatus('error');
    });
    return () => { cancelled = true; };
  }, [start, date, revision, reload]);

  const average = history ? {
    calories: Math.round(history.totals.calories / days),
    protein: history.totals.protein / days,
    carbs: history.totals.carbs / days,
    fat: history.totals.fat / days,
  } : { calories: 0, protein: 0, carbs: 0, fat: 0 };
  const step = days === 7 ? 1 : days === 30 ? 3 : 7;
  const buckets = history ? Array.from({ length: Math.ceil(history.days.length / step) }, (_, i) => {
    const group = history.days.slice(i * step, (i + 1) * step);
    const total = group.reduce((sum, d) => sum + d.totals.calories, 0);
    return { from: group[0].date, calories: total / group.length, count: group.length };
  }) : [];
  const peak = Math.max(1, ...buckets.map(b => b.calories));
  const heatDays = history?.days.slice(-Math.min(28, days)) ?? [];

  return <div className="page-stack">
    <div className="analytics-toolbar">
      <div className="segmented">{(['7 днів', '30 днів', '3 місяці'] as const).map(p => <button className={period === p ? 'active' : ''} onClick={() => setPeriod(p)} key={p}>{p}</button>)}</div>
      <div className="analytics-date-controls"><label htmlFor="history-end-date">До дати</label><input id="history-end-date" type="date" value={date} onChange={e => { if (e.target.value) setDate(e.target.value); }} /></div>
    </div>
    <div className="catalog-status" role="status"><div><b>Історія з SmartNutrition API</b><small>Період: {formatDate(start)} — {formatDate(date)}. Підсумки включають дні без записів.</small></div><button className="text-btn" onClick={() => setReload(v => v + 1)} disabled={status === 'loading'}>Оновити</button></div>
    {(status === 'loading' || (status === 'ready' && !history)) && <div className="catalog-status" role="status">Завантаження історії з API…</div>}
    {status === 'error' && <div className="catalog-status analytics-error" role="alert"><div><b>Історія тимчасово недоступна</b><small>{error}</small></div><button className="text-btn" onClick={() => setReload(v => v + 1)}>Спробувати знову</button></div>}
    {status === 'ready' && history && <>
      <div className="metric-grid">
        <Metric icon="monitoring" label="Середнє за період" value={`${average.calories} ккал`} note={`${days} календарних днів`} trend="API" />
        <Metric icon="target" label="Днів із записами" value={`${history.active_days} із ${days}`} note="Дані з сервера" trend="API" />
        <Metric icon="food" label="Записів за період" value={String(history.entry_count)} note="Усі прийоми їжі" trend="API" />
      </div>
      <Card>
        <div className="card-title"><div><span className="eyebrow">{period} до {formatDate(date)}</span><h3>Калорійність за період</h3></div><span className="success-chip">SmartNutrition API</span></div>
        <div className="history-chart"><div className="y-axis"><span>{Math.round(peak)}</span><span>{Math.round(peak * .75)}</span><span>{Math.round(peak * .5)}</span><span>{Math.round(peak * .25)}</span><span>0</span></div>
          <div className="plot">{buckets.map((b, i) => <div className="history-bar" key={b.from}><i style={{height: `${b.calories / peak * 100}%`}} title={`${formatDate(b.from)}: середнє ${Math.round(b.calories)} ккал/день (${b.count} дн.)`} /><span>{(days === 7 || i % 2 === 0) ? formatDate(b.from, {day: 'numeric', month: 'short'}) : ''}</span></div>)}</div>
        </div>
        {history.entry_count === 0 && <p className="muted">У вибраному періоді ще немає записів.</p>}
        <p className="muted">Для періодів 30 і 90 днів кожен стовпчик показує середнє значення за групу днів.</p>
      </Card>
      <div className="overview-grid">
        <Card><div className="card-title"><h3>Середні макронутрієнти за день</h3></div>
          <Macro label="Білки" value={average.protein} goal={goals.protein} color="purple" />
          <Macro label="Вуглеводи" value={average.carbs} goal={goals.carbs} color="orange" />
          <Macro label="Жири" value={average.fat} goal={goals.fat} color="blue" />
        </Card>
        <Card><div className="card-title"><h3>Дні із записами (останні {heatDays.length} днів періоду)</h3></div>
          <div className="streak-grid">{heatDays.map(day => <i key={day.date} title={`${formatDate(day.date)}: ${day.entry_count} записів`} className={day.entry_count > 0 ? 'filled' : ''} />)}</div>
          <p className="muted">Позначені дні, коли були записи. Дані отримано із серверної історії.</p>
        </Card>
      </div>
    </>}
  </div>;
}
