import { useEffect, useRef, useState } from 'react';
import { Card } from '../../core/ui/Card';
import { Button } from '../../core/ui/Button';
import { Icon } from '../../core/ui/Icon';
import { sessionVersion } from '../../core/api/httpClient';
import { ARCHIVE_PAGE_SIZE, archiveSourceLabel, filterArchiveRows, measurementArchiveRepository, mergeArchiveRows, type ArchiveFilter, type ArchiveMeasurement } from '../../data/repositories/measurementArchiveRepository';
import './measurementArchive.css';

type ArchiveState = { rows: ArchiveMeasurement[]; offset: number; hasMore: boolean; loaded: boolean };
const initial: ArchiveState = { rows: [], offset: 0, hasMore: false, loaded: false };
const filters: { value: ArchiveFilter; label: string }[] = [
  { value: 'all', label: 'Усі' }, { value: 'esp32', label: 'ESP32' }, { value: 'simulation', label: 'Симуляції' },
];
const mass = (value: number) => value.toLocaleString('uk-UA', { maximumFractionDigits: 3 });
const date = (value: string) => new Date(value).toLocaleString('uk-UA', { dateStyle: 'medium', timeStyle: 'short' });

export function MeasurementArchive() {
  const [archive, setArchive] = useState<ArchiveState>(initial);
  const [filter, setFilter] = useState<ArchiveFilter>('all');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const request = useRef(0);
  const busy = useRef(false);

  async function load(reset: boolean, offset = 0) {
    if (busy.current) return;
    busy.current = true;
    const ticket = ++request.current;
    const version = sessionVersion();
    const valid = () => request.current === ticket && sessionVersion() === version;
    setLoading(true);
    setError('');
    if (reset) setArchive(initial);
    try {
      const rows = await measurementArchiveRepository.list(offset);
      if (!valid()) return;
      setArchive(old => ({ rows: reset ? rows : mergeArchiveRows(old.rows, rows), offset: offset + rows.length, hasMore: rows.length === ARCHIVE_PAGE_SIZE, loaded: true }));
    } catch (e) {
      if (valid()) setError(e instanceof Error ? e.message : 'Не вдалося завантажити зважування.');
    } finally {
      if (valid()) { busy.current = false; setLoading(false); }
    }
  }
  useEffect(() => {
    void load(true);
    return () => { request.current++; busy.current = false; };
  }, []);

  const visible = filterArchiveRows(archive.rows, filter);
  const stats = [
    { icon: 'layers', label: 'Усі записи', count: archive.rows.length },
    { icon: 'scale', label: 'ESP32', count: filterArchiveRows(archive.rows, 'esp32').length },
    { icon: 'memory', label: 'Симуляції', count: filterArchiveRows(archive.rows, 'simulation').length },
  ];
  return <div className="page-stack sn-archive">
    <div className="catalog-status" role="status">
      <div><b>Архів зважувань</b><small>Вимірювання зі SmartNutrition API · журнал вашого облікового запису</small></div>
      <Button variant="secondary" icon="sync" onClick={() => void load(true)} disabled={loading}>Оновити</Button>
    </div>
    {archive.loaded && <>
      <div className="metric-grid">
        {stats.map(stat => <Card key={stat.label} className="metric-card sn-archive-stat"><div className="metric-icon"><Icon name={stat.icon}/></div><div><span>{stat.label}</span><strong>{stat.count}</strong><small>Завантажено</small></div></Card>)}
      </div>
      <div className="analytics-toolbar">
        <div className="segmented sn-archive-filters" role="group" aria-label="Джерело зважування">
          {filters.map(f => <button type="button" key={f.value} aria-pressed={filter === f.value} className={filter === f.value ? 'active' : ''} onClick={() => setFilter(f.value)}>{f.label}</button>)}
        </div>
        <span className="sn-archive-muted">Показано {visible.length} із {archive.rows.length} завантажених</span>
      </div>
      <Card>
        <div className="card-title"><h3>Журнал вимірювань</h3><span className="sn-archive-muted">Спочатку нові</span></div>
        {visible.length === 0 && <p className="sn-archive-muted">{archive.rows.length === 0 ? 'Збережених зважувань поки немає.' : 'Серед завантажених немає записів за цим фільтром.'}</p>}
        <ul className="sn-archive-list">
          {visible.map(row => <li key={row.id} className="sn-archive-row">
            <div className="metric-icon"><Icon name={row.source === 'simulation' ? 'memory' : 'scale'}/></div>
            <div className="sn-archive-details">
              <strong>{mass(row.mass_grams)} г</strong>
              <span className={row.source === 'esp32' ? 'sn-archive-esp' : 'sn-archive-muted'}>{archiveSourceLabel(row)}</span>
              <span className="sn-archive-muted">{row.device_id}</span>
            </div>
            <time className="sn-archive-muted sn-archive-time" dateTime={row.created_at}>{date(row.created_at)}</time>
          </li>)}
        </ul>
        {archive.hasMore && <div className="sn-archive-more"><Button variant="ghost" disabled={loading} onClick={() => void load(false, archive.offset)}>{loading ? 'Завантаження…' : 'Завантажити ще'}</Button><span className="sn-archive-muted">Фільтри й лічильники враховують завантажені записи.</span></div>}
      </Card>
    </>}
    {loading && <div className="catalog-status" role="status">Завантаження зважувань з API…</div>}
    {error && <div className="catalog-status analytics-error" role="alert"><div><b>Не вдалося завантажити зважування</b><small>{error}</small></div><Button variant="ghost" onClick={() => void load(!archive.loaded, archive.offset)}>Спробувати знову</Button></div>}
    <div className="sn-archive-note"><Icon name="info" size="sm"/><span>Симуляції зберігаються окремо від щоденника. Джерело ESP32 заявлене пристроєм або клієнтом API; архів не підтверджує фізичне зважування. Маса в журналі доступна лише для перегляду.</span></div>
  </div>;
}
