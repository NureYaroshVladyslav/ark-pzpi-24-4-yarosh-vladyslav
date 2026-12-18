import {useState} from 'react';

export function AccountAvatar({name, src, large = false}: {name: string; src: string | null; large?: boolean}) {
  const [failedSrc, setFailedSrc] = useState<string | null>(null);
  const initials = name.trim().split(/\s+/).slice(0,2).map(part=>Array.from(part)[0] || '').join('').toUpperCase() || '?';
  return <div className={`avatar account-avatar${large?' account-avatar-large':''}`} role="img" aria-label={`Аватар: ${name}`}>
    {src && src !== failedSrc ? <img src={src} alt="" onError={()=>setFailedSrc(src)}/> : initials}
  </div>;
}
