import {useEffect,useState,useSyncExternalStore} from 'react';
import type {ReactNode} from 'react';
import {getSessionToken,setSessionToken,subscribeSession,sessionVersion,ApiError} from '../../core/api/httpClient';
import {authRepository,type Account} from '../../data/repositories/authRepository';
import {AuthPage} from './AuthPage';
import {Button} from '../../core/ui/Button';
export function AuthGate({children}:{children:(account:Account,logout:()=>void)=>ReactNode}) {
  const version=useSyncExternalStore(subscribeSession,sessionVersion);
  const token=getSessionToken();
  const [verified,setVerified]=useState<{version:number;account:Account}|null>(null);
  const [error,setError]=useState('');
  const [retry,setRetry]=useState(0);
  useEffect(()=>{
    let active=true;setError('');setVerified(null);
    if(token) authRepository.me().then(account=>{if(active&&sessionVersion()===version)setVerified({version,account});}).catch(err=>{
      if(active&&sessionVersion()===version&&!(err instanceof ApiError&&err.status===401))setError(err instanceof Error?err.message:'Не вдалося перевірити сеанс.');
    });
    return ()=>{active=false;};
  },[token,version,retry]);
  if(!token)return <AuthPage onLogin={setSessionToken}/>;
  if(verified?.version===version)return <div key={version}>{children(verified.account,()=>setSessionToken(null))}</div>;
  return <main className="app auth-shell"><section className="card auth-card" aria-live="polite"><h1>SmartNutrition</h1>{error?<><p className="error-box" role="alert">{error}</p><Button onClick={()=>{setError('');setRetry(v=>v+1);}}>Повторити</Button><Button variant="ghost" onClick={()=>setSessionToken(null)}>Вийти</Button></>:<p>Перевіряємо сеанс…</p>}</section></main>;
}
