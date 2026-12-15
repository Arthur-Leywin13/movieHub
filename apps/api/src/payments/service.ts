import { randomUUID } from 'node:crypto';
import { ConflictError, NotFoundError, ValidationError } from '@movieshub/shared';
import type { PrismaClient } from '@prisma/client';
import type { SubscriptionService } from '../subscriptions/service.ts';
import { SUBSCRIPTION_PLANS, type PlanCode } from '../subscriptions/service.ts';
import {
  amountToMinor,
  parseTranzakWebhook,
  TranzakClient,
  verifyTranzakSignature,
  type TranzakMethod,
} from './tranzak.ts';

const PROVIDER = 'TRANZAK';

export class SubscriptionPaymentService {
  private readonly db: PrismaClient;
  private readonly subscriptions: SubscriptionService;
  private readonly tranzak: TranzakClient;
  private readonly webhookSecret: string;

  constructor(db: PrismaClient, subscriptions: SubscriptionService, tranzak: TranzakClient, webhookSecret: string) {
    this.db = db;
    this.subscriptions = subscriptions;
    this.tranzak = tranzak;
    this.webhookSecret = webhookSecret;
  }

  async start(userId: string, sessionId: string, input: {
    plan: PlanCode;
    paymentMethod: TranzakMethod;
    recipientUid?: string;
  }) {
    const config = SUBSCRIPTION_PLANS[input.plan];
    if (!config) throw new ValidationError('Forfait Premium invalide');
    if (!['moncash', 'natcash', 'card'].includes(input.paymentMethod)) {
      throw new ValidationError('Choisissez MonCash, NatCash ou carte bancaire');
    }

    const purchaser = await this.db.user.findUnique({
      where: { id: userId },
      select: { id: true, displayName: true, email: true, status: true },
    });
    if (!purchaser || purchaser.status !== 'ACTIVE') throw new NotFoundError('Compte acheteur introuvable');

    let recipientId = purchaser.id;
    let recipientUid = '';
    let recipientName = purchaser.displayName;
    if (input.recipientUid?.trim()) {
      const eligible = await this.subscriptions.validateGiftRecipient(input.recipientUid, purchaser.id);
      const recipient = await this.db.user.findUnique({
        where: { uid: eligible.recipient.uid },
        select: { id: true, uid: true, displayName: true },
      });
      if (!recipient) throw new NotFoundError('Bénéficiaire introuvable');
      recipientId = recipient.id;
      recipientUid = recipient.uid;
      recipientName = recipient.displayName;
    } else {
      recipientUid = (await this.db.user.findUniqueOrThrow({
        where: { id: purchaser.id }, select: { uid: true },
      })).uid;
      // Existing subscribers may renew or change their own plan; gift recipients are checked strictly below.
    }

    const reference = `MH-${randomUUID().replaceAll('-', '').toUpperCase()}`;
    const amountMinor = config.priceGdes * 100;
    const transaction = await this.db.$transaction(async (tx) => {
      // Serialize checkout creation for a beneficiary; a gift blocks self-purchase briefly
      // until it succeeds/fails or its 15-minute pending window expires.
      await tx.$queryRaw`SELECT "id" FROM "User" WHERE "id" = ${recipientId}::uuid FOR UPDATE`;
      const now = new Date();
      if (recipientId !== purchaser.id) {
        const active = await tx.subscription.findFirst({
          where: { userId: recipientId, status: 'ACTIVE', expiresAt: { gt: now } },
          select: { id: true },
        });
        if (active) throw new ConflictError('Cet utilisateur possède déjà un abonnement actif. Aucun paiement n’a été lancé.');
        const pendingGift = await tx.paymentTransaction.findFirst({
          where: {
            recipientUserId: recipientId,
            purchaserUserId: { not: recipientId },
            status: 'PENDING',
            createdAt: { gt: new Date(now.getTime() - 15 * 60_000) },
          },
          select: { id: true },
        });
        if (pendingGift) throw new ConflictError('Un cadeau Premium est déjà en attente pour cet utilisateur. Réessayez plus tard.');
      } else {
        const pendingGift = await tx.paymentTransaction.findFirst({
          where: {
            recipientUserId: recipientId,
            purchaserUserId: { not: recipientId },
            status: 'PENDING',
            createdAt: { gt: new Date(now.getTime() - 15 * 60_000) },
          },
          select: { id: true },
        });
        if (pendingGift) throw new ConflictError('Un cadeau Premium est en attente pour votre compte. Attendez sa confirmation avant un autre achat.');
      }
      return tx.paymentTransaction.create({
        data: {
          provider: PROVIDER,
          providerTransactionId: `pending:${reference}`,
          reference,
          purchaserUserId: purchaser.id,
          purchaserSessionId: sessionId,
          recipientUserId: recipientId,
          subscriptionPlan: input.plan,
          paymentMethod: input.paymentMethod,
          status: 'PENDING',
          amountMinor,
          currency: 'HTG',
        },
      });
    });

    try {
      const payment = await this.tranzak.createPayment({
        amountGdes: config.priceGdes,
        paymentMethod: input.paymentMethod,
        customerName: purchaser.displayName,
        customerEmail: purchaser.email,
        reference,
        description: `MoviesHub Premium ${config.name}${recipientId === purchaser.id ? '' : ' - cadeau'}`,
        metadata: {
          payment_transaction_id: transaction.id,
          purchaser_uid: (await this.db.user.findUniqueOrThrow({ where: { id: purchaser.id }, select: { uid: true } })).uid,
          recipient_uid: recipientUid,
          plan: input.plan,
        },
      });
      if (amountToMinor(payment.amount) !== amountMinor || payment.currency !== 'HTG') {
        throw new ConflictError('Le montant retourné par Tranzak ne correspond pas au forfait');
      }
      if (!payment.payment_url || new URL(payment.payment_url).protocol !== 'https:') {
        throw new ConflictError('Tranzak n’a pas retourné de lien de paiement HTTPS valide');
      }
      await this.db.paymentTransaction.update({
        where: { id: transaction.id },
        data: { providerTransactionId: payment.transaction_id, paymentUrl: payment.payment_url },
      });
      return {
        reference,
        transactionId: payment.transaction_id,
        paymentUrl: payment.payment_url,
        amountGdes: config.priceGdes,
        currency: 'HTG',
        plan: input.plan,
        recipient: { uid: recipientUid, displayName: recipientName },
        status: 'PENDING',
      };
    } catch (error) {
      await this.db.paymentTransaction.update({
        where: { id: transaction.id },
        data: { status: 'PENDING', failureReason: 'provider_outcome_unknown' },
      });
      throw error;
    }
  }

