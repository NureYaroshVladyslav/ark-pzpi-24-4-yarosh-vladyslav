import type {Page} from '../../core/types/common';
import {navigation} from '../navigation';
import {formatDate} from '../../core/utils/dates';
import {Icon} from '../../core/ui/Icon';
import {Button} from '../../core/ui/Button';
export function Topbar({page,date,dark,setDark,openMobile,addEntry}:{page:Page;date:string;dark:boolean;setDark:(v:boolean)=>void;openMobile:()=>void;addEntry:()=>void}){
const currentTitle=navigation.find(n=>n.id===page)?.label;
return <header className="topbar"><div className="title-row"><button className="icon-btn menu-btn" onClick={openMobile} aria-label="Відкрити меню"><Icon name="menu"/></button><div><span className="eyebrow">{formatDate(date,{weekday:'long',day:'numeric',month:'long'})}</span><h1>{currentTitle}</h1></div></div><div className="top-actions"><button className="icon-btn" onClick={()=>setDark(!dark)} aria-label="Змінити тему"><Icon name={dark?'light_mode':'theme'}/></button><Button icon="add" onClick={addEntry}>Додати прийом</Button></div></header>;
}
