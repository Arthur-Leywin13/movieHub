-- Identifiant public partageable, distinct de l'UUID interne.
ALTER TABLE "User" ADD COLUMN "uid" TEXT;

UPDATE "User"
SET "uid" = 'MH-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 12))
WHERE "uid" IS NULL;

ALTER TABLE "User" ALTER COLUMN "uid" SET NOT NULL;
CREATE UNIQUE INDEX "User_uid_key" ON "User"("uid");
