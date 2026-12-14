package com.settleguard.auth;

import com.settleguard.common.ApiFailure;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

final class AuthRequests {
    private AuthRequests() {
    }

    static void strings(JsonNode body, String... names) {
        if (!body.isObject() || body.size() != names.length) {
            throw invalid("Supply only the documented fields.");
        }
        for (String name : names) {
            if (!body.path(name).isString()) {
                throw invalid("Supply the required fields as strings.");
            }
        }
    }

    static UUID userId(String value) {
        try {
            UUID id = UUID.fromString(value);
            if (id.toString().equalsIgnoreCase(value)) {
                return id;
            }
        } catch (IllegalArgumentException ignored) {
            // Use the same response for all malformed UUIDs.
        }
        throw invalid("User ID must be a UUID.");
    }

    static ApiFailure invalid(String detail) {
        return new ApiFailure(400, "INVALID_REQUEST", detail);
    }
}
