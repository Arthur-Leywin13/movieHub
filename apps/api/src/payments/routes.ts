import { AppError, ValidationError } from '@movieshub/shared';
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
  deps: { service?: SubscriptionPaymentService; actors: ActorResolver },
): void {
  const on = (method: string, path: string, handler: Handler): void => void router.add(method, path, handler);

  on('POST', '/me/subscription/purchases', async (req) => {
    if (!deps.service) throw new AppError('INTERNAL_ERROR', 503, 'Paiements indisponibles : configure TRANZAK_API_KEY et TRANZAK_WEBHOOK_SECRET sur le serveur.');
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
    if (!deps.service) throw new AppError('INTERNAL_ERROR', 503, 'Vérification des paiements indisponible : configure les identifiants Tranzak sur le serveur.');
    const actor = await deps.actors.user(req);
    const reference = req.params['reference'] ?? '';
    return { status: 200, body: await deps.service.purchaseStatus(actor.userId, reference) };
  });

  on('POST', '/webhooks/tranzak', async (req) => {
    if (!deps.service) throw new AppError('INTERNAL_ERROR', 503, 'Webhook Tranzak non configuré.');
    const signature = req.headers['x-tranzak-signature'] ?? '';
    const result = await deps.service.handleWebhook(req.rawBody ?? Buffer.alloc(0), signature);
    return { status: result.status, body: result.body };
  });
}
