import {ApiError, assertSession, requestJSON, requestResponse, sessionVersion} from '../../core/api/httpClient';
export type Account = {id: string; email: string; name: string; created_at: string; avatar_url?: string | null; avatar_version?: string | null};
type Credentials = {email: string; password: string};
type Token = {access_token: string; token_type: 'bearer'};
const AVATAR_PATH = '/api/auth/me/avatar';
export const MAX_AVATAR_BYTES = 5 * 1024 * 1024;
export function validateAvatarFile(file: File) {
  if (!file.size) throw new ApiError('Файл порожній.');
  if (file.size > MAX_AVATAR_BYTES) throw new ApiError('Файл завеликий. Максимум 5 МіБ.');
  if (file.type && !['image/jpeg','image/png','image/webp'].includes(file.type)) {
    throw new ApiError('Дозволені лише JPEG, PNG та WebP.');
  }
}
export const authRepository = {
  register: (data: Credentials & {name: string}) => requestJSON<Account>('/api/auth/register', {method:'POST',body:JSON.stringify(data)}, false),
  login: (data: Credentials) => requestJSON<Token>('/api/auth/login', {method:'POST',body:JSON.stringify(data)}, false),
  me: () => requestJSON<Account>('/api/auth/me'),
  async getAvatar(): Promise<Blob> {
    const version = sessionVersion();
    const response = await requestResponse(AVATAR_PATH, {headers:{Accept:'image/jpeg'}});
    const blob = await response.blob();
    assertSession(version);
    if (blob.type !== 'image/jpeg' || !blob.size) throw new ApiError('Сервер повернув некоректне зображення.');
    return blob;
  },
  async uploadAvatar(file: File): Promise<Account> {
    validateAvatarFile(file);
    const data = new FormData();
    data.append('file', file);
    return requestJSON<Account>(AVATAR_PATH, {method:'PUT',body:data});
  },
  async deleteAvatar(): Promise<void> {
    await requestResponse(AVATAR_PATH, {method:'DELETE'});
  },
};
