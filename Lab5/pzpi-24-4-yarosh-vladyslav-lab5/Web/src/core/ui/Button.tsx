import type { ReactNode } from 'react';
import { Icon } from './Icon';
export function Button({ children, variant = 'primary', icon, onClick, type = 'button', disabled = false }: {
  children?: ReactNode; variant?: 'primary'|'secondary'|'ghost'|'danger'; icon?: string;
  onClick?: () => void; type?: 'button'|'submit'; disabled?: boolean;
}) {
  return <button className={`btn btn-${variant}`} onClick={onClick} type={type} disabled={disabled}>
    {icon && <Icon name={icon} size="sm"/>}{children}
  </button>;
}
