CREATE TABLE investigation_cases (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    result_id UUID NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'IN_REVIEW', 'RESOLVED', 'REOPENED')),
    assignee_id UUID,
    resolution_reason VARCHAR(500),
    version BIGINT NOT NULL DEFAULT 0 CHECK (version >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_case_result FOREIGN KEY (organization_id, result_id) REFERENCES reconciliation_results (organization_id, id),
    CONSTRAINT fk_case_assignee FOREIGN KEY (organization_id, assignee_id) REFERENCES users (organization_id, id),
    CONSTRAINT uq_case_org_id UNIQUE (organization_id, id),
    CONSTRAINT uq_case_result UNIQUE (organization_id, result_id),
    CONSTRAINT ck_case_resolution CHECK (
        (status = 'RESOLVED' AND resolution_reason IS NOT NULL AND resolution_reason ~ '[^[:space:]]')
        OR (status <> 'RESOLVED' AND resolution_reason IS NULL)
    )
);

CREATE TABLE case_notes (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    case_id UUID NOT NULL,
    author_id UUID NOT NULL,
    body VARCHAR(2000) NOT NULL CHECK (body ~ '[^[:space:]]'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_note_case FOREIGN KEY (organization_id, case_id) REFERENCES investigation_cases (organization_id, id),
    CONSTRAINT fk_note_author FOREIGN KEY (organization_id, author_id) REFERENCES users (organization_id, id)
);

CREATE INDEX ix_case_notes_page ON case_notes (organization_id, case_id, created_at, id);

CREATE TABLE audit_events (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    case_id UUID NOT NULL,
    actor_id UUID NOT NULL,
    action VARCHAR(24) NOT NULL CHECK (action IN ('CASE_OPENED', 'CASE_UPDATED', 'NOTE_ADDED')),
    case_version BIGINT NOT NULL CHECK (case_version >= 0),
    before_state JSONB,
    after_state JSONB NOT NULL CHECK (jsonb_typeof(after_state) = 'object'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_audit_case FOREIGN KEY (organization_id, case_id) REFERENCES investigation_cases (organization_id, id),
    CONSTRAINT fk_audit_actor FOREIGN KEY (organization_id, actor_id) REFERENCES users (organization_id, id),
    CONSTRAINT uq_audit_case_version UNIQUE (organization_id, case_id, case_version),
    CONSTRAINT ck_audit_before_state CHECK (
        (action = 'CASE_OPENED' AND before_state IS NULL)
        OR (action <> 'CASE_OPENED' AND before_state IS NOT NULL AND jsonb_typeof(before_state) = 'object')
    )
);
