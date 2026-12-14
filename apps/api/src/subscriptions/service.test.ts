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
