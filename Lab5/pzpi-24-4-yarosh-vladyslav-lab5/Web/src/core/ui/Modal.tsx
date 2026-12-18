import type { ReactNode } from 'react';
import { Icon } from './Icon';
export function Modal({title,children,onClose}:{title:string;children:ReactNode;onClose:()=>void}){
  return <div className="modal-backdrop" onMouseDown={onClose}>
    <div className="modal" onMouseDown={e=>e.stopPropagation()} role="dialog" aria-modal="true" aria-label={title}>
      <div className="modal-head"><h2>{title}</h2><button className="icon-btn" onClick={onClose} aria-label="Закрити"><Icon name="close"/></button></div>
      {children}
    </div>
  </div>;
}
