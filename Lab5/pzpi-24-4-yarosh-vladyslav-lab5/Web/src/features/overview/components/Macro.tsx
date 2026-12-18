import {Progress} from '../../../core/ui/Progress';
export function Macro({label,value,goal,color}:{label:string;value:number;goal:number;color:string}){
return <div className="macro-row"><div className="macro-top"><b>{label}</b><span><strong>{Math.round(value)} г</strong> / {goal} г</span></div><Progress value={goal>0?value/goal*100:0} color={color}/></div>;
}
