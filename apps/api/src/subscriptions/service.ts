import { ConflictError, NotFoundError, ValidationError } from '@movieshub/shared';
import type { PrismaClient } from '@prisma/client';

export const SUBSCRIPTION_PLANS = {
  BASIC: { name: 'Basic', priceGdes: 500, maxDevices: 1, simultaneousDownloads: false },
  INTERMEDIATE: { name: 'Intermédiaire', priceGdes: 850, maxDevices: 1, simultaneousDownloads: true },
  ULTRA: { name: 'Ultra', priceGdes: 1000, maxDevices: 2, simultaneousDownloads: true },
} as const;

export type PlanCode = keyof typeof SUBSCRIPTION_PLANS;

export function addCalendarMonth(from: Date): Date {
  const result = new Date(from);
  const day = result.getUTCDate();
  result.setUTCDate(1);
  result.setUTCMonth(result.getUTCMonth() + 1);
  const lastDay = new Date(Date.UTC(result.getUTCFullYear(), result.getUTCMonth() + 1, 0)).getUTCDate();
  result.setUTCDate(Math.min(day, lastDay));
  return result;
}

export function planAllowsSession(plan: PlanCode, selectedSessionIds: readonly string[], sessionId: string): boolean {
  return selectedSessionIds.includes(sessionId) && selectedSessionIds.length <= SUBSCRIPTION_PLANS[plan].maxDevices;
}

/**
 * Le service ne reçoit jamais un statut de paiement venant du navigateur.
 * activateFromVerifiedPayment est réservé au traitement serveur après vérification Tranzak.
 */
export class SubscriptionService {
  private readonly db: PrismaClient;
  private readonly now: () => Date;

  constructor(db: PrismaClient, now: () => Date = () => new Date()) {
    this.db = db;
    this.now = now;
  }

  async summary(userId: string, sessionId: string) {
    const now = this.now();
    await this.db.subscription.updateMany({
      where: { userId, status: 'ACTIVE', expiresAt: { lte: now } },
      data: { status: 'EXPIRED' },
    });
    const subscription = await this.db.subscription.findFirst({
      where: { userId, status: 'ACTIVE', expiresAt: { gt: now } },
      orderBy: { expiresAt: 'desc' },
      include: { devices: true },
    });
    const sessions = await this.db.session.findMany({
      where: { userId, revokedAt: null, expiresAt: { gt: now } },
      orderBy: { lastUsedAt: 'desc' },
      select: { id: true, deviceName: true, platform: true, createdAt: true, lastUsedAt: true },
    });
    if (!subscription) {
      return {
        plans: SUBSCRIPTION_PLANS,
        subscription: null,
        benefits: { adsDisabled: false, simultaneousDownloads: false, deviceAllowed: false },
        devices: sessions.map((s) => ({ ...s, selected: false, current: s.id === sessionId })),
      };
    }
    const config = SUBSCRIPTION_PLANS[subscription.plan as PlanCode];
    const selected = subscription.devices.map((d) => d.sessionId);
    const deviceAllowed = planAllowsSession(subscription.plan as PlanCode, selected, sessionId);
    return {
      plans: SUBSCRIPTION_PLANS,
      subscription: {
        id: subscription.id,
        plan: subscription.plan,
        name: config.name,
        priceGdes: config.priceGdes,
        status: subscription.status,
        startedAt: subscription.startedAt,
        expiresAt: subscription.expiresAt,
        maxDevices: config.maxDevices,
      },
      benefits: {
        adsDisabled: deviceAllowed,
        simultaneousDownloads: deviceAllowed && config.simultaneousDownloads,
        deviceAllowed,
      },
      devices: sessions.map((s) => ({ ...s, selected: selected.includes(s.id), current: s.id === sessionId })),
    };
  }

  async setDevices(userId: string, sessionId: string, requestedIds: string[]) {
    const subscription = await this.db.subscription.findFirst({
      where: { userId, status: 'ACTIVE', expiresAt: { gt: this.now() } },
    });
    if (!subscription) throw new NotFoundError('Aucun abonnement actif');
    const config = SUBSCRIPTION_PLANS[subscription.plan as PlanCode];
    const ids = [...new Set(requestedIds)];
    if (ids.length !== requestedIds.length || ids.length < 1 || ids.length > config.maxDevices) {
      throw new ValidationError(`Sélectionnez entre 1 et ${config.maxDevices} appareil(s)`);
    }
    const sessions = await this.db.session.findMany({
      where: { id: { in: ids }, userId, revokedAt: null, expiresAt: { gt: this.now() } },
      select: { id: true },
    });
    if (sessions.length !== ids.length) throw new ValidationError('Un appareil sélectionné n’est plus connecté ou n’appartient pas à ce compte');
    if (!ids.includes(sessionId)) throw new ValidationError('Gardez l’appareil actuellement utilisé dans la sélection pour confirmer le changement');
    await this.db.$transaction(async (tx) => {
      await tx.subscriptionDevice.deleteMany({ where: { subscriptionId: subscription.id } });
      await tx.subscriptionDevice.createMany({
        data: ids.map((id) => ({ subscriptionId: subscription.id, sessionId: id })),
      });
    });
    return this.summary(userId, sessionId);
  }

