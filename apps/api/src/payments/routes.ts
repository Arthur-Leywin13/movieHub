import { ValidationError } from '@movieshub/shared';
import type { ActorResolver } from '../auth/actor.ts';
import type { Router } from '../http/router.ts';
import type { Handler } from '../http/types.ts';
import { asObject } from '../http/validation.ts';
import type { PlanCode } from '../subscriptions/service.ts';
import type { SubscriptionPaymentService } from './service.ts';

const PLANS = ['BASIC', 'INTERMEDIATE', 'ULTRA'] as const;
const METHODS = ['moncash', 'natcash', 'card'] as const;

export function registerSubscriptionPaymentRoutes(
  router: Router,
  deps: { service: SubscriptionPaymentService; actors: ActorResolver },
): void {
  const on = (method: string, path: string, handler: Handler): void => void router.add(method, path, handler);

  on('POST', '/me/subscription/purchases', async (req) => {
    const actor = await deps.actors.user(req);
    const body = asObject(req.body);
    const plan = body['plan'];
    const paymentMethod = body['paymentMethod'];
    const recipientUid = body['recipientUid'];
    if (typeof plan !== 'string' || !(PLANS as readonly string[]).includes(plan)) {
      throw new ValidationError('plan doit être BASIC, INTERMEDIATE ou ULTRA');
    }
    if (typeof paymentMethod !== 'string' || !(METHODS as readonly string[]).includes(paymentMethod)) {
      throw new ValidationError('paymentMethod doit être moncash, natcash ou card');
    }
    if (recipientUid !== undefined && typeof recipientUid !== 'string') {
      throw new ValidationError('recipientUid doit être une chaîne');
    }
    return {
      status: 201,
      body: await deps.service.start(actor.userId, actor.sessionId, {
        plan: plan as PlanCode,
        paymentMethod: paymentMethod as 'moncash' | 'natcash' | 'card',
        ...(typeof recipientUid === 'string' ? { recipientUid } : {}),
      }),
    };
  });

  on('GET', '/me/subscription/purchases/:reference', async (req) => {
    const actor = await deps.actors.user(req);
    const reference = req.params['reference'] ?? '';
    return { status: 200, body: await deps.service.purchaseStatus(actor.userId, reference) };
  });

  on('POST', '/webhooks/tranzak', async (req) => {
    const signature = req.headers['x-tranzak-signature'] ?? '';
    const result = await deps.service.handleWebhook(req.rawBody ?? Buffer.alloc(0), signature);
    return { status: result.status, body: result.body };
  });
}
