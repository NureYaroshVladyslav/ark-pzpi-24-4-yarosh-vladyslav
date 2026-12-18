import {useCallback, useEffect, useMemo, useState} from 'react';
import type {Entry, Goals, Page, Product, ProductInput, ProductCategory, ProductValueSource, CategoryOption} from '../core/types/common';
import {todayISO} from '../core/utils/dates';
import {sumNutrition} from '../core/utils/nutrition';
import {diaryRepository} from '../data/repositories/diaryRepository';
import {productRepository} from '../data/repositories/productRepository';
import {goalsSeed} from '../data/demo/seedData';
import {AppLayout} from './layouts/AppLayout';
import {Sidebar} from './layouts/Sidebar';
import {Topbar} from './layouts/Topbar';
import {OverviewPage} from '../features/overview/OverviewPage';
import {DiaryPage} from '../features/diary/DiaryPage';
import {CatalogPage} from '../features/catalog/CatalogPage';
import {ProductForm} from '../features/catalog/ProductForm';
import {ProductDetail} from '../features/catalog/ProductDetail';
import {EntryForm} from '../features/diary/EntryForm';
import {RecipesPage} from '../features/recipes/RecipesPage';
import {HistoryPage} from '../features/history/HistoryPage';
import {ExportPage} from '../features/export/ExportPage';
import {SettingsPage} from '../features/settings/SettingsPage';
import {Icon} from '../core/ui/Icon';
import {AdvisorWidget} from '../features/advisor/AdvisorWidget';
import {settingsRepository} from '../data/repositories/settingsRepository';
import type {Recipe} from '../features/recipes/recipes.types';

import {AuthGate} from '../features/auth/AuthGate';
import type {Account} from '../data/repositories/authRepository';
import {useAccountAvatar} from '../features/settings/useAccountAvatar';
import {useAppTheme} from '../core/theme/useAppTheme';

type LoadStatus = 'loading' | 'ready' | 'error';

export function App() {
  return <AuthGate>{(account,logout)=><AuthenticatedApp account={account} logout={logout}/>}</AuthGate>;
}

