-- Phase J: special offers, recorded honestly.
--
-- Invoices gain a list/discount breakdown: amount (net payable) = list_amount - discount_amount, with a
-- mandatory reason whenever a discount is applied (same discipline as a void). Existing invoices backfill
-- to list = amount, discount = 0 — zero change to what they say is owed. Subscriptions gain an optional
-- intro price with an expiry and a reason (an intro price is used by InvoiceService while it is in force).

ALTER TABLE invoices ADD COLUMN list_amount NUMERIC(10,2);
UPDATE invoices SET list_amount = amount WHERE list_amount IS NULL;
ALTER TABLE invoices ALTER COLUMN list_amount SET NOT NULL;
ALTER TABLE invoices ADD COLUMN discount_amount NUMERIC(10,2) NOT NULL DEFAULT 0;
ALTER TABLE invoices ADD COLUMN discount_reason VARCHAR(500);

ALTER TABLE saas_subscriptions ADD COLUMN intro_price       NUMERIC(10,2);
ALTER TABLE saas_subscriptions ADD COLUMN intro_price_until DATE;
ALTER TABLE saas_subscriptions ADD COLUMN intro_reason      VARCHAR(500);
