// Обёртка над fetch: токен, разбор ошибок бэкенда (ApiError), скачивание файлов.
const base = () => (window.APP_CONFIG && window.APP_CONFIG.apiBase) || '';

export class ApiError extends Error {
  constructor(status, body, message) {
    super(message);
    this.status = status;
    this.fieldErrors = (body && body.fieldErrors) || {};
  }
}

let token = null;
let unauthorizedHandler = () => {};
let connectionHandler = () => {};

export function setToken(t) { token = t; }
export function onUnauthorized(fn) { unauthorizedHandler = fn; }
export function onConnection(fn) { connectionHandler = fn; }

function buildUrl(path, query) {
  const url = new URL(base() + path, window.location.href);
  if (query) {
    for (const [k, v] of Object.entries(query)) {
      if (v !== undefined && v !== null && v !== '') url.searchParams.set(k, v);
    }
  }
  return url;
}

async function send(method, path, { query, body, headers } = {}) {
  const h = { Accept: 'application/json', ...(headers || {}) };
  if (token) h.Authorization = 'Bearer ' + token;
  const init = { method, headers: h };
  if (body !== undefined) {
    h['Content-Type'] = 'application/json';
    init.body = JSON.stringify(body);
  }
  let res;
  try {
    res = await fetch(buildUrl(path, query), init);
  } catch (e) {
    connectionHandler(false);
    throw new ApiError(0, null, 'Сервер недоступен. Проверьте, что бэкенд запущен (' + (base() || window.location.origin) + ').');
  }
  connectionHandler(true);
  if (res.ok) return res;
  let data = null;
  try { data = await res.json(); } catch (e) { /* тело не JSON */ }
  const msg = (data && data.message) || res.statusText || ('Ошибка ' + res.status);
  if (res.status === 401 && path !== '/api/auth/login') unauthorizedHandler();
  throw new ApiError(res.status, data, msg);
}

async function json(method, path, opts) {
  const res = await send(method, path, opts);
  if (res.status === 204) return null;
  const text = await res.text();
  return text ? JSON.parse(text) : null;
}

export const api = {
  get: (path, query) => json('GET', path, { query }),
  post: (path, body, query) => json('POST', path, { body: body === undefined ? undefined : body, query }),
  put: (path, body) => json('PUT', path, { body }),
  del: (path) => json('DELETE', path),

  // Скачивание файла (CSV и т. п.) через fetch + blob: с заголовком Authorization и без потери BOM.
  async download(path, query, fallbackName) {
    const res = await send('GET', path, { query, headers: { Accept: '*/*' } });
    const blob = await res.blob();
    let name = fallbackName || 'file';
    const cd = res.headers.get('Content-Disposition') || '';
    const m = /filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(cd);
    if (m) { try { name = decodeURIComponent(m[1]); } catch (e) { name = m[1]; } }
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = name;
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(a.href), 5000);
  }
};
