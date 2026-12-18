import type {ReactNode} from 'react';
export function AppLayout({dark,sidebar,topbar,children,overlays}:{dark:boolean;sidebar:ReactNode;topbar:ReactNode;children:ReactNode;overlays?:ReactNode}){
return <div className={dark?'app dark':'app'}>{sidebar}<main className="main">{topbar}<div className="content">{children}</div></main>{overlays}</div>;
}
