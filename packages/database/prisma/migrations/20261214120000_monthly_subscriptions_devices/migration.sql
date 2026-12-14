CREATE TYPE "SubscriptionPlan" AS ENUM ('BASIC', 'INTERMEDIATE', 'ULTRA');
CREATE TYPE "SubscriptionStatus" AS ENUM ('ACTIVE', 'EXPIRED', 'CANCELLED');

ALTER TABLE "PaymentTransaction"
  ALTER COLUMN "donationId" DROP NOT NULL,
  ADD COLUMN "subscriptionId" UUID;

CREATE TABLE "Subscription" (
  "id" UUID NOT NULL,
  "userId" UUID NOT NULL,
  "plan" "SubscriptionPlan" NOT NULL,
  "status" "SubscriptionStatus" NOT NULL DEFAULT 'ACTIVE',
  "startedAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  "expiresAt" TIMESTAMP(3) NOT NULL,
  "cancelledAt" TIMESTAMP(3),
  "createdAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  "updatedAt" TIMESTAMP(3) NOT NULL,
  CONSTRAINT "Subscription_pkey" PRIMARY KEY ("id")
);

CREATE TABLE "SubscriptionDevice" (
  "id" UUID NOT NULL,
  "subscriptionId" UUID NOT NULL,
  "sessionId" UUID NOT NULL,
  "addedAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT "SubscriptionDevice_pkey" PRIMARY KEY ("id")
);

CREATE INDEX "Subscription_userId_status_expiresAt_idx"
  ON "Subscription"("userId", "status", "expiresAt");
CREATE UNIQUE INDEX "SubscriptionDevice_subscriptionId_sessionId_key"
  ON "SubscriptionDevice"("subscriptionId", "sessionId");
CREATE INDEX "SubscriptionDevice_sessionId_idx"
  ON "SubscriptionDevice"("sessionId");

ALTER TABLE "Subscription"
  ADD CONSTRAINT "Subscription_userId_fkey"
  FOREIGN KEY ("userId") REFERENCES "User"("id") ON DELETE CASCADE ON UPDATE CASCADE;
ALTER TABLE "SubscriptionDevice"
  ADD CONSTRAINT "SubscriptionDevice_subscriptionId_fkey"
  FOREIGN KEY ("subscriptionId") REFERENCES "Subscription"("id") ON DELETE CASCADE ON UPDATE CASCADE,
  ADD CONSTRAINT "SubscriptionDevice_sessionId_fkey"
  FOREIGN KEY ("sessionId") REFERENCES "Session"("id") ON DELETE CASCADE ON UPDATE CASCADE;
ALTER TABLE "PaymentTransaction"
  ADD CONSTRAINT "PaymentTransaction_subscriptionId_fkey"
  FOREIGN KEY ("subscriptionId") REFERENCES "Subscription"("id") ON DELETE RESTRICT ON UPDATE CASCADE;

ALTER TABLE "DownloadMetadata" ADD COLUMN "sessionId" UUID;
CREATE INDEX "DownloadMetadata_sessionId_status_idx" ON "DownloadMetadata"("sessionId", "status");
ALTER TABLE "DownloadMetadata"
  ADD CONSTRAINT "DownloadMetadata_sessionId_fkey"
  FOREIGN KEY ("sessionId") REFERENCES "Session"("id") ON DELETE SET NULL ON UPDATE CASCADE;
