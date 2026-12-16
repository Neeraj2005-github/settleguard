package com.settleguard.investigation;

import com.settleguard.audit.AuditView;
import com.settleguard.auth.AccountPrincipal;
import com.settleguard.auth.UserService;
import com.settleguard.common.ApiFailure;
import com.settleguard.common.DiscoveryPage;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/investigations")
class InvestigationController {
    private final InvestigationService service;
    private final UserService users;

    InvestigationController(InvestigationService service, UserService users) {
        this.service = service;
        this.users = users;
    }

    @GetMapping
    DiscoveryPage<InvestigationViews.Item> list(@AuthenticationPrincipal AccountPrincipal actor,
                                               @RequestParam MultiValueMap<String, String> query) {
        var page = DiscoveryPage.request(query, Set.of("status"));
        return service.list(actor, DiscoveryPage.filter(query.getFirst("status"), CaseStatus.class, "INVALID_CASE_STATUS"), page);
    }

    @GetMapping("/assignees")
    DiscoveryPage<UserService.Assignee> assignees(@AuthenticationPrincipal AccountPrincipal actor,
                                                 @RequestParam MultiValueMap<String, String> query) {
        return users.assignees(actor, DiscoveryPage.request(query, Set.of()));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<InvestigationViews.Case> open(@AuthenticationPrincipal AccountPrincipal actor,
                                                 @RequestBody JsonNode body) {
        fields(body, Set.of("resultId"));
        var opened = service.open(actor, uuid(body.path("resultId")));
        return opened.created()
                ? ResponseEntity.created(URI.create("/api/v1/investigations/" + opened.detail().id())).body(opened.detail())
                : ResponseEntity.ok(opened.detail());
    }

    @GetMapping("/{id}")
    InvestigationViews.Case get(@AuthenticationPrincipal AccountPrincipal actor, @PathVariable String id,
                                @RequestParam(required = false) String includeEvidence) {
        if (includeEvidence == null || "false".equals(includeEvidence)) return service.get(actor, uuid(id));
        if ("true".equals(includeEvidence)) return service.detail(actor, uuid(id));
        throw invalid("IncludeEvidence must be true or false.");
    }

    @PatchMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    InvestigationViews.Case patch(@AuthenticationPrincipal AccountPrincipal actor, @PathVariable String id,
                                 @RequestBody JsonNode body) {
        fields(body, Set.of("expectedVersion", "status", "assigneeId", "reason"));
        long expected = version(body);
        boolean assign = body.has("assigneeId");
        CaseStatus status = body.has("status") ? status(body.path("status")) : null;
        if (status == null && !assign) {
            throw invalid("Supply at least one of status and assigneeId.");
        }
        if (body.has("reason") && status == null) {
            throw invalid("Reason requires a status transition.");
        }
        String reason = body.has("reason") ? content(body.path("reason"), 500) : null;
        UUID assignee = assign && !body.path("assigneeId").isNull() ? uuid(body.path("assigneeId")) : null;
        return service.update(actor, uuid(id), new InvestigationService.Patch(expected, status, assign, assignee, reason));
    }

    @PostMapping(path = "/{id}/notes", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<InvestigationViews.AddedNote> addNote(@AuthenticationPrincipal AccountPrincipal actor,
                                                         @PathVariable String id, @RequestBody JsonNode body) {
        fields(body, Set.of("expectedVersion", "body"));
        return ResponseEntity.status(201).body(service.addNote(actor, uuid(id), version(body), content(body.path("body"), 2000)));
    }

    @GetMapping("/{id}/notes")
    InvestigationViews.Page<InvestigationViews.Note> notes(@AuthenticationPrincipal AccountPrincipal actor,
            @PathVariable String id, @RequestParam MultiValueMap<String, String> query) {
        return service.notes(actor, uuid(id), pagination(query));
    }

    @GetMapping("/{id}/audit")
    InvestigationViews.Page<AuditView> audit(@AuthenticationPrincipal AccountPrincipal actor,
            @PathVariable String id, @RequestParam MultiValueMap<String, String> query) {
        return service.audit(actor, uuid(id), pagination(query));
    }

    private static void fields(JsonNode body, Set<String> allowed) {
        if (!body.isObject() || !allowed.containsAll(body.propertyNames())) {
            throw invalid("Supply only the documented fields.");
        }
    }

    private static long version(JsonNode body) {
        var version = body.path("expectedVersion");
        if (!version.isIntegralNumber() || !version.canConvertToLong() || version.asLong() < 0) {
            throw invalid("ExpectedVersion must be a nonnegative whole number in the signed 64-bit range.");
        }
        return version.asLong();
    }

    private static String content(JsonNode node, int max) {
        String value = node.isString() ? node.asString().strip() : "";
        if (value.isBlank() || value.indexOf(0) >= 0 || value.codePointCount(0, value.length()) > max) {
            throw invalid("Text must be nonblank and at most " + max + " characters.");
        }
        return value;
    }

    private static CaseStatus status(JsonNode node) {
        if (node.isString()) {
            try {
                return CaseStatus.valueOf(node.asString());
            } catch (IllegalArgumentException ignored) {
                // Report the same safe error for all unrecognized values.
            }
        }
        throw invalid("Supply a valid case status.");
    }

    private static UUID uuid(JsonNode node) {
        if (!node.isString()) {
            throw invalid("Identifier must be a UUID.");
        }
        return uuid(node.asString());
    }

    private static UUID uuid(String text) {
        try {
            UUID id = UUID.fromString(text);
            if (id.toString().equalsIgnoreCase(text)) {
                return id;
            }
        } catch (IllegalArgumentException ignored) {
            // Do not reflect the supplied value.
        }
        throw invalid("Identifier must be a UUID.");
    }

    private static PageRequest pagination(MultiValueMap<String, String> query) {
        if (!Set.of("page", "size").containsAll(query.keySet())
                || query.values().stream().anyMatch(values -> values.size() != 1)) {
            throw badPage();
        }
        int page = number(query.getFirst("page"), 0);
        int size = number(query.getFirst("size"), 25);
        if (size < 1 || size > 100) {
            throw badPage();
        }
        return PageRequest.of(page, size);
    }

    private static int number(String text, int fallback) {
        if (text == null) {
            return fallback;
        }
        if (text.matches("[0-9]+")) {
            try {
                return Integer.parseInt(text);
            } catch (NumberFormatException ignored) {
                // A value outside the integer range is invalid pagination.
            }
        }
        throw badPage();
    }

    private static ApiFailure invalid(String detail) {
        return new ApiFailure(400, "INVALID_REQUEST", detail);
    }

    private static ApiFailure badPage() {
        return new ApiFailure(400, "INVALID_PAGINATION", "Supply a nonnegative page and a size between 1 and 100.");
    }
}
