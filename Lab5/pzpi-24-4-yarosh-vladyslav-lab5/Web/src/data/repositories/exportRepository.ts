import {requestResponse,sessionVersion,assertSession} from '../../core/api/httpClient';
import {ENDPOINTS} from '../../core/api/endpoints';

export const exportRepository = {
  download: async (format:'csv'|'json',start:string|null,end:string|null):Promise<void> => {
    const params=new URLSearchParams({format});
    if(start)params.set('start_date',start);
    if(end)params.set('end_date',end);
    const version=sessionVersion();
    const response=await requestResponse(`${ENDPOINTS.export}?${params.toString()}`, {headers:{Accept:format==='csv'?'text/csv':'application/json'}});
    const blob=await response.blob();
    assertSession(version);
    const url=URL.createObjectURL(blob);
    const link=document.createElement('a');
    link.href=url;
    link.download=`smartnutrition-${start??'all'}-${end??'all'}.${format}`;
    document.body.append(link);
    link.click();link.remove();
    window.setTimeout(()=>URL.revokeObjectURL(url),1000);
  },
};
