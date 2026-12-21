import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createHmac } from 'node:crypto';
import {
  amountToMinor,
  parseTranzakWebhook,
  TranzakClient,
  verifyTranzakSignature,
} from './tranzak.ts';

test('convertit les montants Tranzak en unités mineures sans flottants', () => {
  assert.equal(amountToMinor('500.00'), 50000);
  assert.equal(amountToMinor('850'), 85000);
  assert.equal(amountToMinor('12.5'), 1250);
  assert.equal(amountToMinor('1.234'), null);
  assert.equal(amountToMinor('-5'), null);
});

test('vérifie la signature HMAC-SHA256 sur les octets bruts', () => {
  const raw = Buffer.from('{"event":"payment.success"}');
  const secret = 'webhook-test-secret';
  const signature = createHmac('sha256', secret).update(raw).digest('hex');
  assert.equal(verifyTranzakSignature(raw, signature, secret), true);
  assert.equal(verifyTranzakSignature(Buffer.from('{}'), signature, secret), false);
  assert.equal(verifyTranzakSignature(raw, 'bad-signature', secret), false);
});

test('analyse uniquement les champs essentiels d’un webhook Tranzak', () => {
  const raw = Buffer.from(JSON.stringify({
    event: 'payment.success',
    data: {
      transaction_id: '17843268616389',
      amount: '500.00',
      currency: 'HTG',
      status: 'completed',
      reference: 'MH-order-1',
    },
  }));
  assert.deepEqual(parseTranzakWebhook(raw), {
    event: 'payment.success',
    transactionId: '17843268616389',
    amountMinor: 50000,
    currency: 'HTG',
    status: 'completed',
    reference: 'MH-order-1',
  });
  assert.equal(parseTranzakWebhook(Buffer.from('{broken')), null);
});

test('refuse les clés live et crée un paiement en HTG avec la clé côté serveur', async () => {
  assert.throws(() => new TranzakClient('tk_live_not-allowed'), /tk_test_/);
  let sent: RequestInit | undefined;
  const client = new TranzakClient('tk_test_example', async (_input, init) => {
    sent = init;
    return new Response(JSON.stringify({
      success: true,
      transaction_id: '17843268616389',
      amount: '500.00',
      currency: 'HTG',
      status: 'processing',
      payment_url: 'https://checkout.example/pay',
    }), { status: 201, headers: { 'content-type': 'application/json' } });
  });
  const payment = await client.createPayment({
    amountGdes: 500,
    paymentMethod: 'moncash',
    customerName: 'Test User',
    reference: 'MH-order-1',
    description: 'MoviesHub Basic',
    metadata: { order_id: 'order-1' },
  });
  assert.equal(payment.transaction_id, '17843268616389');
  assert.equal(payment.payment_url, 'https://checkout.example/pay');
  assert.equal((sent?.headers as Record<string, string>)['X-Api-Key'], 'tk_test_example');
  assert.match(String(sent?.body), /"currency":"HTG"/);
});


test('crée un checkout hébergé Tranzak pour Visa/Mastercard sans exposer de données de carte', async () => {
  let requestUrl = '';
  let sent: RequestInit | undefined;
  const client = new TranzakClient('tk_test_example', async (input, init) => {
    requestUrl = String(input);
    sent = init;
    return new Response(JSON.stringify({
      success: true,
      session_id: 'cs_test_123456789',
      transaction_id: '17843268616389',
      status: 'pending',
      payment_method: 'card',
      amount: 1000,
      currency: 'HTG',
      reference: 'MH-0123456789ABCDEF0123456789ABCDEF',
      payment_url: 'https://tranzak.co/commerce/pay/test-session',
      test_mode: true,
    }), { status: 201, headers: { 'content-type': 'application/json' } });
  });

  const payment = await client.createPayment({
    amountGdes: 1000,
    paymentMethod: 'card',
    customerName: 'Test User',
    customerEmail: 'test@example.com',
    reference: 'MH-0123456789ABCDEF0123456789ABCDEF',
    description: 'MoviesHub Premium Ultra',
    metadata: { plan: 'ULTRA' },
  });

  assert.equal(requestUrl, 'https://api.tranzak.co/api/gateway/v1/checkout-sessions');
  assert.equal(payment.transaction_id, '17843268616389');
  assert.equal(payment.amount, 1000);
  assert.equal(payment.currency, 'HTG');
  assert.equal(payment.payment_url, 'https://tranzak.co/commerce/pay/test-session');
  assert.equal((sent?.headers as Record<string, string>)['Idempotency-Key'], 'MH-0123456789ABCDEF0123456789ABCDEF');
  assert.match(String(sent?.body), /"payment_method":"card"/);
  assert.doesNotMatch(String(sent?.body), /card_number|cvv|client_secret/);
});
