-- 時系列の値（電力以外のデータも series を変えるだけで入る汎用の形）
CREATE TABLE observation (
    series       VARCHAR(40)      NOT NULL,
    target_date  DATE             NOT NULL,
    slot         SMALLINT         NOT NULL CHECK (slot BETWEEN 1 AND 48),
    value        DOUBLE PRECISION NOT NULL,
    method       VARCHAR(80),                       -- 予測の場合、どの方法で出したか
    updated_at   TIMESTAMPTZ      NOT NULL DEFAULT now(),
    PRIMARY KEY (series, target_date, slot)
);
CREATE INDEX idx_observation_date ON observation (target_date);

-- 祝日（内閣府CSV）
CREATE TABLE holiday (
    day   DATE         PRIMARY KEY,
    name  VARCHAR(100) NOT NULL
);

-- ジョブの実行記録（取得・予測がいつ動き、成功したか）
CREATE TABLE job_run (
    id           BIGSERIAL    PRIMARY KEY,
    job_name     VARCHAR(60)  NOT NULL,
    started_at   TIMESTAMPTZ  NOT NULL,
    finished_at  TIMESTAMPTZ,
    status       VARCHAR(20)  NOT NULL,             -- RUNNING / SUCCEEDED / FAILED
    detail       TEXT,
    request_id   VARCHAR(64)
);
CREATE INDEX idx_job_run_started ON job_run (job_name, started_at DESC);

-- 操作ログ（管理用 API を誰が・いつ・何に対して実行し、どうなったか）
CREATE TABLE audit_log (
    id           BIGSERIAL    PRIMARY KEY,
    occurred_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actor        VARCHAR(60)  NOT NULL,
    action       VARCHAR(80)  NOT NULL,
    target       VARCHAR(200),
    outcome      VARCHAR(20)  NOT NULL,             -- SUCCESS / FAILURE
    detail       TEXT,
    request_id   VARCHAR(64),
    client_ip    VARCHAR(64)
);
CREATE INDEX idx_audit_log_occurred ON audit_log (occurred_at DESC);
