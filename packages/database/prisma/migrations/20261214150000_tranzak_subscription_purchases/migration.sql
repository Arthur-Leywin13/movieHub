ALTER TABLE "PaymentTransaction"
  ADD COLUMN "reference" TEXT,
  ADD COLUMN "paymentUrl" TEXT,
  ADD COLUMN "paymentMethod" TEXT,
  ADD COLUMN "purchaserUserId" UUID,
  ADD COLUMN "recipientUserId" UUID,
  ADD COLUMN "subscriptionPlan" "SubscriptionPlan";

CREATE UNIQUE INDEX "PaymentTransaction_reference_key"
  ON "PaymentTransaction"("reference");

CREATE INDEX "PaymentTransaction_purchaserUserId_idx"
  ON "PaymentTransaction"("purchaserUserId");

CREATE INDEX "PaymentTransaction_recipientUserId_idx"
  ON "PaymentTransaction"("recipientUserId");

ALTER TABLE "PaymentTransaction"
  ADD CONSTRAINT "PaymentTransaction_purchaserUserId_fkey"
  FOREIGN KEY ("purchaserUserId") REFERENCES "User"("id")
  ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE "PaymentTransaction"
  ADD CONSTRAINT "PaymentTransaction_recipientUserId_fkey"
  FOREIGN KEY ("recipientUserId") REFERENCES "User"("id")
  ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE "PaymentTransaction"
  ADD COLUMN "purchaserSessionId" UUID;

CREATE INDEX "PaymentTransaction_purchaserSessionId_idx"
  ON "PaymentTransaction"("purchaserSessionId");

ALTER TABLE "PaymentTransaction"
  ADD CONSTRAINT "PaymentTransaction_purchaserSessionId_fkey"
  FOREIGN KEY ("purchaserSessionId") REFERENCES "Session"("id")
  ON DELETE SET NULL ON UPDATE CASCADE;
