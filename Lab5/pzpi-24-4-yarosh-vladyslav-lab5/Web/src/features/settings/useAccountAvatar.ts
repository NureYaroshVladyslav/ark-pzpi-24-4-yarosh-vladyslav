import {useCallback, useEffect, useRef, useState} from 'react';
import {assertSession, sessionVersion} from '../../core/api/httpClient';
import {authRepository, type Account} from '../../data/repositories/authRepository';

// One account-scoped photo shared by settings and sidebar. Never store image bytes or URLs in storage.
export function useAccountAvatar(initialAccount: Account) {
  const [account, setAccount] = useState(initialAccount);
  const [revision, setRevision] = useState(0);
  const [image, setImage] = useState<{key:string;url:string}|null>(null);
  const [imageError, setImageError] = useState('');
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);
  const locked = useRef(false);
  const key = JSON.stringify([account.id, account.avatar_version, account.avatar_url, revision]);
  useEffect(()=>{
    let active = true;
    let url: string | undefined;
    setImage(null);
    setImageError('');
    if (account.avatar_url) {
      authRepository.getAvatar().then(blob=>{
        if (!active) return;
        url = URL.createObjectURL(blob);
        setImage({key,url});
      }).catch(err=>{
        if (active) setImageError(err instanceof Error ? err.message : 'Не вдалося завантажити аватар.');
      });
    }
    return ()=>{active=false;if(url)URL.revokeObjectURL(url);};
  },[key,account.avatar_url]);

  const run = useCallback(async (action:()=>Promise<void>)=>{
    if(locked.current)return;
    locked.current=true;setBusy(true);setError('');setMessage('');
    const version=sessionVersion();
    try {await action();}
    catch(err){if(sessionVersion()===version)setError(err instanceof Error?err.message:'Не вдалося виконати дію.');}
    finally {locked.current=false;if(sessionVersion()===version)setBusy(false);}
  },[]);

  const refresh = useCallback(()=>run(async()=>{
    const version=sessionVersion();
    const updated=await authRepository.me();
    assertSession(version);
    setAccount(updated);setRevision(v=>v+1);
  }),[run]);

  const upload = (file:File)=>run(async()=>{
    const version=sessionVersion();
    const updated=await authRepository.uploadAvatar(file);
    assertSession(version);
    setAccount(updated);setRevision(v=>v+1);setMessage('Фото профілю збережено.');
  });
  const remove = ()=>run(async()=>{
    const version=sessionVersion();
    await authRepository.deleteAvatar();
    assertSession(version);
    setAccount(old=>({...old,avatar_url:null,avatar_version:null}));
    setRevision(v=>v+1);setMessage('Фото профілю видалено.');
  });
  return {account,src:image?.key===key?image.url:null,busy,error,imageError,message,refresh,upload,remove};
}
export type AccountAvatarState = ReturnType<typeof useAccountAvatar>;
