import { ENDPOINTS } from '../../core/api/endpoints';
import { requestJSON } from '../../core/api/httpClient';
import type { AdvisorMessage, AdvisorChatResponse, AdvisorContextRequest, AdvisorContextResponse } from '../../features/advisor/advisor.types';

export const advisorRepository = {
  chat: (messages: AdvisorMessage[]): Promise<AdvisorChatResponse> =>
    requestJSON<AdvisorChatResponse>(ENDPOINTS.advisorChat, {
      method: 'POST', body: JSON.stringify({ messages }),
    }),
  context: (payload: AdvisorContextRequest): Promise<AdvisorContextResponse> =>
    requestJSON<AdvisorContextResponse>(ENDPOINTS.advisorContext, {
      method: 'POST', body: JSON.stringify(payload),
    }),
};
