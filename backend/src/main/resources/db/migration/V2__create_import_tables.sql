CREATE TABLE import_batches (
    id UUID CONSTRAINT pk_import_batches PRIMARY KEY,
    organization_id UUID NOT NULL REFERENCES organizations (id),
    source_type VARCHAR(8) NOT NULL CHECK (source_type IN ('INTERNAL', 'PROVIDER')),
    file_sha256 BYTEA NOT NULL CHECK (octet_length(file_sha256) = 32),
    original_name VARCHAR(255) NOT NULL CHECK (original_name ~ '[^[:space:]]'),
    file_size INTEGER NOT NULL CHECK (file_size BETWEEN 1 AND 5242880),
    row_count INTEGER NOT NULL CHECK (row_count BETWEEN 1 AND 10000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_import_batches_fingerprint UNIQUE (organization_id, source_type, file_sha256),
    CONSTRAINT uq_import_batches_typed_id UNIQUE (organization_id, id, source_type)
);

CREATE TABLE internal_transactions (
    id UUID CONSTRAINT pk_internal_transactions PRIMARY KEY,
    organization_id UUID NOT NULL,
    batch_id UUID NOT NULL,
    source_type VARCHAR(8) NOT NULL DEFAULT 'INTERNAL' CHECK (source_type = 'INTERNAL'),
    reference VARCHAR(64) NOT NULL CHECK (reference COLLATE "C" ~ '^[A-Z0-9][A-Z0-9_-]{0,63}$'),
    raw_reference TEXT NOT NULL,
    gross_amount NUMERIC(19,2) NOT NULL CHECK (gross_amount >= 0 AND gross_amount <> 'NaN'::NUMERIC),
    currency CHAR(3) NOT NULL CHECK (currency = 'INR'),
    payment_status VARCHAR(16) NOT NULL CHECK (payment_status IN ('CAPTURED', 'FAILED', 'PENDING')),
    occurred_at TIMESTAMPTZ NOT NULL,
    source_row_number INTEGER NOT NULL CHECK (source_row_number BETWEEN 2 AND 10001),
    raw_fields JSONB NOT NULL CHECK (jsonb_typeof(raw_fields) = 'object'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_internal_transactions_typed_batch FOREIGN KEY (organization_id, batch_id, source_type)
        REFERENCES import_batches (organization_id, id, source_type),
    CONSTRAINT uq_internal_transactions_batch_row UNIQUE (organization_id, batch_id, source_row_number)
);

CREATE INDEX ix_internal_transactions_batch_time ON internal_transactions (organization_id, batch_id, occurred_at);

CREATE TABLE provider_statement_rows (
    id UUID CONSTRAINT pk_provider_statement_rows PRIMARY KEY,
    organization_id UUID NOT NULL,
    batch_id UUID NOT NULL,
    source_type VARCHAR(8) NOT NULL DEFAULT 'PROVIDER' CHECK (source_type = 'PROVIDER'),
    reference VARCHAR(64) NOT NULL CHECK (reference COLLATE "C" ~ '^[A-Z0-9][A-Z0-9_-]{0,63}$'),
    raw_reference TEXT NOT NULL,
    gross_amount NUMERIC(19,2) NOT NULL CHECK (gross_amount >= 0 AND gross_amount <> 'NaN'::NUMERIC),
    currency CHAR(3) NOT NULL CHECK (currency = 'INR'),
    provider_status VARCHAR(16) NOT NULL CHECK (provider_status IN ('SETTLED', 'REJECTED', 'PENDING')),
    settled_at TIMESTAMPTZ NOT NULL,
    source_row_number INTEGER NOT NULL CHECK (source_row_number BETWEEN 2 AND 10001),
    raw_fields JSONB NOT NULL CHECK (jsonb_typeof(raw_fields) = 'object'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_provider_statement_rows_typed_batch FOREIGN KEY (organization_id, batch_id, source_type)
        REFERENCES import_batches (organization_id, id, source_type),
    CONSTRAINT uq_provider_statement_rows_batch_row UNIQUE (organization_id, batch_id, source_row_number)
);

CREATE INDEX ix_provider_statement_rows_batch_time ON provider_statement_rows (organization_id, batch_id, settled_at);
