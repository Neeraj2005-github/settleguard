package com.settleguard.statements;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.util.Map;
import java.util.UUID;

@Repository
public class ProviderStatementRowStore {
    private final EntityManager entityManager;

    ProviderStatementRowStore(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public void insert(UUID organizationId, UUID batchId, ProviderSettlement value,
                       int sourceRowNumber, Map<String, String> rawFields) {
        entityManager.persist(new ProviderStatementRowEntity(organizationId, batchId, value, sourceRowNumber, rawFields));
    }
}
