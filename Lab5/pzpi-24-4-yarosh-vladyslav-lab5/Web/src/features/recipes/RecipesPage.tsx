import {useEffect,useState} from 'react';
import type {Product} from '../../core/types/common';
import {Icon} from '../../core/ui/Icon';
import {Card} from '../../core/ui/Card';
import {Button} from '../../core/ui/Button';
import {EmptyState} from '../../core/ui/EmptyState';
import {recipeRepository} from '../../data/repositories/recipeRepository';
import type {Recipe,RecipeInput} from './recipes.types';
import {RecipeForm} from './RecipeForm';

export function RecipesPage({products,onAdd,notify}:{
  products:Product[];onAdd:(recipe:Recipe,meal:string)=>Promise<void>;notify:(message:string)=>void;
}) {
  const [recipes,setRecipes]=useState<Recipe[]>([]);
  const [status,setStatus]=useState<'loading'|'ready'|'error'>('loading');
  const [error,setError]=useState('');
  const [query,setQuery]=useState('');
  const [editing,setEditing]=useState<Recipe|'new'|null>(null);
  const [meal,setMeal]=useState('Обід');
  const [busyId,setBusyId]=useState<string|null>(null);
  const [refresh,setRefresh]=useState(0);
  useEffect(()=>{
    let active=true;
    setStatus('loading');setError('');
    recipeRepository.listRemote().then(data=>{if(active){setRecipes(data);setStatus('ready');}})
      .catch(err=>{if(active){setStatus('error');setError(err instanceof Error?err.message:'Помилка завантаження');}});
    return ()=>{active=false;};
  },[refresh]);
  async function save(input:RecipeInput,id?:string){
    const result=id?await recipeRepository.updateRemote(id,input):await recipeRepository.createRemote(input);
    setRecipes(old=>id?old.map(r=>r.id===id?result:r):[...old,result]);
    setEditing(null);
    notify(id?'Рецепт оновлено':'Рецепт збережено');
  }
  async function remove(recipe:Recipe){
    if(!window.confirm(`Видалити рецепт «${recipe.name}»? Записи щоденника залишаться.`))return;
    setBusyId(recipe.id);
    try{await recipeRepository.deleteRemote(recipe.id);setRecipes(old=>old.filter(r=>r.id!==recipe.id));notify('Рецепт видалено');}
    catch(err){notify(err instanceof Error?err.message:'Не вдалося видалити рецепт');}
    finally{setBusyId(null);}
  }
  async function add(recipe:Recipe){
    setBusyId(recipe.id);
    try {await onAdd(recipe,meal);}catch(err){notify(err instanceof Error?err.message:'Не вдалося додати рецепт до щоденника');}
    finally{setBusyId(null);}
  }
  const filtered=recipes.filter(r=>`${r.name} ${r.description} ${r.ingredients.map(i=>i.name).join(' ')}`.toLocaleLowerCase().includes(query.toLocaleLowerCase()));
  return <div className="page-stack">
    <div className="catalog-status"><div><b>{status==='loading'?'Завантаження рецептів…':status==='error'?'Помилка підключення':'Рецепти підключено до SmartNutrition API'}</b><small>{error||'Рецепти та їх склад зберігаються на сервері. Розрахунок на 1 порцію виконує FastAPI.'}</small></div><button className="text-btn" onClick={()=>setRefresh(v=>v+1)}>Оновити</button></div>
    <div className="toolbar"><div className="search"><Icon name="search"/><input placeholder="Пошук рецептів та інгредієнтів..." value={query} onChange={e=>setQuery(e.target.value)}/></div>
      <Button icon="add" disabled={status!=='ready'||!products.length} onClick={()=>setEditing('new')}>Новий рецепт</Button></div>
    {status==='ready'&&<div className="recipe-preferences"><span>Додавати у прийом їжі:</span><select aria-label="Прийом їжі для рецепта" value={meal} onChange={e=>setMeal(e.target.value)}>{['Сніданок','Обід','Вечеря','Перекус'].map(m=><option key={m}>{m}</option>)}</select></div>}
    {status==='error'&&<div className="error-box" role="alert">{error} <button className="text-btn" onClick={()=>setRefresh(v=>v+1)}>Повторити</button></div>}
    {status==='ready'&&filtered.length===0&&<EmptyState title={query?'Рецептів не знайдено':'Рецептів поки немає'} text={query?'Спробуйте інший запит.':'Створіть власний рецепт із продуктів каталогу. Дані будуть збережені на сервері.'} action={query?()=>setQuery(''):products.length?()=>setEditing('new'):()=>notify('Спочатку додайте продукт у каталог')} actionLabel={query?'Очистити пошук':'Створити рецепт'}/>}
    <div className="recipe-grid">{filtered.map((r,i)=><Card className="recipe-card" key={r.id}>
      <div className={`recipe-cover cover-${(i%3)+1}`}><span>{r.prep_minutes} хв</span><Icon name="food" size="lg"/></div>
      <div className="recipe-body"><span className="eyebrow">{r.servings} порц. · SmartNutrition API</span><h3>{r.name}</h3><p>{r.description||r.ingredients.map(x=>x.name).join(', ')}</p>
        <div className="recipe-ingredient-list">{r.ingredients.map((x,index)=><span key={index}>{x.name} — {x.grams} г</span>)}</div>
        <div className="recipe-values"><div><b>{r.calories}</b><span>ккал</span></div><div><b>{r.protein} г</b><span>білки</span></div><div><b>{r.carbs} г</b><span>вуглеводи</span></div><div><b>{r.fat} г</b><span>жири</span></div></div>
        <div className="recipe-foot"><span>{r.grams} г · 1 порція</span><Button variant="secondary" icon="add" disabled={busyId!==null} onClick={()=>{void add(r);}}>{busyId===r.id?'Додаємо…':'До щоденника'}</Button></div>
        <div className="recipe-actions"><button className="text-btn" disabled={busyId!==null} onClick={()=>setEditing(r)}><Icon name="edit" size="sm"/> Редагувати</button><button className="text-btn" disabled={busyId!==null} onClick={()=>{void remove(r);}}><Icon name="delete" size="sm"/> Видалити</button></div>
      </div>
    </Card>)}</div>
    {editing&&<RecipeForm products={products} recipe={editing==='new'?undefined:editing} onSave={save} onClose={()=>setEditing(null)}/>}
  </div>;
}
