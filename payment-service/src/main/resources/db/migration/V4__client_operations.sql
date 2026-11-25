-- Phase 13. Write idempotency for the payment-record endpoint: an Idempotency-Key claim keyed by
-- (organization_id, op_id). A duplicate key (double-tap, offline replay) returns the first outcome
-- instead of recording a second payment. Namespaced per org so an org-B replay of an org-A key is a
-- fresh operation. See aulara-common com.aulara.common.idempotency.*.
CREATE TABLE client_operations (
    organization_id BIGINT       NOT NULL,
    op_id           VARCHAR(64)  NOT NULL,
    endpoint        VARCHAR(120) NOT NULL,
    result_ref      TEXT,
    created_at      TIMESTAMP    NOT NULL DEFAULT now(),
    CONSTRAINT uq_client_operations UNIQUE (organization_id, op_id)
);

CREATE INDEX idx_client_operations_created ON client_operations (created_at);
