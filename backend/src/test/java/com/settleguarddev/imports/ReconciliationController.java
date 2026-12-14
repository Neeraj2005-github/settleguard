package com.settleguarddev.imports;

import com.settleguard.reconciliation.ReconciliationCategory;
import com.settleguard.reconciliation.ReconciliationService;
import com.settleguard.reconciliation.ReconciliationViews;
import com.settleguard.reconciliation.ReportingWindow;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/v1/reconciliations")
class ReconciliationController {
    private static final Set<String> FIELDS = Set.of("internalBatchId", "providerBatchId", "windowStart", "windowEnd");
    private static final Set<String> FILTERS = Set.of("category", "page", "size");
    private static final Pattern OFFSET_TIMESTAMP = Pattern.compile(
            "[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\\.[0-9]{1,6})?(?:Z|[+-][0-9]{2}:[0-9]{2})");

    private final ReconciliationService service;

    ReconciliationController(ReconciliationService service) {
        this.service = service;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<ReconciliationViews.Run> create(
            @RequestAttribute(Gate1ImportConfiguration.ACTOR_ATTRIBUTE) Gate1ImportConfiguration.Actor actor,
            @RequestBody JsonNode body) {
        if (!body.isObject() || body.size() != FIELDS.size()
                || FIELDS.stream().anyMatch(field -> !body.path(field).isString())) {
            throw new ImportProblems.RequestFailure(400, "INVALID_REQUEST",
                    "Supply internalBatchId, providerBatchId, windowStart and windowEnd as strings.");
        }
        var window = window(body.path("windowStart").asString(), body.path("windowEnd").asString());
        var outcome = service.run(actor.organizationId(), uuid(body.path("internalBatchId").asString(), "INVALID_BATCH_ID"),
                uuid(body.path("providerBatchId").asString(), "INVALID_BATCH_ID"), window);
        return ResponseEntity.status(outcome.created() ? 201 : 200)
                .location(URI.create("/api/v1/reconciliations/" + outcome.run().id()))
                .body(outcome.run());
    }

    @GetMapping("/{id}")
    ReconciliationViews.Run get(
            @RequestAttribute(Gate1ImportConfiguration.ACTOR_ATTRIBUTE) Gate1ImportConfiguration.Actor actor,
            @PathVariable String id) {
        return service.get(actor.organizationId(), uuid(id, "INVALID_RUN_ID"));
    }

    @GetMapping("/{id}/results")
    ReconciliationViews.Page results(
            @RequestAttribute(Gate1ImportConfiguration.ACTOR_ATTRIBUTE) Gate1ImportConfiguration.Actor actor,
            @PathVariable String id, @RequestParam MultiValueMap<String, String> filters) {
        if (filters.keySet().stream().anyMatch(field -> !FILTERS.contains(field))
                || filters.values().stream().anyMatch(values -> values.size() != 1)) {
            throw invalidPagination();
        }
        var category = category(filters.getFirst("category"));
        int page = number(filters.getFirst("page"), 0);
        int size = number(filters.getFirst("size"), 25);
        if (size < 1 || size > 100) {
            throw invalidPagination();
        }
        return service.results(actor.organizationId(), uuid(id, "INVALID_RUN_ID"), category, page, size);
    }

    private static UUID uuid(String value, String code) {
        try {
            UUID id = UUID.fromString(value);
            if (id.toString().equalsIgnoreCase(value)) {
                return id;
            }
        } catch (IllegalArgumentException ignored) {
            // Report the same safe error for all malformed values.
        }
        throw new ImportProblems.RequestFailure(400, code, "Identifier must be a UUID.");
    }

    private static ReportingWindow window(String start, String end) {
        try {
            return new ReportingWindow(timestamp(start), timestamp(end));
        } catch (DateTimeParseException | IllegalArgumentException failure) {
            throw new ImportProblems.RequestFailure(400, "INVALID_WINDOW",
                    "Supply a valid offset datetime for each bound and a start before the end.");
        }
    }

    private static Instant timestamp(String value) {
        if (!OFFSET_TIMESTAMP.matcher(value).matches() || value.startsWith("0000")) {
            throw new IllegalArgumentException("Invalid offset datetime");
        }
        return OffsetDateTime.parse(value).toInstant();
    }

    private static ReconciliationCategory category(String value) {
        if (value == null) {
            return null;
        }
        try {
            return ReconciliationCategory.valueOf(value);
        } catch (IllegalArgumentException failure) {
            throw new ImportProblems.RequestFailure(400, "INVALID_CATEGORY", "Unknown reconciliation category.");
        }
    }

    private static int number(String value, int defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        if (value.matches("[0-9]+")) {
            try {
                return Integer.parseInt(value);
            } catch (NumberFormatException ignored) {
                // An out-of-range integer is also invalid pagination.
            }
        }
        throw invalidPagination();
    }

    private static ImportProblems.RequestFailure invalidPagination() {
        return new ImportProblems.RequestFailure(400, "INVALID_PAGINATION",
                "Supply page and size at most once, with page >= 0 and size between 1 and 100.");
    }
}
