package com.settleguard.transactions;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.util.Map;
import java.util.UUID;

@Repository
public class InternalTransactionStore {
    private final EntityManager entityManager;

    InternalTransactionStore(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public void insert(UUID organizationId, UUID batchId, InternalPayment value,
                       int sourceRowNumber, Map<String, String> rawFields) {
        entityManager.persist(new InternalTransactionEntity(organizationId, batchId, value, sourceRowNumber, rawFields));
    }
}
