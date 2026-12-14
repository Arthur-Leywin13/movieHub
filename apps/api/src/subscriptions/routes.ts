import { ValidationError } from '@movieshub/shared';
import type { ActorResolver } from '../auth/actor.ts';
import type { Router } from '../http/router.ts';
import type { Handler } from '../http/types.ts';
import { asObject } from '../http/validation.ts';
import type { SubscriptionService } from './service.ts';

export function registerSubscriptionRoutes(router: Router, deps: { service: SubscriptionService; actors: ActorResolver }): void {
  const on = (method: string, path: string, handler: Handler): void => void router.add(method, path, handler);
  on('GET', '/me/uid', async (req) => {
    const actor = await deps.actors.user(req);
    return { status: 200, body: await deps.service.accountUid(actor.userId) };
  });
  on('POST', '/me/subscription/gifts/validate', async (req) => {
    const actor = await deps.actors.user(req);
    const body = asObject(req.body);
    const recipientUid = body['recipientUid'];
    if (typeof recipientUid !== 'string') throw new ValidationError('recipientUid est obligatoire');
    return { status: 200, body: await deps.service.validateGiftRecipient(recipientUid, actor.userId) };
  });
  on('GET', '/me/subscription', async (req) => {
    const actor = await deps.actors.user(req);
    return { status: 200, body: await deps.service.summary(actor.userId, actor.sessionId) };
  });
  on('PUT', '/me/subscription/devices', async (req) => {
    const actor = await deps.actors.user(req);
    const body = asObject(req.body);
    const raw = body['sessionIds'];
    if (!Array.isArray(raw) || raw.length < 1 || raw.some((v) => typeof v !== 'string')) {
      throw new ValidationError('sessionIds doit être une liste non vide');
    }
    return { status: 200, body: await deps.service.setDevices(actor.userId, actor.sessionId, raw as string[]) };
  });
}
