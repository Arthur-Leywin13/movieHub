import { test } from 'node:test';
import assert from 'node:assert/strict';
import { addCalendarMonth, planAllowsSession, SUBSCRIPTION_PLANS } from './service.ts';

test('les tarifs et limites correspondent aux trois offres', () => {
  assert.equal(SUBSCRIPTION_PLANS.BASIC.priceGdes, 500);
  assert.equal(SUBSCRIPTION_PLANS.INTERMEDIATE.priceGdes, 850);
  assert.equal(SUBSCRIPTION_PLANS.ULTRA.priceGdes, 1000);
  assert.equal(SUBSCRIPTION_PLANS.ULTRA.maxDevices, 2);
});

test('un droit est lié aux sessions sélectionnées, pas au compte entier', () => {
  assert.equal(planAllowsSession('BASIC', ['session-a'], 'session-a'), true);
  assert.equal(planAllowsSession('BASIC', ['session-a'], 'session-b'), false);
  assert.equal(planAllowsSession('ULTRA', ['session-a', 'session-b'], 'session-b'), true);
  assert.equal(planAllowsSession('ULTRA', ['session-a', 'session-b'], 'session-c'), false);
  assert.equal(planAllowsSession('ULTRA', ['a', 'b', 'c'], 'a'), false);
});

test('un mois est ajouté sans déborder les fins de mois', () => {
  assert.equal(addCalendarMonth(new Date('2026-01-31T12:00:00.000Z')).toISOString(), '2026-02-28T12:00:00.000Z');
  assert.equal(addCalendarMonth(new Date('2026-01-15T12:00:00.000Z')).toISOString(), '2026-02-15T12:00:00.000Z');
});

test('la recherche d’un UID est insensible à la casse pour les comptes anciens et nouveaux', async () => {
  const { SubscriptionService } = await import('./service.ts');
  let receivedWhere: unknown;
  const db = {
    user: {
      findFirst: async (args: { where: { uid: { equals: string; mode: string } } }) => {
        receivedWhere = args.where;
        return { id: 'recipient-id', uid: 'mh-AbCd1234', displayName: 'Recipient', status: 'ACTIVE' };
      },
    },
    subscription: { findFirst: async () => null },
  };
  const service = new SubscriptionService(db as never, () => new Date('2026-12-14T12:00:00.000Z'));
  const result = await service.validateGiftRecipient('MH-aBcD1234', 'buyer-id');
  assert.deepEqual(receivedWhere, { uid: { equals: 'MH-aBcD1234', mode: 'insensitive' } });
  assert.equal(result.recipient.uid, 'mh-AbCd1234');
  assert.equal(result.eligible, true);
});

test('la prévalidation cadeau refuse un bénéficiaire qui a déjà un abonnement actif', async () => {
  const { SubscriptionService } = await import('./service.ts');
  const db = {
    user: {
      findFirst: async () => ({ id: 'recipient-id', uid: 'MH-123456789ABC', displayName: 'Recipient', status: 'ACTIVE' }),
    },
    subscription: { findFirst: async () => ({ id: 'active-subscription' }) },
  };
  const service = new SubscriptionService(db as never, () => new Date('2026-12-14T12:00:00.000Z'));
  await assert.rejects(
    () => service.validateGiftRecipient('MH-123456789ABC', 'buyer-id'),
    /déjà un abonnement actif/,
  );
});