function AuthenticatedApp({account,logout}:{account:Account;logout:()=>void}) {
  const avatar = useAccountAvatar(account);
  const [page,setPage]=useState<Page>('overview');
  const {dark, themeMode, setThemeMode, setDark}=useAppTheme();
  const [mobileNav,setMobileNav]=useState(false);
  const [remoteProducts,setRemoteProducts]=useState<Product[]>([]);
  const [catalogStatus,setCatalogStatus]=useState<LoadStatus>('loading');
  const [catalogError,setCatalogError]=useState('');
  const [catalogBusy,setCatalogBusy]=useState(false);
  // The original localStorage diary is deliberately not loaded into API-backed records.
  const [entries,setEntries]=useState<Entry[]>([]);
  const [diaryStatus,setDiaryStatus]=useState<LoadStatus>('loading');
  const [diaryError,setDiaryError]=useState('');
  const [diaryBusy,setDiaryBusy]=useState(false);
  // Notify Overview/History after diary changes, so their server summaries are refreshed.
  const [analyticsRevision,setAnalyticsRevision]=useState(0);
  const [selectedDate,setSelectedDate]=useState(todayISO());
  const [catalogQuery,setCatalogQuery]=useState('');
  const [category,setCategory]=useState<ProductCategory|''>('');
  const [categories,setCategories]=useState<CategoryOption[]>([]);
  const [valueSources,setValueSources]=useState<ProductValueSource[]>([]);
  const [productModal,setProductModal]=useState<Product|'new'|null>(null);
  const [detailProduct,setDetailProduct]=useState<Product|null>(null);
  const [entryModal,setEntryModal]=useState<{meal:string;entry?:Entry}|null>(null);
  const [toast,setToast]=useState('');
  const [goals,setGoals]=useState<Goals>(()=>({...goalsSeed}));
  const [settingsStatus,setSettingsStatus]=useState<LoadStatus>('loading');
  const [settingsError,setSettingsError]=useState('');
  const [settingsRevision,setSettingsRevision]=useState(0);
  const daily=useMemo(()=>entries.filter(e=>e.date===selectedDate),[entries,selectedDate]);
  const totals=useMemo(()=>sumNutrition(daily),[daily]);

  const refreshCatalog=useCallback(async()=>{
    setCatalogStatus('loading');setCatalogError('');
    try {const [list,cats]=await Promise.all([productRepository.listRemote(),productRepository.listCategories()]);setRemoteProducts(list);setCategories(cats);setCatalogStatus('ready');}
    catch(error){setCatalogStatus('error');setCatalogError(error instanceof Error?error.message:'Помилка завантаження продуктів');}
  },[]);
  const refreshEntries=useCallback(async()=>{
    setDiaryStatus('loading');setDiaryError('');
    try {const list=await diaryRepository.listRemote();setEntries(list);setDiaryStatus('ready');setAnalyticsRevision(v=>v+1);}
    catch(error){setDiaryStatus('error');setDiaryError(error instanceof Error?error.message:'Не вдалося завантажити щоденник');}
  },[]);
  useEffect(()=>{void refreshCatalog();void refreshEntries();},[refreshCatalog,refreshEntries]);
  useEffect(()=>{
    let active=true;setSettingsStatus('loading');setSettingsError('');
    settingsRepository.get().then(data=>{if(active){setGoals(data);setSettingsStatus('ready');}})
      .catch(error=>{if(active){setSettingsStatus('error');setSettingsError(error instanceof Error?error.message:'Налаштування API недоступні');}});
    return ()=>{active=false;};
  },[settingsRevision]);
  async function saveGoalsRemote(next:Goals):Promise<void>{
    const saved=await settingsRepository.save(next);
    setGoals(saved);setSettingsStatus('ready');setSettingsError('');
  }
  useEffect(()=>{document.title=`${page==='overview'?'Огляд':page==='diary'?'Щоденник':'SmartNutrition'} — SmartNutrition`;},[page]);
  function notify(message:string){setToast(message);window.setTimeout(()=>setToast(''),3500);}

  async function saveProduct(data:ProductInput,id?:number|string):Promise<void>{
    if(catalogStatus!=='ready') throw new Error('API недоступний. Спочатку відновіть підключення.');
    if(catalogBusy) throw new Error('Зачекайте завершення попереднього запиту');
    setCatalogBusy(true);
    try {
      if(id!==undefined && (!productModal || productModal==='new' || String(productModal.id)!==String(id))) {
        throw new Error('Не вдалося визначити початкові дані продукту. Відкрийте форму повторно.');
      }
      const updated=id!==undefined && productModal && productModal!=='new'
        ? await productRepository.updateRemote(String(id),data,productModal)
        : await productRepository.createRemote(data);
      setRemoteProducts(old=>id!==undefined?old.map(p=>String(p.id)===String(id)?updated:p):[...old,updated]);
      setProductModal(null);
      notify(id!==undefined?'Продукт оновлено на сервері':'Продуктдодано до серверного каталогу');
    } finally {setCatalogBusy(false);}
  }
  async function deleteProduct(id:number|string){
    if(catalogBusy||catalogStatus!=='ready') return;
    const item=remoteProducts.find(p=>String(p.id)===String(id));
    if(!item||!window.confirm(`Видалити продукт «${item.name}» із сервера? Записи щоденника залишаться.`))return;
    setCatalogBusy(true);
    try {
      await productRepository.deleteRemote(String(id));
      setRemoteProducts(old=>old.filter(p=>String(p.id)!==String(id)));
      setDetailProduct(null);notify('Продукт видалено із сервера');
    } catch(error){notify(error instanceof Error?error.message:'Невдалося видалити продукт');}
    finally{setCatalogBusy(false);}
  }

  function openEntry(meal:string,entry?:Entry){
    if(diaryStatus!=='ready') {notify('Спочатку дочекайтеся підключення щоденника до API');return;}
    if(!entry && remoteProducts.length===0) {
      setPage('catalog');notify('Спочатку створіть продукт у каталозі');return;
    }
    setEntryModal({meal,entry});
  }
  async function saveEntry(product:Product|undefined,grams:number,meal:string,id?:number|string):Promise<void>{
    if(diaryStatus!=='ready') throw new Error('Щоденник недоступний. Перевірте FastAPI на порту 8000.');
    if(diaryBusy) throw new Error('Дочекайтеся завершення поточного запиту');
    setDiaryBusy(true);
    try {
      let saved:Entry;
      if(id!==undefined) {
        const original=entries.find(e=>String(e.id)===String(id));
        const patch:{grams:number;meal:string;product_id?:string}={grams,meal};
        if(product && String(product.id)!==String(original?.productId)) patch.product_id=String(product.id);
        saved=await diaryRepository.updateRemote(String(id),patch);
        setEntries(old=>old.map(e=>String(e.id)===String(id)?saved:e));
      } else {
        if(!product) throw new Error('Оберіть продукт із каталогу');
        saved=await diaryRepository.createRemote(product,grams,meal,selectedDate);
        setEntries(old=>[...old,saved]);
      }
      setAnalyticsRevision(v=>v+1);
      setEntryModal(null);
      notify(id!==undefined?'Запис оновлено на сервері':'Запис додано до щоденника на сервері');
    } finally {setDiaryBusy(false);}
  }
  async function removeEntry(id:number|string){
    if(diaryBusy||diaryStatus!=='ready')return;
    if(!window.confirm('Видалити запис із щоденника?'))return;
    setDiaryBusy(true);
    try {
      await diaryRepository.deleteRemote(String(id));
      setEntries(old=>old.filter(e=>String(e.id)!==String(id)));
      setAnalyticsRevision(v=>v+1);
      notify('Запис видалено');
    } catch(error){notify(error instanceof Error?error.message:'Невдалося видалити запис');}
    finally{setDiaryBusy(false);}
  }
  async function addRecipe(recipe:Recipe,meal:string):Promise<void>{
    if(diaryStatus!=='ready') throw new Error('Підключіть щоденникдо API');
    if(diaryBusy) throw new Error('Дочекайтеся завершення попереднього запиту');
    setDiaryBusy(true);
    try {
      const created=await diaryRepository.createRecipeRemote(recipe,selectedDate,meal);
      setEntries(old=>[...old,created]);
      setAnalyticsRevision(v=>v+1);
      notify('Порцію рецепта додано до щоденника');
    } finally{setDiaryBusy(false);}
  }
  return <AppLayout dark={dark}
      sidebar={<Sidebar account={avatar.account} avatarSrc={avatar.src} logout={logout} page={page} setPage={setPage} mobileNav={mobileNav} setMobileNav={setMobileNav} apiConnected={catalogStatus==='ready'&&diaryStatus==='ready'} refresh={()=>{void refreshCatalog();void refreshEntries();}}/>}
      topbar={<Topbar page={page} date={selectedDate} dark={dark} setDark={setDark} openMobile={()=>setMobileNav(true)} addEntry={()=>openEntry('Сніданок')}/>}
      overlays={<>
        <AdvisorWidget key={account.email} accountKey={account.email} products={remoteProducts} catalogStatus={catalogStatus} initialDate={selectedDate} blocked={Boolean(productModal||detailProduct||entryModal||mobileNav)}/>
        {productModal&&<ProductForm categories={categories} product={productModal==='new'?undefined:productModal} onClose={()=>setProductModal(null)} onSave={saveProduct}/>}
        {detailProduct&&<ProductDetail product={detailProduct} onClose={()=>setDetailProduct(null)} onAdd={grams=>{void saveEntry(detailProduct,grams,'Перекус').then(()=>setDetailProduct(null)).catch(err=>notify(err instanceof Error?err.message:'Помилка збереження'));}}/>}
        {entryModal&&<EntryForm products={remoteProducts} value={entryModal.entry} defaultMeal={entryModal.meal} onClose={()=>setEntryModal(null)} onSave={saveEntry}/>}
        {toast&&<div className="toast"><Icon name="check" size="sm"/>{toast}</div>}
      </>}
    >
      {page==='overview'&&<OverviewPage goals={goals} date={selectedDate} setDate={setSelectedDate} revision={analyticsRevision} goDiary={()=>setPage('diary')}/>}
      {page==='diary'&&<DiaryPage entries={daily} products={remoteProducts} date={selectedDate} setDate={setSelectedDate} add={meal=>openEntry(meal)} edit={entry=>openEntry(entry.meal,entry)} remove={id=>{void removeEntry(id);}} totals={totals} goals={goals} status={diaryStatus} error={diaryError} retry={()=>{void refreshEntries();}} busy={diaryBusy}/>}
      {page==='catalog'&&<CatalogPage products={remoteProducts} query={catalogQuery} setQuery={setCatalogQuery} category={category} setCategory={setCategory} categories={categories} valueSources={valueSources} setValueSources={setValueSources} open={setDetailProduct}edit={setProductModal} create={()=>setProductModal('new')} remove={id=>{void deleteProduct(id);}} status={catalogStatus} error={catalogError} retry={()=>{void refreshCatalog();}} busy={catalogBusy}/>}
      {page==='recipes'&&<RecipesPage products={remoteProducts} onAdd={addRecipe} notify={notify}/>}
      {page==='history'&&<HistoryPage date={selectedDate} setDate={setSelectedDate} revision={analyticsRevision} goals={goals}/>}
      {page==='export'&&<ExportPage notify={notify}/>}
      {page==='settings'&&<SettingsPage avatar={avatar} dark={dark} themeMode={themeMode} setThemeMode={setThemeMode} goals={goals} saveGoals={saveGoalsRemote} notify={notify} loading={settingsStatus==='loading'} error={settingsError} reload={()=>setSettingsRevision(v=>v+1)}/>}
  </AppLayout>;
}
