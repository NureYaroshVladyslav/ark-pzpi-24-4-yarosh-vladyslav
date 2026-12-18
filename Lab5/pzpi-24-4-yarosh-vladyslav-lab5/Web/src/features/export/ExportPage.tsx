import {useState} from 'react';
import {Icon} from '../../core/ui/Icon';
import {Card} from '../../core/ui/Card';
import {Button} from '../../core/ui/Button';
import {Field} from '../../core/ui/Field';
import {addDays,todayISO} from '../../core/utils/dates';
import {exportRepository} from '../../data/repositories/exportRepository';

type Range='7'|'30'|'all';
export function ExportPage({notify}:{notify:(s:string)=>void}){
  const [format,setFormat]=useState<'csv'|'json'>('csv');
  const [range,setRange]=useState<Range>('30');
  const [end,setEnd]=useState(todayISO());
  const [busy,setBusy]=useState(false);
  const [error,setError]=useState('');
  const start=range==='all'?null:addDays(end,range==='7'?-6:-29);
  async function download(){
    setError('');setBusy(true);
    try{await exportRepository.download(format,start,range==='all'?null:end);notify(`Файл ${format.toUpperCase()} отримано через SmartNutrition API`);}
    catch(err){setError(err instanceof Error?err.message:'Не вдалося завантажити файл');}
    finally{setBusy(false);}
  }
  return <div className="export-layout">
    <Card className="export-card"><div className="export-icon"><Icon name="export" size="lg"/></div><h2>Експорт даних</h2>
      <p>Завантажуйте дані безпосередньо із SmartNutrition API. Дані зберігаються на сервері, а не в браузері.</p>
      {error&&<div className="error-box" role="alert"><Icon name="warning" size="sm"/>{error}</div>}
      <div className="option-group"><span>Формат файлу</span><div className="format-options"><button className={format==='csv'?'active':''} onClick={()=>setFormat('csv')}><b>CSV</b><span>Записи щоденника для Excel</span></button><button className={format==='json'?'active':''} onClick={()=>setFormat('json')}><b>JSON</b><span>Записи + поточний каталог</span></button></div></div>
      <Field label="Період записів"><select value={range} onChange={e=>setRange(e.target.value as Range)}><option value="7">Останні 7 днів до обраної дати</option><option value="30">Останні 30 днів до обраної дати</option><option value="all">Увесь час</option></select></Field>
      {range!=='all'&&<Field label="Кінцева дата"><input type="date" value={end} onChange={e=>setEnd(e.target.value)}/></Field>}
      <p className="export-period">{range==='all'?'Усі записи щоденника':`З ${start} до ${end}`}</p>
      <Button icon="export" disabled={busy||(range!=='all'&&!end)} onClick={()=>{void download();}}>{busy?'Готуємо файл…':`Завантажити ${format.toUpperCase()}`}</Button>
    </Card>
    <Card className="what-export"><h3>Що буде експортовано</h3>{[
      'Дати та прийоми їжі','Продукт і маса порції','Калорії, білки, вуглеводи, жири','Дані з SmartNutrition API',
      ...(format==='json'?['Поточний каталог продуктів (без фільтра за датою)']:[]),
    ].map(s=><div key={s}><span className="check-circle"><Icon name="check" size="sm"/></span>{s}</div>)}
    <p><Icon name="info" size="sm"/> Порожній період експортується як CSV із заголовками або JSON із порожнім масивом entries. Файли створюються на сервері.</p></Card>
  </div>;
}
