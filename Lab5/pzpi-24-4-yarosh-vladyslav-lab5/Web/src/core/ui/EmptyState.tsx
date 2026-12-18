import {Card} from './Card';
import {Icon} from './Icon';
import {Button} from './Button';
export function EmptyState({title,text,action,actionLabel='Додати запис'}:{title:string;text:string;action:()=>void;actionLabel?:string}){
return <Card className="empty-state"><div><Icon name="search" size="lg"/></div><h3>{title}</h3><p>{text}</p><Button variant="secondary" onClick={action}>{actionLabel}</Button></Card>;
}
