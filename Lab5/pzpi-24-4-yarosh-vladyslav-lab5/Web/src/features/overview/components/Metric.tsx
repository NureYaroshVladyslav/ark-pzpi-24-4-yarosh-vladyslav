import {Card} from '../../../core/ui/Card';
import {Icon} from '../../../core/ui/Icon';
export function Metric({icon,label,value,note,trend}:{icon:string;label:string;value:string;note:string;trend:string}){
return <Card className="metric-card"><div className="metric-icon"><Icon name={icon}/></div><div><span>{label}</span><strong>{value}</strong><small>{note}</small></div><span className="trend">{trend}</span></Card>;
}
