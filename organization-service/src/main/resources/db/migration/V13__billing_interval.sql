-- Phase G: billing interval (annual by default) + a real term end.
--
-- Bands already carry BOTH monthly_price and annual_price; this is where the subscription records WHICH
-- one it bills on, so InvoiceService can stop hard-coding the monthly price and the renewal job can roll
-- the term. Default ANNUAL (the owner's chosen cadence); MONTHLY stays available per subscription.

ALTER TABLE saas_subscriptions ADD COLUMN billing_interval VARCHAR(8) NOT NULL DEFAULT 'ANNUAL';
ALTER TABLE saas_subscriptions
    ADD CONSTRAINT ck_saas_billing_interval CHECK (billing_interval IN ('MONTHLY', 'ANNUAL'));

-- Give every existing subscription an explicit term end (org #1 was seeded ACTIVE with a NULL
-- period_end): one interval from its start, inclusive. Zero behaviour change — it simply names the term
-- the centre is already in, and matches BillingInterval.periodEndFrom() exactly.
UPDATE saas_subscriptions
SET period_end = CASE billing_interval
        WHEN 'MONTHLY' THEN (period_start + INTERVAL '1 month')::date - 1
        ELSE (period_start + INTERVAL '1 year')::date - 1
    END
WHERE period_end IS NULL;
