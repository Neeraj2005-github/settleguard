package com.settleguard.reporting;

import com.settleguard.auth.AccountPrincipal;
import com.settleguard.common.ApiFailure;
import com.settleguard.reconciliation.ReconciliationService;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@RestController
class ReportingController {
    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final ReconciliationService reconciliation;

    ReportingController(ReconciliationService reconciliation) {
        this.reconciliation = reconciliation;
    }

    @GetMapping("/api/v1/reports/reconciliations/{id}.csv")
    ResponseEntity<byte[]> download(@AuthenticationPrincipal AccountPrincipal actor, @PathVariable String id,
                                    @RequestParam MultiValueMap<String, String> parameters) {
        if (!parameters.isEmpty()) {
            throw new ApiFailure(400, "INVALID_REQUEST", "Report downloads do not accept query parameters.");
        }
        UUID runId = runId(id);
        byte[] csv = ReconciliationCsv.write(reconciliation.reportRows(actor.organizationId(), runId));
        return ResponseEntity.ok().contentType(CSV).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename(runId)).build().toString())
                .body(csv);
    }

    static String filename(UUID runId) {
        return "reconciliation-" + runId + ".csv";
    }

    private static UUID runId(String value) {
        try {
            UUID id = UUID.fromString(value);
            if (id.toString().equalsIgnoreCase(value)) {
                return id;
            }
        } catch (IllegalArgumentException ignored) {
            // Map malformed and noncanonical IDs to the same safe response.
        }
        throw new ApiFailure(400, "INVALID_RUN_ID", "Identifier must be a UUID.");
    }
}
