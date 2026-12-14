package com.settleguard.reconciliation;

import java.util.UUID;

record RunIdentity(UUID organizationId, UUID internalBatchId, UUID providerBatchId,
                   ReportingWindow window, RuleVersion ruleVersion) {
}
