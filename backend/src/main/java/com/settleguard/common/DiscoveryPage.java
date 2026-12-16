package com.settleguard.common;

import org.springframework.data.domain.PageRequest;
import org.springframework.util.MultiValueMap;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

public record DiscoveryPage<T>(List<T> items, int page, int size, long totalElements, int totalPages) {
    public static PageRequest request(MultiValueMap<String, String> query, Set<String> filters) {
        if (query.entrySet().stream().anyMatch(entry -> entry.getValue().size() != 1
                || (!Set.of("page", "size").contains(entry.getKey()) && !filters.contains(entry.getKey())))) {
            throw invalid();
        }
        int size = number(query.getFirst("size"), 25);
        if (size < 1 || size > 100) throw invalid();
        return PageRequest.of(number(query.getFirst("page"), 0), size);
    }

    public static <T> DiscoveryPage<T> read(PageRequest request, long count, Supplier<List<T>> items) {
        var content = request.getOffset() >= count || request.getOffset() > Integer.MAX_VALUE ? List.<T>of() : items.get();
        return new DiscoveryPage<>(content, request.getPageNumber(), request.getPageSize(), count,
                Math.toIntExact(Math.ceilDiv(count, request.getPageSize())));
    }

    public static <E extends Enum<E>> E filter(String value, Class<E> type, String code) {
        if (value == null) return null;
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException failure) {
            throw new ApiFailure(400, code, "Unsupported filter value.");
        }
    }

    private static int number(String value, int fallback) {
        if (value == null) return fallback;
        if (value.matches("[0-9]+")) {
            try {
                return Integer.parseInt(value);
            } catch (NumberFormatException ignored) {
                // Values beyond the supported integer range use the same problem response.
            }
        }
        throw invalid();
    }

    private static ApiFailure invalid() {
        return new ApiFailure(400, "INVALID_PAGINATION", "Supply a nonnegative page and a size between 1 and 100.");
    }
}
