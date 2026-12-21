import { createHmac, timingSafeEqual } from 'node:crypto';

const API_BASE = 'https://api.tranzak.co/api/gateway/v1';

export type TranzakMethod = 'moncash' | 'natcash' | 'card';

export interface TranzakPayment {
  transaction_id: string;
  amount: string | number;
  currency: string;
  status: string;
  payment_url?: string;
  reference?: string;
}

export interface CreateTranzakPaymentInput {
  amountGdes: number;
  paymentMethod: TranzakMethod;
  customerName: string;
  customerEmail?: string;
  reference: string;
  description: string;
  metadata: Record<string, string>;
}

function object(value: unknown): Record<string, unknown> {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
    ? value as Record<string, unknown>
    : {};
}

/** Tranzak retourne les montants en chaînes décimales. Pas de comparaison flottante. */
export function amountToMinor(value: unknown): number | null {
  if (typeof value !== 'string' && typeof value !== 'number') return null;
  const match = /^(\d+)(?:\.(\d{1,2}))?$/.exec(String(value));
  if (!match) return null;
  const whole = Number(match[1]);
  const fraction = Number((match[2] ?? '').padEnd(2, '0'));
  const result = whole * 100 + fraction;
  return Number.isSafeInteger(result) ? result : null;
}

export function verifyTranzakSignature(rawBody: Buffer, signature: string, secret: string): boolean {
  if (!/^[a-f0-9]{64}$/i.test(signature) || !secret) return false;
  const expected = createHmac('sha256', secret).update(rawBody).digest();
  const supplied = Buffer.from(signature, 'hex');
  return supplied.length === expected.length && timingSafeEqual(expected, supplied);
}

export class TranzakClient {
  private readonly apiKey: string;
  private readonly request: typeof fetch;

  constructor(apiKey: string, request: typeof fetch = fetch) {
    if (!apiKey.startsWith('tk_test_')) {
      throw new Error('Seules les clés Tranzak de test tk_test_ sont autorisées dans cette intégration initiale');
    }
    this.apiKey = apiKey;
    this.request = request;
  }

  private async call(path: string, init: RequestInit = {}): Promise<Record<string, unknown>> {
    const response = await this.request(`${API_BASE}${path}`, {
      ...init,
      headers: {
        Accept: 'application/json',
        'Content-Type': 'application/json',
        'X-Api-Key': this.apiKey,
        ...init.headers,
      },
      signal: AbortSignal.timeout(12_000),
    });
    const payload = object(await response.json().catch(() => null));
    if (!response.ok || payload['success'] === false) {
      const code = typeof payload['error'] === 'string' ? payload['error'] : 'provider_error';
      throw new Error(`Tranzak ${response.status}: ${code}`);
    }
    return payload;
  }

  async createPayment(input: CreateTranzakPaymentInput): Promise<TranzakPayment> {
    if (!Number.isSafeInteger(input.amountGdes) || input.amountGdes < 1) {
      throw new Error('Montant Tranzak invalide');
    }
    // Tranzak's hosted checkout is required for cards: /payments returns widget
    // secrets, while /checkout-sessions returns a hosted payment_url suitable for Android.
    const isCard = input.paymentMethod === 'card';
    const payload = await this.call(isCard ? '/checkout-sessions' : '/payments', {
      method: 'POST',
      ...(isCard ? { headers: { 'Idempotency-Key': input.reference } } : {}),
      body: JSON.stringify({
        amount: input.amountGdes,
        currency: 'HTG',
        payment_method: input.paymentMethod,
        customer_name: input.customerName,
        ...(input.customerEmail ? { customer_email: input.customerEmail } : {}),
        reference: input.reference,
        description: input.description,
        metadata: input.metadata,
      }),
    });
    const transactionId = payload['transaction_id'];
    const amount = payload['amount'];
    const currency = payload['currency'];
    const status = payload['status'];
    if (typeof transactionId !== 'string' ||
        (typeof amount !== 'string' && typeof amount !== 'number') ||
        typeof currency !== 'string' || typeof status !== 'string') {
      throw new Error('Réponse Tranzak incomplète');
    }
    return {
      transaction_id: transactionId,
      amount,
      currency,
      status,
      ...(typeof payload['payment_url'] === 'string' ? { payment_url: payload['payment_url'] } : {}),
      reference: typeof payload['reference'] === 'string' ? payload['reference'] : input.reference,
    };
  }

  async retrieveByReference(reference: string): Promise<TranzakPayment> {
    if (!/^MH-[A-F0-9]{32}$/.test(reference)) throw new Error('Référence de paiement MoviesHub invalide');
    const envelope = await this.call(`/payments/reference/${encodeURIComponent(reference)}`);
    const payload = object(envelope['data'] ?? envelope);
    if (typeof payload['transaction_id'] !== 'string' ||
        typeof payload['amount'] !== 'string' ||
        typeof payload['currency'] !== 'string' ||
        typeof payload['status'] !== 'string') {
      throw new Error('Réponse de recherche Tranzak incomplète');
    }
    return {
      transaction_id: payload['transaction_id'],
      amount: payload['amount'],
      currency: payload['currency'],
      status: payload['status'],
      ...(typeof payload['payment_url'] === 'string' ? { payment_url: payload['payment_url'] } : {}),
      ...(typeof payload['reference'] === 'string' ? { reference: payload['reference'] } : {}),
    };
  }

  async retrievePayment(transactionId: string): Promise<TranzakPayment> {
    if (!/^\d{5,30}$/.test(transactionId)) throw new Error('Identifiant de transaction Tranzak invalide');
    const envelope = await this.call(`/payments/${encodeURIComponent(transactionId)}`);
    const payload = object(envelope['data'] ?? envelope);
    if (typeof payload['transaction_id'] !== 'string' ||
        typeof payload['amount'] !== 'string' ||
        typeof payload['currency'] !== 'string' ||
        typeof payload['status'] !== 'string') {
      throw new Error('Réponse de vérification Tranzak incomplète');
    }
    return {
      transaction_id: payload['transaction_id'],
      amount: payload['amount'],
      currency: payload['currency'],
      status: payload['status'],
      ...(typeof payload['reference'] === 'string' ? { reference: payload['reference'] } : {}),
    };
  }
}

export function parseTranzakWebhook(rawBody: Buffer): {
  event: string;
  transactionId: string;
  amountMinor: number;
  currency: string;
  status: string;
  reference: string;
} | null {
  let decoded: unknown;
  try { decoded = JSON.parse(rawBody.toString('utf8')); } catch { return null; }
  const root = object(decoded);
  const data = object(root['data']);
  const transactionId = data['transaction_id'];
  const amountMinor = amountToMinor(data['amount']);
  const currency = data['currency'];
  const status = data['status'];
  const reference = data['reference'];
  const event = root['event'];
  if (typeof event !== 'string' || typeof transactionId !== 'string' ||
      amountMinor === null || typeof currency !== 'string' ||
      typeof status !== 'string' || typeof reference !== 'string') return null;
  return { event, transactionId, amountMinor, currency, status, reference };
}