  /** UID public du compte connecté : jamais l'UUID interne. */
  async accountUid(userId: string): Promise<{ uid: string }> {
    const user = await this.db.user.findUnique({ where: { id: userId }, select: { uid: true } });
    if (!user) throw new NotFoundError('Compte introuvable');
    return { uid: user.uid };
  }

  /**
   * Prévalidation d'un cadeau : aucun paiement ne doit être créé avant ce contrôle.
   * Le bénéficiaire doit exister, être actif et ne posséder aucun abonnement actif.
   */
  async validateGiftRecipient(recipientUid: string, purchaserUserId: string) {
    const normalizedUid = recipientUid.trim();
    if (!normalizedUid || normalizedUid.length > 64) throw new ValidationError('UID invalide');
    const recipient = await this.db.user.findFirst({
      where: { uid: { equals: normalizedUid, mode: 'insensitive' } },
      select: { id: true, uid: true, displayName: true, status: true },
    });
    if (!recipient || recipient.status !== 'ACTIVE') throw new NotFoundError('Aucun compte actif ne correspond à cet UID');
    if (recipient.id === purchaserUserId) throw new ValidationError('Vous ne pouvez pas vous offrir un abonnement à vous-même');
    const now = this.now();
    const active = await this.db.subscription.findFirst({
      where: { userId: recipient.id, status: 'ACTIVE', expiresAt: { gt: now } },
      select: { id: true },
    });
    if (active) throw new ConflictError('Cet utilisateur possède déjà un abonnement actif. Le cadeau est refusé et aucun paiement ne doit être lancé.');
    return { recipient: { uid: recipient.uid, displayName: recipient.displayName }, eligible: true as const };
  }

  async activateFromVerifiedPayment(input: {
    userId: string;
    sessionId?: string;
    rejectIfActive?: boolean;
    plan: PlanCode;
    provider: string;
    providerTransactionId: string;
    amountMinor: number;
    currency: 'HTG';
  }) {
    const config = SUBSCRIPTION_PLANS[input.plan];
    if (!config) throw new ValidationError('Plan inconnu');
    if (input.currency !== 'HTG' || input.amountMinor !== config.priceGdes * 100) {
      throw new ConflictError('Le montant vérifié ne correspond pas au tarif du forfait');
    }
    const existing = await this.db.paymentTransaction.findUnique({
      where: { provider_providerTransactionId: { provider: input.provider, providerTransactionId: input.providerTransactionId } },
      include: { subscription: true },
    });
    if (existing?.status === 'SUCCEEDED' && existing.verifiedAt && existing.subscription) {
      return existing.subscription;
    }
    if (existing && (existing.status !== 'PENDING' || existing.subscriptionPlan !== input.plan ||
      existing.recipientUserId !== input.userId || existing.amountMinor !== input.amountMinor ||
      existing.currency !== input.currency)) {
      throw new ConflictError('Cette transaction ne correspond pas à cet achat Premium');
    }

    const now = this.now();
    return this.db.$transaction(async (tx) => {
      // Serialize purchases for the same beneficiary to prevent concurrent gifts.
      await tx.$queryRaw`SELECT "id" FROM "User" WHERE "id" = ${input.userId}::uuid FOR UPDATE`;
      const currentPayment = await tx.paymentTransaction.findUnique({
        where: { provider_providerTransactionId: { provider: input.provider, providerTransactionId: input.providerTransactionId } },
        include: { subscription: true },
      });
      if (currentPayment?.status === 'SUCCEEDED' && currentPayment.verifiedAt && currentPayment.subscription) {
        return currentPayment.subscription;
      }
      const active = await tx.subscription.findFirst({
        where: { userId: input.userId, status: 'ACTIVE', expiresAt: { gt: now } },
        orderBy: { expiresAt: 'desc' },
      });
      if (input.rejectIfActive && active) {
        throw new ConflictError('Cet utilisateur possède déjà un abonnement actif. Le cadeau ne peut pas être activé.');
      }
      const samePlan = active?.plan === input.plan;
      const start = samePlan && active ? active.expiresAt : now;
      const expiresAt = addCalendarMonth(start);
      if (active && !samePlan) {
        await tx.subscription.update({ where: { id: active.id }, data: { status: 'CANCELLED', cancelledAt: now } });
      }
      const subscription = samePlan && active
        ? await tx.subscription.update({ where: { id: active.id }, data: { expiresAt } })
        : await tx.subscription.create({
            data: {
              userId: input.userId,
              plan: input.plan,
              status: 'ACTIVE',
              startedAt: now,
              expiresAt,
              ...(input.sessionId ? { devices: { create: { sessionId: input.sessionId } } } : {}),
            },
          });
      if (currentPayment ?? existing) {
        await tx.paymentTransaction.update({
          where: { id: (currentPayment ?? existing)!.id },
          data: { subscriptionId: subscription.id, status: 'SUCCEEDED', verifiedAt: now },
        });
      } else {
        await tx.paymentTransaction.create({
          data: {
            donationId: null,
            subscriptionId: subscription.id,
            provider: input.provider,
            providerTransactionId: input.providerTransactionId,
            status: 'SUCCEEDED',
            amountMinor: input.amountMinor,
            currency: input.currency,
            verifiedAt: now,
            purchaserUserId: input.userId,
            recipientUserId: input.userId,
            subscriptionPlan: input.plan,
          },
        });
      }
      return subscription;
    });
  }
}
