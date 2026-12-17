import axios, { AxiosError, type AxiosRequestConfig } from 'axios';
import { message } from 'antd';
import { useAuthStore } from '@/stores/auth';

/** 后端统一响应结构 */
export interface ApiResp<T> {
  code: number;
  message: string;
  data: T;
  traceId?: string;
}

/** 业务错误: 携带后端 code, 页面可按 code 做差异处理 */
export class ApiError extends Error {
  code: number;
  status?: number;
  data?: unknown;
  constructor(code: number, msg: string, status?: number, data?: unknown) {
    super(msg);
    this.code = code;
    this.status = status;
    this.data = data;
  }
}

export const http = axios.create({ baseURL: '/api/v1', timeout: 20000 });

http.interceptors.request.use((cfg) => {
  const token = useAuthStore.getState().accessToken;
  if (token) cfg.headers.Authorization = `Bearer ${token}`;
  return cfg;
});

let refreshing: Promise<boolean> | null = null;

async function tryRefresh(): Promise<boolean> {
  const { refreshToken, setSession, logout } = useAuthStore.getState();
  if (!refreshToken) return false;
  refreshing ??= axios
    .post<ApiResp<import('./types').TokenVO>>('/api/v1/auth/refresh', { refreshToken })
    .then((r) => {
      if (r.data.code === 0) {
        setSession(r.data.data);
        return true;
      }
      logout();
      return false;
    })
    .catch(() => {
      logout();
      return false;
    })
    .finally(() => {
      refreshing = null;
    });
  return refreshing;
}

http.interceptors.response.use(
  (resp) => resp,
  async (err: AxiosError<ApiResp<unknown>>) => {
    const cfg = err.config as (AxiosRequestConfig & { _retry?: boolean }) | undefined;
    if (err.response?.status === 401 && cfg && !cfg._retry && !cfg.url?.includes('/auth/')) {
      cfg._retry = true;
      if (await tryRefresh()) return http.request(cfg);
      if (!location.pathname.startsWith('/login')) {
        location.href = `/login?redirect=${encodeURIComponent(location.pathname + location.search)}`;
      }
    }
    return Promise.reject(err);
  },
);

function toApiError(e: unknown): ApiError {
  if (e instanceof ApiError) return e;
  const ax = e as AxiosError<ApiResp<unknown>>;
  if (ax?.response?.data && typeof ax.response.data === 'object' && 'code' in ax.response.data) {
    const d = ax.response.data;
    return new ApiError(d.code, d.message, ax.response.status, d.data);
  }
  if (ax?.code === 'ERR_NETWORK' || ax?.message === 'Network Error') return new ApiError(-1, '网络不可用, 请检查网络连接');
  if (ax?.code === 'ECONNABORTED') return new ApiError(-2, '请求超时, 请稍后重试');
  return new ApiError(-3, ax?.message || '请求失败');
}

interface ReqOpts extends AxiosRequestConfig {
  /** 失败时不自动弹出 message.error */
  silent?: boolean;
}

/** 发起请求并解包 data; 失败抛 ApiError 且默认 toast 提示 */
export async function request<T>(cfg: ReqOpts): Promise<T> {
  const { silent, ...axiosCfg } = cfg;
  try {
    const r = await http.request<ApiResp<T>>(axiosCfg);
    if (r.data.code !== 0) throw new ApiError(r.data.code, r.data.message, r.status, r.data.data);
    return r.data.data;
  } catch (e) {
    const ae = toApiError(e);
    if (!silent && ae.status !== 401) message.error(ae.message);
    throw ae;
  }
}

export const api = {
  get: <T>(url: string, params?: object, opts?: ReqOpts) => request<T>({ ...opts, method: 'GET', url, params }),
  post: <T>(url: string, data?: unknown, opts?: ReqOpts) => request<T>({ ...opts, method: 'POST', url, data }),
  put: <T>(url: string, data?: unknown, opts?: ReqOpts) => request<T>({ ...opts, method: 'PUT', url, data }),
  del: <T>(url: string, opts?: ReqOpts) => request<T>({ ...opts, method: 'DELETE', url }),
  upload: <T>(url: string, form: FormData, opts?: ReqOpts) =>
    request<T>({ ...opts, method: 'POST', url, data: form, timeout: 120000 }),
};

/** 构造带 access_token 的下载/预览链接(浏览器直接打开) */
export function authUrl(path: string, params?: Record<string, string | number | boolean | undefined | null>): string {
  const q = new URLSearchParams();
  Object.entries(params ?? {}).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== '') q.set(k, String(v));
  });
  const token = useAuthStore.getState().accessToken;
  if (token) q.set('access_token', token);
  const base = path.startsWith('/api/') ? path : `/api/v1${path}`;
  const qs = q.toString();
  return qs ? `${base}${base.includes('?') ? '&' : '?'}${qs}` : base;
}

/** 以 blob 方式下载文件(报表导出等), 自动解析文件名 */
export async function download(path: string, params?: object, fallbackName = 'download'): Promise<void> {
  try {
    const r = await http.get(path, { params, responseType: 'blob', timeout: 120000 });
    const blob = r.data as Blob;
    if (blob.type.includes('application/json')) {
      const j = JSON.parse(await blob.text()) as ApiResp<unknown>;
      throw new ApiError(j.code, j.message);
    }
    const cd = (r.headers['content-disposition'] as string | undefined) ?? '';
    const m = /filename\*=UTF-8''([^;]+)/i.exec(cd) ?? /filename="?([^";]+)"?/i.exec(cd);
    const name = m ? decodeURIComponent(m[1]) : fallbackName;
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = name;
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(a.href), 10000);
  } catch (e) {
    const ax = e as AxiosError;
    if (ax?.response?.data instanceof Blob) {
      try {
        const j = JSON.parse(await (ax.response.data as Blob).text()) as ApiResp<unknown>;
        message.error(j.message);
        throw new ApiError(j.code, j.message, ax.response.status);
      } catch (inner) {
        if (inner instanceof ApiError) throw inner;
      }
    }
    const ae = toApiError(e);
    message.error(ae.message);
    throw ae;
  }
}
