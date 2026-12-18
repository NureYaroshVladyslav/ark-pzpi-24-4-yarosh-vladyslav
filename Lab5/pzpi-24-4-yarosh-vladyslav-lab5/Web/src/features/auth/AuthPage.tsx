import {useEffect, useState} from 'react';
import type {FormEvent, HTMLInputTypeAttribute} from 'react';
import {authRepository} from '../../data/repositories/authRepository';
import {ApiError} from '../../core/api/httpClient';
import {Button} from '../../core/ui/Button';
import {Icon} from '../../core/ui/Icon';
import {validateAuthFields} from './authValidation';
import './auth-brand.css';

const systemThemeQuery = '(prefers-color-scheme: dark)';

function AuthInput({id,label,icon,value,onChange,disabled,autoComplete,type='text',minLength,maxLength,secret=false}:{
  id:string;label:string;icon:string;value:string;onChange:(value:string)=>void;disabled:boolean;
  autoComplete:string;type?:HTMLInputTypeAttribute;minLength?:number;maxLength?:number;secret?:boolean;
}) {
  const [visible,setVisible]=useState(false);
  return <div className="auth-input-group">
    <label htmlFor={id}>{label}</label>
    <div className="auth-input-wrap">
      <Icon name={icon}/>
      <input id={id} name={id} type={secret?(visible?'text':'password'):type} autoComplete={autoComplete}
        required minLength={minLength} maxLength={maxLength} value={value} onChange={e=>onChange(e.target.value)} disabled={disabled}/>
      {secret&&<button type="button" className="auth-password-toggle" aria-label={visible?`Приховати: ${label}`:`Показати: ${label}`}
        onClick={()=>setVisible(v=>!v)} disabled={disabled}><Icon name={visible?'visibility_off':'visibility'}/></button>}
    </div>
  </div>;
}

export function AuthPage({onLogin}:{onLogin:(token:string)=>void}) {
  const [mode,setMode] = useState<'login'|'register'>('login');
  const [name,setName] = useState('');
  const [email,setEmail] = useState('');
  const [password,setPassword] = useState('');
  const [confirmation,setConfirmation] = useState('');
  const [busy,setBusy] = useState(false);
  const [error,setError] = useState('');
  const [notice,setNotice] = useState('');
  const [dark,setDark] = useState(()=>window.matchMedia(systemThemeQuery).matches);
  useEffect(()=>{
    const preference=window.matchMedia(systemThemeQuery);
    const handleChange=(event:MediaQueryListEvent)=>setDark(event.matches);
    preference.addEventListener('change',handleChange);
    setDark(preference.matches);
    return ()=>preference.removeEventListener('change',handleChange);
  },[]);
  const registering = mode === 'register';
  function switchMode() {setMode(registering?'login':'register');setPassword('');setConfirmation('');setError('');setNotice('');}
  async function submit(event:FormEvent<HTMLFormElement>) {
    event.preventDefault(); if(busy)return;
    setError('');setNotice('');
    const form=event.currentTarget;
    const emailInput=form.elements.namedItem('email') as HTMLInputElement;
    const issue=validateAuthFields({registering,name,email,password,confirmation,emailTypeMismatch:emailInput.validity.typeMismatch});
    if(issue){
      setError(issue.message);
      (form.elements.namedItem(issue.field) as HTMLInputElement | null)?.focus();
      return;
    }
    setBusy(true);
    try {
      const credentials={email:email.trim(),password};
      if(registering){
        await authRepository.register({...credentials,name:name.trim()});
        setMode('login');setPassword('');setConfirmation('');setNotice('Обліковий запис створено. Увійдіть, щоб продовжити.');
      } else {
        const result=await authRepository.login(credentials);
        if(!result.access_token || result.token_type !== 'bearer')throw new Error('Неочікувана відповідь сервера.');
        setPassword('');onLogin(result.access_token);
      }
    } catch(err) {
      setError(err instanceof ApiError && err.status===401 && !registering?'Неправильна електронна пошта або пароль.':err instanceof Error?err.message:'Не вдалося виконати запит.');
    } finally {setBusy(false);}
  }
  return <main className={`app auth-shell auth-redesign${dark?' dark':''}`}>
    <section className="auth-card auth-redesign-card" aria-labelledby="auth-title">
      <header className="auth-identity">
        <img className="auth-logo" src={`${import.meta.env.BASE_URL}smartnutrition-icon.png`} alt="" width={96} height={96}/>
        <div className="auth-wordmark">SmartNutrition</div>
        <p>Ваш кулінарний простір</p>
      </header>
      <h1 id="auth-title">{registering?'Створити обліковий запис':'Вітаємо знову!'}</h1>
      <p className="auth-description">{registering?'Заповніть дані для реєстрації.':'Увійдіть до свого облікового запису.'}</p>
      {error&&<div className="error-box" role="alert">{error}</div>}
      {notice&&<p className="auth-notice" role="status">{notice}</p>}
      <form noValidate onSubmit={submit} onChange={()=>{if(error)setError('');}} className="auth-form" key={mode} aria-busy={busy}>
        {registering&&<AuthInput id="name" label="Ім’я" icon="person" autoComplete="name" maxLength={120} value={name} onChange={setName} disabled={busy}/>}
        <AuthInput id="email" label="Електронна пошта" icon="mail" type="email" autoComplete="email" value={email} onChange={setEmail} disabled={busy}/>
        <AuthInput id="password" label="Пароль" icon="lock" secret autoComplete={registering?'new-password':'current-password'} minLength={registering?8:1} maxLength={128} value={password} onChange={setPassword} disabled={busy}/>
        {registering&&<><AuthInput id="confirmation" label="Повторіть пароль" icon="lock" secret autoComplete="new-password" minLength={8} maxLength={128} value={confirmation} onChange={setConfirmation} disabled={busy}/><p className="auth-hint">Пароль має містити щонайменше 8 символів.</p></>}
        <Button type="submit" disabled={busy}>{busy?'Зачекайте…':registering?'Зареєструватися':'Увійти'}</Button>
      </form>
      <div className="auth-switch"><span>{registering?'Вже маєте обліковий запис?':'Ще не маєте облікового запису?'}</span><button type="button" className="text-btn" disabled={busy} onClick={switchMode}>{registering?'Увійти':'Зареєструватися'}</button></div>
    </section>
  </main>;
}
