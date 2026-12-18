import {useState} from 'react';
import type {FormEvent} from 'react';
import type {Product} from '../../core/types/common';
import type {Recipe, RecipeInput, RecipeIngredientInput} from './recipes.types';
import {Modal} from '../../core/ui/Modal';
import {Field} from '../../core/ui/Field';
import {Button} from '../../core/ui/Button';
import {Icon} from '../../core/ui/Icon';

export function RecipeForm({products,recipe,onSave,onClose}:{
  products:Product[];recipe?:Recipe;onSave:(input:RecipeInput,id?:string)=>Promise<void>;onClose:()=>void;
}) {
  const [name,setName]=useState(recipe?.name??'');
  const [description,setDescription]=useState(recipe?.description??'');
  const [minutes,setMinutes]=useState(recipe?.prep_minutes??15);
  const [servings,setServings]=useState(recipe?.servings??1);
  const [ingredients,setIngredients]=useState<RecipeIngredientInput[]>(
    recipe?.ingredients.map(i=>({product_id:i.product_id??'',grams:i.grams}))??
    (products[0]?[{product_id:String(products[0].id),grams:100}]:[]),
  );
  const [busy,setBusy]=useState(false);
  const [error,setError]=useState('');
  const editIngredient=(index:number,patch:Partial<RecipeIngredientInput>)=>{
    setIngredients(items=>items.map((item,i)=>i===index?{...item,...patch}:item));
  };
  const totals=ingredients.reduce((acc,item)=>{
    const p=products.find(p=>String(p.id)===item.product_id);
    if (!p) return acc;
    const factor=Number(item.grams)/100/Math.max(1,servings);
    return {calories:acc.calories+p.calories*factor,protein:acc.protein+p.protein*factor,
      carbs:acc.carbs+p.carbs*factor,fat:acc.fat+p.fat*factor,grams:acc.grams+Number(item.grams)/Math.max(1,servings)};
  },{calories:0,protein:0,carbs:0,fat:0,grams:0});
  async function submit(event:FormEvent){
    event.preventDefault();
    if (!name.trim())return setError('Укажіть назву рецепта.');
    if (!Number.isInteger(minutes)||minutes<1||minutes>1440)return setError('Час: від 1 до 1440 хв.');
    if (!Number.isInteger(servings)||servings<1||servings>30)return setError('Кількість порцій: від 1 до 30.');
    if (ingredients.length<1||ingredients.length>20) return setError('Додайте від 1 до 20 інгредієнтів.');
    if (ingredients.some(i=>!products.some(p=>String(p.id)===i.product_id)||!Number.isFinite(i.grams)||i.grams<=0||i.grams>10000))return setError('Виберіть наявні продукти та вкажіть додатну масу до 10000 г.');
    if (new Set(ingredients.map(i=>i.product_id)).size!==ingredients.length) return setError('Повторні продукти об’єднайте в один інгредієнт.');
    setBusy(true);setError('');
    try {await onSave({name:name.trim(),description,prep_minutes:minutes,servings,ingredients},recipe?.id);}
    catch(err){setError(err instanceof Error?err.message:'Не вдалося зберегти рецепт.');}
    finally{setBusy(false);}
  }
  return <Modal title={recipe?'Редагувати рецепт':'Створити рецепт'} onClose={onClose}>
    <form className="form" onSubmit={submit}>
      {error&&<div className="error-box" role="alert"><Icon name="warning" size="sm"/>{error}</div>}
      <Field label="Назва рецепта"><input maxLength={160} value={name} onChange={e=>setName(e.target.value)} required/></Field>
      <Field label="Опис / спосіб приготування"><textarea rows={3} maxLength={1000} value={description} onChange={e=>setDescription(e.target.value)} placeholder="Опишіть рецепт та приготування"/></Field>
      <div className="form-grid">
        <Field label="Час, хв"><input type="number" min={1} max={1440} value={minutes} onChange={e=>setMinutes(Number(e.target.value))}/></Field>
        <Field label="Кількість порцій"><input type="number" min={1} max={30} value={servings} onChange={e=>setServings(Number(e.target.value))}/></Field>
      </div>
      <div className="recipe-ingredients-head"><b>Інгредієнти з каталогу</b><Button variant="secondary" icon="add" disabled={ingredients.length>=20||!products.length} onClick={()=>setIngredients(items=>[...items,{product_id:String(products.find(p=>!items.some(i=>i.product_id===String(p.id)))?.id??products[0]?.id??''),grams:100}])}>Додати</Button></div>
      {ingredients.map((item,index)=><div className="recipe-ingredient-row" key={index}>
        <select aria-label={`Інгредієнт ${index+1}`} value={item.product_id} onChange={e=>editIngredient(index,{product_id:e.target.value})}>
          {!products.some(p=>String(p.id)===item.product_id)&&<option value={item.product_id}>Продукт видалено — виберіть інший</option>}
          {products.map(p=><option value={String(p.id)} key={String(p.id)}>{p.name}</option>)}
        </select>
        <input aria-label={`Маса інгредієнта ${index+1}, г`} type="number" min={0.1} max={10000} step={0.1} value={item.grams} onChange={e=>editIngredient(index,{grams:Number(e.target.value)})}/>
        <span>г</span>
        <button type="button" className="icon-btn mini danger-icon" onClick={()=>setIngredients(items=>items.filter((_,i)=>i!==index))} aria-label="Видалити інгредієнт"><Icon name="delete" size="sm"/></button>
      </div>)}
      {!products.length&&<p className="simulation-note">Для створення рецепта спочатку додайте продукт у каталог.</p>}
      <div className="calculation"><span>Попередній розрахунок на 1 порцію (остаточний — на сервері)</span>
        <b>{Math.round(totals.calories)} ккал · {+totals.grams.toFixed(1)} г</b>
        <small>Б {+totals.protein.toFixed(1)} · В {+totals.carbs.toFixed(1)} · Ж {+totals.fat.toFixed(1)}</small>
      </div>
      <div className="modal-actions"><Button variant="ghost" onClick={onClose}>Скасувати</Button><Button type="submit" disabled={busy||!products.length}>{busy?'Збереження…':recipe?'Зберегти зміни':'Створити рецепт'}</Button></div>
    </form>
  </Modal>;
}
