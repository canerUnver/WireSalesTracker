-- Auth and roles: users, refresh tokens, settings.
-- No passwords or secrets are stored in this migration. This migration must not reference quote tables.

CREATE TABLE app_user (
    id                            uuid         PRIMARY KEY,
    email                         varchar(200) NOT NULL,
    full_name                     varchar(120) NOT NULL,
    role                          varchar(20)  NOT NULL CHECK (role IN ('REP', 'MANAGER')),
    active                        boolean      NOT NULL DEFAULT true,
    password_hash                 varchar(100) NOT NULL,
    must_change_password          boolean      NOT NULL DEFAULT true,
    temporary_password_expires_at timestamptz,
    password_changed_at           timestamptz,
    last_login_at                 timestamptz,
    created_by                    uuid         REFERENCES app_user (id),
    created_at                    timestamptz  NOT NULL,
    updated_at                    timestamptz  NOT NULL,
    version                       integer      NOT NULL DEFAULT 0,
    CONSTRAINT uq_app_user_email UNIQUE (email)
);

CREATE TABLE refresh_token (
    id             uuid        PRIMARY KEY,
    user_id        uuid        NOT NULL REFERENCES app_user (id),
    token_hash     char(64)    NOT NULL,
    device_name    varchar(100),
    issued_at      timestamptz NOT NULL,
    expires_at     timestamptz NOT NULL,
    last_used_at   timestamptz,
    revoked_at     timestamptz,
    -- ON DELETE SET NULL: the daily cleanup may delete an old parent before its child.
    replaced_by_id uuid        REFERENCES refresh_token (id) ON DELETE SET NULL,
    CONSTRAINT uq_refresh_token_hash UNIQUE (token_hash)
);

CREATE INDEX ix_refresh_token_user_id ON refresh_token (user_id);

CREATE TABLE setting (
    key        varchar(100) PRIMARY KEY,
    value      varchar(500) NOT NULL,
    updated_at timestamptz  NOT NULL DEFAULT now(),
    updated_by uuid
);

INSERT INTO setting (key, value) VALUES
    ('auth.accessTokenMinutes', '15'),
    ('auth.refreshReuseGraceSeconds', '60'),
    ('auth.temporaryPasswordHours', '72'),
    ('auth.refreshTokenDays', '30'),
    ('auth.loginMaxFailuresPerEmail', '5'),
    ('auth.loginMaxFailuresPerIp', '30'),
    ('auth.loginLockMinutes', '15'),
    ('auth.refreshMaxPerMinutePerIp', '30');
