import type {Account} from '../../data/repositories/authRepository';
import type {Page} from '../../core/types/common';
import {navigation} from '../navigation';
import {Icon} from '../../core/ui/Icon';
import {AccountAvatar} from '../../core/ui/AccountAvatar';
export function Sidebar({page,setPage,mobileNav,setMobileNav,apiConnected,refresh,account,avatarSrc,logout}:{
account:Account;avatarSrc:string|null;logout:()=>void;page:Page;setPage:(p:Page)=>void;mobileNav:boolean;setMobileNav:(v:boolean)=>void;apiConnected:boolean;refresh:()=>void;
}){
return <>
<aside className={`sidebar ${mobileNav?'open':''}`}>
  <div className="brand"><img className="sidebar-brand-logo" src={`${import.meta.env.BASE_URL}smartnutrition-icon.png`} alt="" width={42} height={42}/><div><b>SmartNutrition</b><span>Ваш кулінарний простір</span></div></div>
  <nav>{navigation.map(item=><button key={item.id} className={`nav-item ${page===item.id?'active':''}`} onClick={()=>{setPage(item.id);setMobileNav(false)}}><Icon name={item.id}/><span>{item.label}</span></button>)}</nav>
  <div className="side-foot"><button className="sync-card" onClick={refresh} title="Оновити каталог і щоденник з API">
    <span className={`status-dot ${apiConnected?'':'off'}`}/><div><b>{apiConnected?'SmartNutrition API':'Перевірте API'}</b><small>Каталог і щоденник · API</small></div><Icon name="sync" size="sm"/>
  </button><div className="profile"><AccountAvatar name={account.name} src={avatarSrc}/><div className="account-label"><b>{account.name}</b><span>{account.email}</span></div></div><button className="btn btn-ghost logout-btn" onClick={logout}><Icon name="logout" size="sm"/>Вийти</button></div>
</aside>
{mobileNav&&<div className="nav-scrim" onClick={()=>setMobileNav(false)}/>}
</>;
}
