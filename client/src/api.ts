// REST client for the server endpoints of Design Document 2.3.
// During development, Vite forwards /api to the server (see vite.config.ts).

/** What the server returns about the logged-in user (no e-mail, no password hash). */
export interface PublicUser {
  userId: number;
  username: string;
  points: number;
  lifetimePoints: number;
  tier: number;
}

/** A store item (GET /api/store/items). */
export interface StoreItemJson {
  id: number;
  name: string;
  type: 'furniture' | 'clothing';
  cost: number;
  tier: number;
  gridWidth?: number;
  gridHeight?: number;
  slot?: string;
}

/** A field error of POST /api/auth/register. */
export interface FieldError {
  field: 'username' | 'email' | 'password';
  message: string;
}

/** An error answer of the server: status is the HTTP status, code the error code (for example TIER_LOCKED). */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    readonly fieldErrors: FieldError[] = [],
  ) {
    super(code);
  }
}

async function request<T>(method: string, path: string, options: { token?: string; body?: unknown } = {}): Promise<T> {
  const headers: Record<string, string> = {};
  if (options.token) headers.Authorization = `Bearer ${options.token}`;
  if (options.body !== undefined) headers['Content-Type'] = 'application/json';

  let response: Response;
  try {
    response = await fetch(`/api${path}`, {
      method,
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
    });
  } catch {
    throw new ApiError(0, 'NETWORK_ERROR');
  }

  const text = await response.text();
  let data: any = null;
  try {
    data = text ? JSON.parse(text) : null;
  } catch {
    data = null;
  }
  if (!response.ok) {
    throw new ApiError(response.status, data?.error ?? 'SERVER_ERROR', data?.errors ?? []);
  }
  return data as T;
}

export const api = {
  register: (input: { username: string; email: string; password: string }) =>
    request<{ user: PublicUser }>('POST', '/auth/register', { body: input }),

  login: (usernameOrEmail: string, password: string) =>
    request<{ token: string; user: PublicUser }>('POST', '/auth/login', { body: { usernameOrEmail, password } }),

  logout: (token: string) => request<null>('POST', '/auth/logout', { token }),

  listItems: (token: string) => request<{ items: StoreItemJson[] }>('GET', '/store/items', { token }),

  listInventory: (token: string) => request<{ items: StoreItemJson[] }>('GET', '/inventory', { token }),

  buy: (token: string, itemId: number) =>
    request<{ newBalance: number; inventory: StoreItemJson[] }>('POST', '/store/buy', { token, body: { itemId } }),
};
