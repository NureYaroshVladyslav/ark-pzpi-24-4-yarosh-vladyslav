import type {Entry,Product} from '../../core/types/common';
import {addDays,todayISO} from '../../core/utils/dates';
export function selectRange(entries:Entry[],range:string):Entry[]{
 const minDate = range==='Останні 7 днів'?addDays(todayISO(),-6):range==='Останні 30 днів'?addDays(todayISO(),-29):null;
 return minDate? entries.filter(e=>e.date>=minDate):entries;
}
function quoted(value: string|number): string {
 const text = String(value);
 // A quoted leading apostrophe prevents formula interpretation in spreadsheets.
 const safe = /^[=+@\t\r]/.test(text) ? "'"+text : text;
 return '"'+safe.replace(/"/g,'""')+'"';
}
export function makeExport(format:'csv'|'json',entries:Entry[],products:Product[]):string {
 if(format==='json')return JSON.stringify({exportedAt:new Date().toISOString(),source:"SmartNutrition API",entries,products},null,2);
 const csv=['date,meal,product,grams,calories,protein,carbs,fat',...entries.map(e=>[e.date,e.meal,e.name,e.grams,e.calories,e.protein,e.carbs,e.fat].map(quoted).join(','))].join('\r\n');
 return '\ufeff'+csv;
}
