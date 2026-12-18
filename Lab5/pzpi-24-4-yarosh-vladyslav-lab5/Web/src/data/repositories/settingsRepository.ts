import type {Goals} from '../../core/types/common';
import {ENDPOINTS} from '../../core/api/endpoints';
import {requestJSON} from '../../core/api/httpClient';

export const settingsRepository={
  get:():Promise<Goals>=>requestJSON<Goals>(ENDPOINTS.settings),
  save:(goals:Goals):Promise<Goals>=>requestJSON<Goals>(ENDPOINTS.settings,{
    method:'PUT',body:JSON.stringify(goals),
  }),
};
