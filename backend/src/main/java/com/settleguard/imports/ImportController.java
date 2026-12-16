package com.settleguard.imports;

import com.settleguard.auth.AccountPrincipal;
import com.settleguard.common.ApiFailure;
import com.settleguard.common.DiscoveryPage;
import java.util.Set;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/imports")
class ImportController {
    private static final Logger LOG = LoggerFactory.getLogger(ImportController.class);
    private final ImportService imports;

    ImportController(ImportService imports) {
        this.imports = imports;
    }

    @PostMapping(path = "/internal", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<ImportBatchView> internal(@RequestParam MultiValueMap<String, MultipartFile> files,
                                             @AuthenticationPrincipal AccountPrincipal actor) throws IOException {
        return upload(SourceType.INTERNAL, files, actor);
    }

    @PostMapping(path = "/provider", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<ImportBatchView> provider(@RequestParam MultiValueMap<String, MultipartFile> files,
                                             @AuthenticationPrincipal AccountPrincipal actor) throws IOException {
        return upload(SourceType.PROVIDER, files, actor);
    }

    @GetMapping
    DiscoveryPage<ImportBatchView> list(@AuthenticationPrincipal AccountPrincipal actor,
                                       @RequestParam MultiValueMap<String, String> query) {
        var page = DiscoveryPage.request(query, Set.of("sourceType"));
        var type = DiscoveryPage.filter(query.getFirst("sourceType"), SourceType.class, "INVALID_SOURCE_TYPE");
        return imports.list(actor.organizationId(), type, page);
    }

    @GetMapping("/{id}")
    ImportBatchView get(@PathVariable String id, @AuthenticationPrincipal AccountPrincipal actor) {
        UUID parsed;
        try {
            parsed = UUID.fromString(id);
            if (!parsed.toString().equalsIgnoreCase(id)) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException e) {
            throw new ApiFailure(400, "INVALID_BATCH_ID", "Batch ID must be a UUID.");
        }
        return imports.find(actor.organizationId(), parsed)
                .orElseThrow(() -> new ApiFailure(404, "BATCH_NOT_FOUND", "Batch not found."));
    }

    private ResponseEntity<ImportBatchView> upload(SourceType type, MultiValueMap<String, MultipartFile> files,
                                                   AccountPrincipal actor) throws IOException {
        var supplied = files.get("file");
        if (files.size() != 1 || supplied == null || supplied.size() != 1) {
            throw new ApiFailure(400, "INVALID_FILE_PART", "Supply exactly one file part named file.");
        }
        MultipartFile file = supplied.getFirst();
        ImportService.Outcome result;
        try (var stream = file.getInputStream()) {
            result = imports.upload(actor.organizationId(), type, stream, file.getOriginalFilename());
        }
        LOG.info("Import actor={} source={} batch={} created={}",
                actor.id(), type, result.batch().id(), result.created());
        return ResponseEntity.status(result.created() ? 201 : 200)
                .location(URI.create("/api/v1/imports/" + result.batch().id()))
                .body(result.batch());
    }
}
