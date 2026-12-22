-- Reglas de alerta, suscripciones y notificaciones (HU-21).
-- Tres tipos de regla en una tabla comun mas una tabla por tipo: API (eventos del gateway), DATA (consulta
-- de solo lectura con expresion cron) y CERT (caducidad de certificados, una sola regla que crea el servicio).

CREATE TABLE alert_rule (
    id            UUID         PRIMARY KEY,
    kind          VARCHAR(8)   NOT NULL CHECK (kind IN ('API', 'DATA', 'CERT')),
    name          VARCHAR(120) NOT NULL,
    severity      VARCHAR(10)  NOT NULL CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    enabled       BOOLEAN      NOT NULL,
    snoozed_until TIMESTAMPTZ,
    created_at    TIMESTAMPTZ  NOT NULL,
    created_by    VARCHAR(64)  NOT NULL,
    updated_at    TIMESTAMPTZ  NOT NULL,
    updated_by    VARCHAR(64)  NOT NULL
);
CREATE UNIQUE INDEX uq_alert_rule_name ON alert_rule (lower(name));
-- La vigilancia de certificados es una sola regla.
CREATE UNIQUE INDEX uq_alert_rule_cert ON alert_rule (kind) WHERE kind = 'CERT';

CREATE TABLE api_alert_rule (
    rule_id        UUID         PRIMARY KEY REFERENCES alert_rule (id) ON DELETE CASCADE,
    path_pattern   VARCHAR(255) NOT NULL,
    http_method    VARCHAR(10),
    status_min     INTEGER      NOT NULL CHECK (status_min BETWEEN 100 AND 599),
    status_max     INTEGER      NOT NULL CHECK (status_max BETWEEN 100 AND 599),
    min_latency_ms INTEGER      CHECK (min_latency_ms >= 0),
    CONSTRAINT ck_api_alert_rule_status CHECK (status_min <= status_max)
);

-- Estado de la ultima ejecucion persistido: el enfriamiento sobrevive a un reinicio.
CREATE TABLE data_alert_rule (
    rule_id          UUID          PRIMARY KEY REFERENCES alert_rule (id) ON DELETE CASCADE,
    sql_text         VARCHAR(4000) NOT NULL,
    cron             VARCHAR(64)   NOT NULL,
    max_rows         INTEGER       NOT NULL CHECK (max_rows BETWEEN 1 AND 500),
    cooldown_minutes INTEGER       NOT NULL CHECK (cooldown_minutes BETWEEN 1 AND 10080),
    last_run_at      TIMESTAMPTZ,
    last_count       INTEGER,
    last_notified_at TIMESTAMPTZ,
    last_error       VARCHAR(500)
);

CREATE TABLE cert_alert_rule (
    rule_id     UUID         PRIMARY KEY REFERENCES alert_rule (id) ON DELETE CASCADE,
    thresholds  VARCHAR(60)  NOT NULL,
    last_run_at TIMESTAMPTZ,
    last_error  VARCHAR(500)
);

CREATE TABLE alert_subscription (
    id         UUID         PRIMARY KEY,
    rule_id    UUID         NOT NULL REFERENCES alert_rule (id) ON DELETE CASCADE,
    email      VARCHAR(254) NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL,
    created_by VARCHAR(64)  NOT NULL
);
CREATE UNIQUE INDEX uq_alert_subscription ON alert_subscription (rule_id, lower(email));

-- Un incidente abierto por clave de deduplicacion: el indice unico parcial impide duplicarlo aunque
-- lleguen eventos en paralelo.
CREATE TABLE alert_notification (
    id              UUID         PRIMARY KEY,
    rule_id         UUID         NOT NULL REFERENCES alert_rule (id) ON DELETE CASCADE,
    dedup_key       VARCHAR(300) NOT NULL,
    severity        VARCHAR(10)  NOT NULL CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    title           VARCHAR(300) NOT NULL,
    payload         TEXT         NOT NULL,
    status          VARCHAR(14)  NOT NULL CHECK (status IN ('PENDING', 'SENT', 'FAILED', 'ACKNOWLEDGED')),
    created_at      TIMESTAMPTZ  NOT NULL,
    sent_at         TIMESTAMPTZ,
    attempts        INTEGER      NOT NULL,
    last_error      VARCHAR(500),
    acknowledged_by VARCHAR(64),
    acknowledged_at TIMESTAMPTZ,
    ack_note        VARCHAR(500),
    resolved_at     TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_alert_notification_open ON alert_notification (dedup_key) WHERE resolved_at IS NULL;
CREATE INDEX ix_alert_notification_status ON alert_notification (status, created_at);
CREATE INDEX ix_alert_notification_created ON alert_notification (created_at DESC);

CREATE TABLE delivery_attempt (
    id              UUID         PRIMARY KEY,
    notification_id UUID         NOT NULL REFERENCES alert_notification (id) ON DELETE CASCADE,
    attempted_at    TIMESTAMPTZ  NOT NULL,
    recipients      INTEGER      NOT NULL,
    success         BOOLEAN      NOT NULL,
    error           VARCHAR(500)
);
CREATE INDEX ix_delivery_attempt_notification ON delivery_attempt (notification_id, attempted_at);

-- Llamadas a la API que coincidieron con una regla (historico de lo que disparo cada alerta).
CREATE TABLE api_call_event (
    id          UUID         PRIMARY KEY,
    rule_id     UUID         NOT NULL REFERENCES alert_rule (id) ON DELETE CASCADE,
    trace_id    VARCHAR(64),
    service     VARCHAR(40),
    method      VARCHAR(10)  NOT NULL,
    path        VARCHAR(500) NOT NULL,
    status      INTEGER      NOT NULL,
    latency_ms  BIGINT       NOT NULL,
    occurred_at TIMESTAMPTZ  NOT NULL,
    client_ip   VARCHAR(64)
);
CREATE INDEX ix_api_call_event_time ON api_call_event (occurred_at);
