package com.settleguard.investigation;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

import java.util.UUID;

interface NoteRepository extends Repository<CaseNote, UUID> {
    Page<CaseNote> findByOrganizationIdAndCaseIdOrderByCreatedAtAscIdAsc(UUID org, UUID caseId, Pageable page);
    long countByOrganizationIdAndCaseId(UUID org, UUID caseId);
}