  async purchaseStatus(userId: string, reference: string) {
    const transaction = await this.db.paymentTransaction.findFirst({
      where: { reference, purchaserUserId: userId, provider: PROVIDER },
      include: { recipient: { select: { uid: true, displayName: true } } },
    });
    if (!transaction) throw new NotFoundError('Achat Premium introuvable');

    if (transaction.status === 'PENDING') {
      const payment = transaction.providerTransactionId.startsWith('pending:')
        ? await this.tranzak.retrieveByReference(reference)
        : await this.tranzak.retrievePayment(transaction.providerTransactionId);
      if (payment.reference !== reference || payment.currency !== transaction.currency ||
          amountToMinor(payment.amount) !== transaction.amountMinor) {
        throw new ConflictError('Les informations du paiement Tranzak ne correspondent pas à cette commande');
      }
      await this.db.paymentTransaction.update({
        where: { id: transaction.id },
        data: {
          providerTransactionId: payment.transaction_id,
          ...(payment.payment_url ? { paymentUrl: payment.payment_url } : {}),
        },
      });
      if (payment.status === 'failed') {
        await this.db.paymentTransaction.update({
          where: { id: transaction.id },
          data: { status: 'FAILED', failureReason: 'payment_failed' },
        });
      } else if (payment.status === 'completed') {
        if (!transaction.recipientUserId || !transaction.subscriptionPlan) {
          throw new ConflictError('Données de commande Premium manquantes');
        }
        await this.subscriptions.activateFromVerifiedPayment({
          userId: transaction.recipientUserId,
          ...(transaction.purchaserUserId === transaction.recipientUserId && transaction.purchaserSessionId
            ? { sessionId: transaction.purchaserSessionId }
            : {}),
          rejectIfActive: transaction.purchaserUserId !== transaction.recipientUserId,
          plan: transaction.subscriptionPlan,
          provider: PROVIDER,
          providerTransactionId: payment.transaction_id,
          amountMinor: transaction.amountMinor,
          currency: 'HTG',
        });
      }
    }

    const latest = await this.db.paymentTransaction.findUniqueOrThrow({ where: { id: transaction.id } });
    return {
      reference: latest.reference,
      status: latest.status,
      plan: latest.subscriptionPlan,
      amountMinor: latest.amountMinor,
      currency: latest.currency,
      paymentUrl: latest.paymentUrl,
      recipient: transaction.recipient
        ? { uid: transaction.recipient.uid, displayName: transaction.recipient.displayName }
        : null,
    };
  }

