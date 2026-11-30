-- MediFlux Cameroun — schéma initial.
-- Prototype de portfolio : toutes les données sont fictives.

CREATE TABLE district (
    id          UUID PRIMARY KEY,
    code        VARCHAR(32)  NOT NULL UNIQUE,
    name        VARCHAR(120) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE health_center (
    id          UUID PRIMARY KEY,
    code        VARCHAR(32)  NOT NULL UNIQUE,
    name        VARCHAR(160) NOT NULL,
    district_id UUID         NOT NULL REFERENCES district (id),
    locality    VARCHAR(120),
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_center_district ON health_center (district_id);

CREATE TABLE app_user (
    id            UUID PRIMARY KEY,
    username      VARCHAR(64)  NOT NULL UNIQUE,
    display_name  VARCHAR(120) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    role          VARCHAR(32)  NOT NULL CHECK (role IN ('CENTER_MANAGER', 'DISTRICT_MANAGER', 'ADMIN')),
    center_id     UUID REFERENCES health_center (id),
    district_id   UUID REFERENCES district (id),
    preferred_locale VARCHAR(5) NOT NULL DEFAULT 'fr' CHECK (preferred_locale IN ('fr', 'en')),
    active        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    -- Cloisonnement : un gestionnaire est rattaché à un centre, un responsable à un district.
    CONSTRAINT chk_user_scope CHECK (
        (role = 'CENTER_MANAGER'   AND center_id IS NOT NULL AND district_id IS NULL) OR
        (role = 'DISTRICT_MANAGER' AND district_id IS NOT NULL AND center_id IS NULL) OR
        (role = 'ADMIN'            AND center_id IS NULL AND district_id IS NULL)
    )
);

CREATE TABLE product (
    id          UUID PRIMARY KEY,
    code        VARCHAR(32)  NOT NULL UNIQUE,
    name        VARCHAR(160) NOT NULL,
    category    VARCHAR(64)  NOT NULL,
    unit        VARCHAR(32)  NOT NULL,
    is_demo     BOOLEAN      NOT NULL DEFAULT TRUE,
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE stock_threshold (
    center_id    UUID    NOT NULL REFERENCES health_center (id),
    product_id   UUID    NOT NULL REFERENCES product (id),
    min_quantity INTEGER NOT NULL CHECK (min_quantity >= 0),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by   UUID REFERENCES app_user (id),
    PRIMARY KEY (center_id, product_id)
);

CREATE TABLE lot (
    id          UUID PRIMARY KEY,
    product_id  UUID        NOT NULL REFERENCES product (id),
    lot_number  VARCHAR(64) NOT NULL,
    expiry_date DATE        NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (product_id, lot_number)
);

CREATE TABLE stock_movement (
    id                   UUID PRIMARY KEY,
    client_request_id    UUID        NOT NULL UNIQUE,
    center_id            UUID        NOT NULL REFERENCES health_center (id),
    product_id           UUID        NOT NULL REFERENCES product (id),
    lot_id               UUID        NOT NULL REFERENCES lot (id),
    movement_type        VARCHAR(16) NOT NULL CHECK (movement_type IN ('IN', 'OUT', 'ADJUSTMENT')),
    -- Quantité signée : positive pour une entrée, négative pour une sortie.
    quantity_delta       INTEGER     NOT NULL CHECK (quantity_delta <> 0),
    reason               VARCHAR(500),
    corrects_movement_id UUID REFERENCES stock_movement (id),
    replenishment_id     UUID,
    occurred_at          TIMESTAMPTZ NOT NULL,
    recorded_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    recorded_by          UUID        NOT NULL REFERENCES app_user (id),
    recorded_offline     BOOLEAN     NOT NULL DEFAULT FALSE,
    CONSTRAINT chk_movement_sign CHECK (
        (movement_type = 'IN' AND quantity_delta > 0) OR
        (movement_type = 'OUT' AND quantity_delta < 0) OR
        (movement_type = 'ADJUSTMENT' AND reason IS NOT NULL AND length(trim(reason)) >= 5)
    )
);
CREATE INDEX idx_movement_center_product ON stock_movement (center_id, product_id);
CREATE INDEX idx_movement_center_lot ON stock_movement (center_id, lot_id);
CREATE INDEX idx_movement_occurred ON stock_movement (occurred_at);

-- RM-14 : un mouvement enregistré est immuable.
CREATE FUNCTION forbid_mutation() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only: % is forbidden', TG_TABLE_NAME, TG_OP
        USING ERRCODE = 'restrict_violation';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_movement_immutable
    BEFORE UPDATE OR DELETE ON stock_movement
    FOR EACH ROW EXECUTE FUNCTION forbid_mutation();

CREATE TABLE replenishment_request (
    id                UUID PRIMARY KEY,
    client_request_id UUID        NOT NULL UNIQUE,
    reference         VARCHAR(32) NOT NULL UNIQUE,
    center_id         UUID        NOT NULL REFERENCES health_center (id),
    status            VARCHAR(16) NOT NULL CHECK (status IN ('DRAFT', 'SUBMITTED', 'APPROVED', 'REJECTED', 'RECEIVED')),
    note              VARCHAR(1000),
    created_by        UUID        NOT NULL REFERENCES app_user (id),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    version           INTEGER     NOT NULL DEFAULT 0
);
CREATE INDEX idx_replenishment_center_status ON replenishment_request (center_id, status);
CREATE SEQUENCE replenishment_reference_seq;

ALTER TABLE stock_movement
    ADD CONSTRAINT fk_movement_replenishment FOREIGN KEY (replenishment_id) REFERENCES replenishment_request (id);

CREATE TABLE replenishment_line (
    id                 UUID PRIMARY KEY,
    request_id         UUID    NOT NULL REFERENCES replenishment_request (id) ON DELETE CASCADE,
    product_id         UUID    NOT NULL REFERENCES product (id),
    requested_quantity INTEGER NOT NULL CHECK (requested_quantity > 0),
    approved_quantity  INTEGER CHECK (approved_quantity >= 0),
    UNIQUE (request_id, product_id)
);

CREATE TABLE replenishment_status_history (
    id          UUID PRIMARY KEY,
    request_id  UUID        NOT NULL REFERENCES replenishment_request (id),
    from_status VARCHAR(16),
    to_status   VARCHAR(16) NOT NULL,
    actor_id    UUID        NOT NULL REFERENCES app_user (id),
    comment     VARCHAR(1000),
    changed_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_history_request ON replenishment_status_history (request_id, changed_at);

CREATE TRIGGER trg_history_immutable
    BEFORE UPDATE OR DELETE ON replenishment_status_history
    FOR EACH ROW EXECUTE FUNCTION forbid_mutation();

CREATE TABLE anomaly_report (
    id          UUID PRIMARY KEY,
    center_id   UUID        NOT NULL REFERENCES health_center (id),
    product_id  UUID REFERENCES product (id),
    lot_id      UUID REFERENCES lot (id),
    category    VARCHAR(32) NOT NULL CHECK (category IN ('DAMAGED', 'COUNT_DISCREPANCY', 'EXPIRED', 'OTHER')),
    description VARCHAR(1000) NOT NULL,
    status      VARCHAR(16) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'RESOLVED')),
    reported_by UUID        NOT NULL REFERENCES app_user (id),
    reported_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    resolved_by UUID REFERENCES app_user (id),
    resolved_at TIMESTAMPTZ,
    resolution  VARCHAR(1000)
);
CREATE INDEX idx_anomaly_center ON anomaly_report (center_id, status);

CREATE TABLE app_setting (
    key        VARCHAR(64) PRIMARY KEY,
    value      VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO app_setting (key, value) VALUES
    ('expiryWarningDays', '90'),
    ('riskWindowDays', '30');

CREATE TABLE audit_log (
    id          BIGSERIAL PRIMARY KEY,
    occurred_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actor_id    UUID REFERENCES app_user (id),
    actor_name  VARCHAR(64),
    action      VARCHAR(64)  NOT NULL,
    entity_type VARCHAR(64),
    entity_id   VARCHAR(64),
    center_id   UUID,
    details     VARCHAR(2000)
);
CREATE INDEX idx_audit_occurred ON audit_log (occurred_at DESC);

CREATE TRIGGER trg_audit_immutable
    BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION forbid_mutation();
