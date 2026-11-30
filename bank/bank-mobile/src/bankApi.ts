export type Preview = {
  paymentId: string;
  recipient: string;
  amountRsd: number;
  availableRsd: number;
  expiresAt: string;
};

export type PaymentResult = {
  status: 'SUCCESS' | 'FAILED';
  globalTransactionId: string;
};

export class BankError extends Error {
  constructor(public readonly status: number) {
    super(`HTTP ${status}`);
  }
}

async function request<T>(path: string, options: { token?: string; body?: object; method?: 'POST' | 'GET' } = {}): Promise<T> {
  const origin = process.env.EXPO_PUBLIC_BANK_URL?.replace(/\/+$/, '');
  if (!origin?.startsWith('https://')) throw new Error('HTTPS konfiguracija banke nedostaje.');

  const headers: Record<string, string> = {};
  if (options.token) headers.Authorization = `Bearer ${options.token}`;
  if (options.body) headers['Content-Type'] = 'application/json';

  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 10000);
  try {
    const result = await fetch(`${origin}/api/mobile${path}`, {
      method: options.method ?? (options.body ? 'POST' : 'GET'),
      headers,
      body: options.body ? JSON.stringify(options.body) : undefined,
      signal: controller.signal,
    });
    if (!result.ok) throw new BankError(result.status);
    return result.status === 204 ? undefined as T : await result.json() as T;
  } finally {
    clearTimeout(timeout);
  }
}

export const bankApi = {
  login: (username: string, password: string) =>
    request<{ token: string }>('/auth/login', { body: { username, password } }),
  logout: (token: string) => request<void>('/auth/logout', { token, method: 'POST' }),
  resolve: (token: string, content: string) => request<Preview>('/qr/resolve', { token, body: { content } }),
  confirm: (token: string, id: string, content: string) =>
    request<PaymentResult>(`/payments/${encodeURIComponent(id)}/confirm`, { token, body: { content } }),
  status: (token: string, id: string) =>
    request<PaymentResult>(`/payments/${encodeURIComponent(id)}`, { token }),
};
