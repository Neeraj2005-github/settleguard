CREATE TABLE reconciliation_runs (
    id UUID CONSTRAINT pk_reconciliation_runs PRIMARY KEY,
    organization_id UUID NOT NULL REFERENCES organizations (id),
    internal_batch_id UUID NOT NULL,
    internal_source_type VARCHAR(8) NOT NULL DEFAULT 'INTERNAL' CHECK (internal_source_type = 'INTERNAL'),
    provider_batch_id UUID NOT NULL,
    provider_source_type VARCHAR(8) NOT NULL DEFAULT 'PROVIDER' CHECK (provider_source_type = 'PROVIDER'),
    window_start TIMESTAMPTZ NOT NULL,
    window_end TIMESTAMPTZ NOT NULL,
    rule_version VARCHAR(32) NOT NULL CHECK (rule_version ~ '[^[:space:]]'),
    internal_rows INTEGER NOT NULL CHECK (internal_rows BETWEEN 0 AND 10000),
    provider_rows INTEGER NOT NULL CHECK (provider_rows BETWEEN 0 AND 10000),
    completed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_reconciliation_run_window CHECK (window_start < window_end),
    CONSTRAINT ck_reconciliation_run_completion CHECK (completed_at >= created_at),
    CONSTRAINT fk_reconciliation_run_internal FOREIGN KEY (organization_id, internal_batch_id, internal_source_type)
        REFERENCES import_batches (organization_id, id, source_type),
    CONSTRAINT fk_reconciliation_run_provider FOREIGN KEY (organization_id, provider_batch_id, provider_source_type)
        REFERENCES import_batches (organization_id, id, source_type),
    CONSTRAINT uq_reconciliation_run_org_id UNIQUE (organization_id, id),
    CONSTRAINT uq_reconciliation_run_identity
        UNIQUE (organization_id, internal_batch_id, provider_batch_id, window_start, window_end, rule_version)
);

CREATE TABLE reconciliation_results (
    id UUID CONSTRAINT pk_reconciliation_results PRIMARY KEY,
    organization_id UUID NOT NULL,
    run_id UUID NOT NULL,
    reference VARCHAR(64) NOT NULL CHECK (reference COLLATE "C" ~ '^[A-Z0-9][A-Z0-9_-]{0,63}$'),
    ordinal INTEGER NOT NULL CHECK (ordinal BETWEEN 1 AND 20000),
    category VARCHAR(24) NOT NULL,
    rule_code VARCHAR(40) NOT NULL,
    expected_amount NUMERIC(19,2),
    actual_amount NUMERIC(19,2),
    amount_delta NUMERIC(19,2),
    evidence_json JSONB NOT NULL CHECK (jsonb_typeof(evidence_json) = 'object'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_reconciliation_result_run FOREIGN KEY (organization_id, run_id)
        REFERENCES reconciliation_runs (organization_id, id),
    CONSTRAINT uq_reconciliation_result_org_id UNIQUE (organization_id, id),
    CONSTRAINT uq_reconciliation_result_reference UNIQUE (organization_id, run_id, reference),
    CONSTRAINT uq_reconciliation_result_ordinal UNIQUE (organization_id, run_id, ordinal),
    CONSTRAINT ck_reconciliation_result_rule CHECK ((category, rule_code) IN (
        ('MATCHED', 'EXACT_AGREEMENT'),
        ('AMOUNT_MISMATCH', 'GROSS_AMOUNT_DIFFERS'),
        ('STATUS_MISMATCH', 'STATUS_INCOMPATIBLE'),
        ('MISSING_INTERNAL', 'NO_INTERNAL_IN_WINDOW'),
        ('MISSING_EXTERNAL', 'NO_PROVIDER_IN_WINDOW'),
        ('DUPLICATE_REFERENCE', 'DUPLICATE_INTERNAL_REFERENCE'),
        ('DUPLICATE_REFERENCE', 'DUPLICATE_EXTERNAL_REFERENCE'),
        ('AMBIGUOUS', 'MULTIPLE_CANDIDATES_BOTH')
    )),
    CONSTRAINT ck_reconciliation_result_amounts CHECK (
        (category IN ('MATCHED', 'AMOUNT_MISMATCH', 'STATUS_MISMATCH')
         AND expected_amount IS NOT NULL AND actual_amount IS NOT NULL AND amount_delta IS NOT NULL
         AND expected_amount >= 0 AND actual_amount >= 0
         AND expected_amount <> 'NaN'::NUMERIC AND actual_amount <> 'NaN'::NUMERIC
         AND amount_delta = actual_amount - expected_amount)
        OR
        (category NOT IN ('MATCHED', 'AMOUNT_MISMATCH', 'STATUS_MISMATCH')
         AND expected_amount IS NULL AND actual_amount IS NULL AND amount_delta IS NULL)
    )
);

CREATE INDEX ix_reconciliation_results_category_ordinal
    ON reconciliation_results (organization_id, run_id, category, ordinal);
