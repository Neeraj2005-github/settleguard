CREATE TABLE users (
    id UUID CONSTRAINT pk_users PRIMARY KEY,
    organization_id UUID NOT NULL REFERENCES organizations(id),
    username VARCHAR(64) NOT NULL CHECK (username COLLATE "C" ~ '^[a-z][a-z0-9._-]{2,63}$'),
    password_hash VARCHAR(100) NOT NULL,
    role VARCHAR(16) NOT NULL CHECK (role IN ('ADMIN', 'OPERATOR')),
    active BOOLEAN NOT NULL DEFAULT true,
    credential_version BIGINT NOT NULL DEFAULT 0 CHECK (credential_version >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_users_organization_id UNIQUE (organization_id, id),
    CONSTRAINT uq_users_organization_username UNIQUE (organization_id, username)
);

CREATE UNIQUE INDEX uq_users_single_admin ON users (organization_id) WHERE role = 'ADMIN';