  async handleWebhook(rawBody: Buffer, signature: string) {
    if (!verifyTranzakSignature(rawBody, signature, this.webhookSecret)) {
      return { status: 401, body: { error: 'invalid_signature' } };
    }
    const event = parseTranzakWebhook(rawBody);
    if (!event) return { status: 400, body: { error: 'invalid_payload' } };
    if (!['payment.success', 'payment.failed', 'payment.refunded'].includes(event.event)) {
      return { status: 200, body: { received: true, ignored: true } };
    }

    const transaction = await this.db.paymentTransaction.findFirst({
      where: {
        provider: PROVIDER,
        OR: [
          { providerTransactionId: event.transactionId },
          { reference: event.reference },
        ],
      },
    });
    if (!transaction || !transaction.reference || transaction.reference !== event.reference) {
      return { status: 200, body: { received: true, ignored: true } };
    }
    // A webhook can arrive even if the original create-payment HTTP response timed out.
    if (transaction.providerTransactionId !== event.transactionId) {
      await this.db.paymentTransaction.update({
        where: { id: transaction.id },
        data: { providerTransactionId: event.transactionId },
      });
    }

    if (event.event === 'payment.failed') {
      await this.db.paymentTransaction.updateMany({
        where: { id: transaction.id, status: 'PENDING' },
        data: { status: 'FAILED', failureReason: 'payment_failed' },
      });
      return { status: 200, body: { received: true } };
    }
    if (event.event === 'payment.refunded') {
      await this.db.paymentTransaction.update({
        where: { id: transaction.id },
        data: { status: 'REFUNDED', failureReason: 'payment_refunded' },
      });
      if (transaction.subscriptionId) {
        const otherPaidTransactions = await this.db.paymentTransaction.count({
          where: {
            subscriptionId: transaction.subscriptionId,
            status: 'SUCCEEDED',
            id: { not: transaction.id },
          },
        });
        if (otherPaidTransactions === 0) {
          await this.db.subscription.updateMany({
            where: { id: transaction.subscriptionId, status: 'ACTIVE' },
            data: { status: 'CANCELLED', cancelledAt: new Date() },
          });
        }
      }
      return { status: 200, body: { received: true } };
    }
    if (event.status !== 'completed' || event.currency !== 'HTG' ||
        event.amountMinor !== transaction.amountMinor) {
      return { status: 400, body: { error: 'payment_mismatch' } };
    }

    // Webhook signature authenticates the sender; retrieve the payment as a second server-side check.
    const verified = await this.tranzak.retrievePayment(event.transactionId);
    if (verified.status !== 'completed' || verified.currency !== transaction.currency ||
        amountToMinor(verified.amount) !== transaction.amountMinor ||
        verified.reference !== transaction.reference) {
      return { status: 400, body: { error: 'provider_verification_failed' } };
    }
    if (!transaction.recipientUserId || !transaction.subscriptionPlan) {
      return { status: 409, body: { error: 'purchase_metadata_missing' } };
    }
    // A failure event may precede a later success (e.g. a card retry). Success is final.
    if (transaction.status === 'FAILED') {
      await this.db.paymentTransaction.update({
        where: { id: transaction.id },
        data: { status: 'PENDING', failureReason: null },
      });
    }
    await this.subscriptions.activateFromVerifiedPayment({
      userId: transaction.recipientUserId,
      ...(transaction.purchaserUserId === transaction.recipientUserId && transaction.purchaserSessionId
        ? { sessionId: transaction.purchaserSessionId }
        : {}),
      rejectIfActive: transaction.purchaserUserId !== transaction.recipientUserId,
      plan: transaction.subscriptionPlan,
      provider: PROVIDER,
      providerTransactionId: event.transactionId,
      amountMinor: transaction.amountMinor,
      currency: 'HTG',
    });
    return { status: 200, body: { received: true, activated: true } };
  }
}
