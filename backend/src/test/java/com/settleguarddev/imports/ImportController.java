package com.settleguarddev.imports;

import com.settleguard.imports.ImportBatchView;
import com.settleguard.imports.ImportService;
import com.settleguard.imports.SourceType;
import jakarta.servlet.http.HttpServletRequest;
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
                                             HttpServletRequest request) throws IOException {
        return upload(SourceType.INTERNAL, files, request);
    }

    @PostMapping(path = "/provider", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<ImportBatchView> provider(@RequestParam MultiValueMap<String, MultipartFile> files,
                                             HttpServletRequest request) throws IOException {
        return upload(SourceType.PROVIDER, files, request);
    }

    @GetMapping("/{id}")
    ImportBatchView get(@PathVariable String id, HttpServletRequest request) {
        UUID parsed;
        try {
            parsed = UUID.fromString(id);
            if (!parsed.toString().equalsIgnoreCase(id)) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException e) {
            throw new ImportProblems.RequestFailure(400, "INVALID_BATCH_ID", "Batch ID must be a UUID.");
        }
        return imports.find(actor(request).organizationId(), parsed)
                .orElseThrow(() -> new ImportProblems.RequestFailure(404, "BATCH_NOT_FOUND", "Batch not found."));
    }

    private ResponseEntity<ImportBatchView> upload(SourceType type, MultiValueMap<String, MultipartFile> files,
                                                   HttpServletRequest request) throws IOException {
        var supplied = files.get("file");
        if (files.size() != 1 || supplied == null || supplied.size() != 1) {
            throw new ImportProblems.RequestFailure(400, "INVALID_FILE_PART", "Supply exactly one file part named file.");
        }
        MultipartFile file = supplied.getFirst();
        var actor = actor(request);
        ImportService.Outcome result;
        try (var stream = file.getInputStream()) {
            result = imports.upload(actor.organizationId(), type, stream, file.getOriginalFilename());
        }
        LOG.info("Gate 1 import actor={} source={} batch={} created={}",
                actor.name(), type, result.batch().id(), result.created());
        return ResponseEntity.status(result.created() ? 201 : 200)
                .location(URI.create("/api/v1/imports/" + result.batch().id()))
                .body(result.batch());
    }

    private static Gate1ImportConfiguration.Actor actor(HttpServletRequest request) {
        if (request.getAttribute(Gate1ImportConfiguration.ACTOR_ATTRIBUTE) instanceof Gate1ImportConfiguration.Actor actor) {
            return actor;
        }
        throw new ImportProblems.RequestFailure(401, "UNAUTHENTICATED", "A valid bearer token is required.");
    }
}
