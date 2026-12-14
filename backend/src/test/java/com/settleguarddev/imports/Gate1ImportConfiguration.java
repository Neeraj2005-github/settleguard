package com.settleguarddev.imports;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.UUID;

@Configuration(proxyBeanMethods = false)
@Import({ImportController.class, ReconciliationController.class, ImportProblems.class})
class Gate1ImportConfiguration {
    static final String ACTOR_ATTRIBUTE = "com.settleguarddev.imports.Gate1ImportConfiguration.actor";
    static final UUID DEMO_ORG = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final Actor DEMO_ACTOR = new Actor("gate1-demo-operator", DEMO_ORG);
    private static final String BASE = "/api/v1/imports/";

    record Actor(String name, UUID organizationId) {
    }

    @Bean
    FilterRegistrationBean<Filter> gate1Filter(@Value("${settleguard.gate1.token}") String token,
                                               JsonMapper json) {
        byte[] expected = ("Bearer " + token).getBytes(StandardCharsets.US_ASCII);
        Filter filter = (request, response, chain) -> {
            var http = (HttpServletRequest) request;
            var result = (HttpServletResponse) response;
            String path = http.getRequestURI();
            String method = http.getMethod();
            boolean upload = "POST".equals(method)
                    && (path.equals(BASE + "internal") || path.equals(BASE + "provider"));
            boolean lookup = "GET".equals(method) && path.startsWith(BASE)
                    && path.length() > BASE.length() && path.indexOf('/', BASE.length()) < 0;
            boolean reconciliation = "POST".equals(method) && path.equals("/api/v1/reconciliations")
                    || "GET".equals(method) && path.matches("/api/v1/reconciliations/[^/]+(?:/results)?");
            if (!upload && !lookup && !reconciliation) {
                send(result, http, json, 404, "NOT_FOUND", "Route not found.");
                return;
            }
            var headers = Collections.list(http.getHeaders("Authorization"));
            if (headers.size() != 1
                    || !MessageDigest.isEqual(expected, headers.getFirst().getBytes(StandardCharsets.UTF_8))) {
                result.setHeader("WWW-Authenticate", "Bearer");
                send(result, http, json, 401, "UNAUTHENTICATED", "A valid bearer token is required.");
                return;
            }
            if (http.getHeader("Origin") != null) {
                send(result, http, json, 403, "ORIGIN_FORBIDDEN", "Browser origins are disabled in Gate 1.");
                return;
            }
            http.setAttribute(ACTOR_ATTRIBUTE, DEMO_ACTOR);
            chain.doFilter(request, response);
        };
        var registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.setDispatcherTypes(DispatcherType.REQUEST);
        registration.addUrlPatterns("/*");
        return registration;
    }

    private static void send(HttpServletResponse response, HttpServletRequest request, JsonMapper json,
                             int status, String code, String detail) throws java.io.IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        json.writeValue(response.getOutputStream(), ImportProblems.body(request, status, code, detail));
    }
}
