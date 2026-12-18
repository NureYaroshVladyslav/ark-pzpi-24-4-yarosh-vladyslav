import {useRef, useState} from 'react';
import {AccountAvatar} from '../../core/ui/AccountAvatar';
import {Button} from '../../core/ui/Button';
import {Card} from '../../core/ui/Card';
import {Icon} from '../../core/ui/Icon';
import type {AccountAvatarState} from './useAccountAvatar';

export function ProfileAvatarCard({avatar}: {avatar: AccountAvatarState}) {
  const input = useRef<HTMLInputElement>(null);
  const [confirmRemove,setConfirmRemove] = useState(false);
  const {account,src,busy,error,imageError,message,upload,remove,refresh}=avatar;
  return <Card className="profile-avatar-card">
    <div className="settings-head">
      <div className="settings-icon"><Icon name="person"/></div>
      <div><h3>Обліковий запис</h3><p>Фото профілю для Web та Android</p></div>
    </div>
    <div className="profile-avatar-identity">
      <AccountAvatar name={account.name} src={src} large/>
      <div><b>{account.name}</b><span>{account.email}</span></div>
    </div>
    <input ref={input} type="file" accept="image/jpeg,image/png,image/webp,.jpg,.jpeg,.png,.webp" hidden disabled={busy}
      onChange={e=>{const file=e.currentTarget.files?.[0];e.currentTarget.value='';if(file){setConfirmRemove(false);void upload(file);}}}/>
    <div className="profile-avatar-actions">
      <Button icon="photo_camera" disabled={busy} onClick={()=>input.current?.click()}>{account.avatar_url?'Змінити фото':'Завантажити фото'}</Button>
      {account.avatar_url&&<Button variant="ghost" icon="delete" disabled={busy} onClick={()=>setConfirmRemove(true)}>Видалити</Button>}
      <Button variant="ghost" icon="sync" disabled={busy} onClick={()=>{setConfirmRemove(false);void refresh();}}>Оновити</Button>
    </div>
    {confirmRemove&&account.avatar_url&&<div className="profile-avatar-confirm">
      <p>Видалити фото профілю? Замість нього відображатимуться ініціали.</p>
      <div className="profile-avatar-actions"><Button variant="ghost" disabled={busy} onClick={()=>setConfirmRemove(false)}>Скасувати</Button>
      <Button variant="danger" disabled={busy} onClick={()=>{setConfirmRemove(false);void remove();}}>Видалити фото</Button></div>
    </div>}
    <p className="muted">JPEG, PNG або WebP · до 5 МіБ. Фото зберігається на сервері для вашого облікового запису.</p>
    {busy&&<p className="muted" role="status">Зачекайте, виконується запит…</p>}
    {error&&<div className="error-box" role="alert">{error}</div>}
    {imageError&&<div className="error-box" role="alert">{imageError} Натисніть «Оновити».</div>}
    {message&&!error&&<p className="profile-avatar-success" role="status">{message}</p>}
  </Card>;
}
