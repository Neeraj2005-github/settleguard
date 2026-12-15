package com.settleguard.audit;

import com.settleguard.auth.AccountPrincipal;
import jakarta.persistence.EntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class AuditService {
    private final AuditRepository events;
    private final EntityManager entities;

    AuditService(AuditRepository events, EntityManager entities) {
        this.events = events;
        this.entities = entities;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void append(AccountPrincipal actor, UUID caseId, AuditAction action, long version,
                       Map<String, Object> before, Map<String, Object> after, Instant at) {
        entities.persist(new AuditEvent(actor.organizationId(), caseId, actor.id(), action, version, before, after, at));
    }

    public Page<AuditView> history(UUID organizationId, UUID caseId, Pageable page) {
        if (page.getOffset() > Integer.MAX_VALUE) {
            return new PageImpl<>(java.util.List.of(), page, events.countByOrganizationIdAndCaseId(organizationId, caseId));
        }
        return events.findByOrganizationIdAndCaseIdOrderByCaseVersionAsc(organizationId, caseId, page)
                .map(AuditEvent::view);
    }
}

interface AuditRepository extends Repository<AuditEvent, UUID> {
    Page<AuditEvent> findByOrganizationIdAndCaseIdOrderByCaseVersionAsc(UUID organizationId, UUID caseId, Pageable page);
    long countByOrganizationIdAndCaseId(UUID organizationId, UUID caseId);
}
