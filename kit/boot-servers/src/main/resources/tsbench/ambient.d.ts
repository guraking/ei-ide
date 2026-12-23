// TypeScript 작업대 타입 체크용 선언. axios 는 자주 쓰는 부분만 실제 패키지와 같은 모양으로 둔다.
declare module 'axios' {
  export type Method = 'get' | 'GET' | 'delete' | 'DELETE' | 'post' | 'POST' | 'put' | 'PUT' | 'patch' | 'PATCH' | 'head' | 'HEAD' | 'options' | 'OPTIONS';
  export type ResponseType = 'arraybuffer' | 'blob' | 'document' | 'json' | 'text' | 'stream';
  export class AxiosHeaders {
    [key: string]: any;
    set(name: string, value: string | number | boolean | null): AxiosHeaders;
    get(name: string): string | null | undefined;
    has(name: string): boolean;
    delete(name: string): boolean;
  }
  export interface AxiosProgressEvent { loaded: number; total?: number; progress?: number }
  export interface AxiosRequestConfig<D = any> {
    url?: string;
    method?: Method | string;
    baseURL?: string;
    headers?: Record<string, string | number | boolean | null | undefined>;
    params?: any;
    paramsSerializer?: { indexes?: boolean | null; serialize?: (params: Record<string, any>) => string };
    data?: D;
    timeout?: number;
    withCredentials?: boolean;
    responseType?: ResponseType;
    signal?: AbortSignal;
    validateStatus?: ((status: number) => boolean) | null;
    onUploadProgress?: (event: AxiosProgressEvent) => void;
    onDownloadProgress?: (event: AxiosProgressEvent) => void;
  }
  export interface CreateAxiosDefaults<D = any> extends AxiosRequestConfig<D> {}
  export interface InternalAxiosRequestConfig<D = any> extends Omit<AxiosRequestConfig<D>, 'headers'> { headers: AxiosHeaders }
  export interface AxiosResponse<T = any, D = any> {
    data: T;
    status: number;
    statusText: string;
    headers: Record<string, any>;
    config: InternalAxiosRequestConfig<D>;
    request?: any;
  }
  export class AxiosError<T = unknown, D = any> extends Error {
    constructor(message?: string, code?: string);
    config?: InternalAxiosRequestConfig<D>;
    code?: string;
    request?: any;
    response?: AxiosResponse<T, D>;
    status?: number;
    isAxiosError: boolean;
    static readonly ERR_NETWORK: 'ERR_NETWORK';
    static readonly ERR_CANCELED: 'ERR_CANCELED';
    static readonly ECONNABORTED: 'ECONNABORTED';
  }
  export interface InterceptorManager<V> {
    use(onFulfilled?: ((value: V) => V | Promise<V>) | null, onRejected?: ((error: any) => any) | null): number;
    eject(id: number): void;
  }
  export interface AxiosInstance {
    <T = any, R = AxiosResponse<T>, D = any>(config: AxiosRequestConfig<D>): Promise<R>;
    <T = any, R = AxiosResponse<T>, D = any>(url: string, config?: AxiosRequestConfig<D>): Promise<R>;
    defaults: AxiosRequestConfig;
    interceptors: { request: InterceptorManager<InternalAxiosRequestConfig>; response: InterceptorManager<AxiosResponse> };
    request<T = any, R = AxiosResponse<T>, D = any>(config: AxiosRequestConfig<D>): Promise<R>;
    get<T = any, R = AxiosResponse<T>, D = any>(url: string, config?: AxiosRequestConfig<D>): Promise<R>;
    delete<T = any, R = AxiosResponse<T>, D = any>(url: string, config?: AxiosRequestConfig<D>): Promise<R>;
    post<T = any, R = AxiosResponse<T>, D = any>(url: string, data?: D, config?: AxiosRequestConfig<D>): Promise<R>;
    put<T = any, R = AxiosResponse<T>, D = any>(url: string, data?: D, config?: AxiosRequestConfig<D>): Promise<R>;
    patch<T = any, R = AxiosResponse<T>, D = any>(url: string, data?: D, config?: AxiosRequestConfig<D>): Promise<R>;
  }
  export interface AxiosStatic extends AxiosInstance {
    create(config?: CreateAxiosDefaults): AxiosInstance;
    isCancel(value: any): boolean;
    isAxiosError<T = any, D = any>(payload: any): payload is AxiosError<T, D>;
  }
  export function isAxiosError<T = any, D = any>(payload: any): payload is AxiosError<T, D>;
  export function isCancel(value: any): boolean;
  const axios: AxiosStatic;
  export default axios;
}
