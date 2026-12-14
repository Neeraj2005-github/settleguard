CREATE TABLE organizations (
    id UUID CONSTRAINT pk_organizations PRIMARY KEY,
    slug VARCHAR(32) NOT NULL,
    name VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_organizations_slug UNIQUE (slug),
    CONSTRAINT ck_organizations_demo_slug CHECK (slug = 'demo'),
    CONSTRAINT ck_organizations_name_nonblank CHECK (name ~ '[^[:space:]]')
);

INSERT INTO organizations (id, slug, name)
VALUES ('00000000-0000-4000-8000-000000000001', 'demo', 'SettleGuard Demo');
