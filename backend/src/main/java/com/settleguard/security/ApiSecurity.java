package com.settleguard.security;

import com.settleguard.auth.Passwords;
import com.settleguard.auth.UserService;
import com.settleguard.common.ApiProblems;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.DefaultCorsProcessor;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Configuration(proxyBeanMethods = false)
class ApiSecurity {
    @Bean
    Clock securityClock() {
        return Clock.systemUTC();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return Passwords.encoder();
    }

    @Bean
    SecurityFilterChain api(HttpSecurity http, JwtTokens tokens, UserService users, JsonMapper json,
                            @Value("${SETTLEGUARD_CORS_ORIGINS:}") String origins) throws Exception {
        var entry = (org.springframework.security.web.AuthenticationEntryPoint) (request, response, failure) -> {
            response.setHeader("WWW-Authenticate", "Bearer");
            problem(json, response, 401, "UNAUTHENTICATED", "A valid bearer token is required.", request.getRequestURI());
        };
        var denied = (org.springframework.security.web.access.AccessDeniedHandler) (request, response, failure) ->
                problem(json, response, 403, "FORBIDDEN", "Access is denied.", request.getRequestURI());

        http.addFilterBefore(cors(origins, json), CsrfFilter.class)
                .csrf(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(entry).accessDeniedHandler(denied))
                .oauth2ResourceServer(server -> server.authenticationEntryPoint(entry).accessDeniedHandler(denied)
                        .jwt(jwt -> jwt.decoder(tokens.decoder()).jwtAuthenticationConverter(access -> {
                            var principal = users.current(UUID.fromString(access.getClaimAsString("organizationId")),
                                            UUID.fromString(access.getSubject()),
                                            ((Number) access.getClaims().get("credentialVersion")).longValue())
                                    .orElseThrow(() -> new BadCredentialsException("Invalid credentials."));
                            return UsernamePasswordAuthenticationToken.authenticated(principal, null,
                                    List.of(new SimpleGrantedAuthority("ROLE_" + principal.role().name())));
                        })))
                .authorizeHttpRequests(routes -> routes
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/password").hasAnyRole("ADMIN", "OPERATOR")
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/me").hasAnyRole("ADMIN", "OPERATOR")
                        .requestMatchers(HttpMethod.POST, "/api/v1/users").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/users", "/api/v1/users/{id}").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/users/{id}").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/imports/internal", "/api/v1/imports/provider",
                                "/api/v1/reconciliations").hasRole("OPERATOR")
                        .requestMatchers(HttpMethod.GET, "/api/v1/imports/{id}", "/api/v1/reconciliations/{id}",
                                "/api/v1/reconciliations/{id}/results", "/api/v1/reports/reconciliations/{id}.csv",
                                "/api/v1/imports", "/api/v1/reconciliations", "/api/v1/investigations",
                                "/api/v1/investigations/assignees")
                                .hasRole("OPERATOR")
                        .requestMatchers(HttpMethod.POST, "/api/v1/investigations", "/api/v1/investigations/{id}/notes")
                                .hasRole("OPERATOR")
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/investigations/{id}").hasRole("OPERATOR")
                        .requestMatchers(HttpMethod.GET, "/api/v1/investigations/{id}", "/api/v1/investigations/{id}/notes",
                                "/api/v1/investigations/{id}/audit").hasRole("OPERATOR")
                        .anyRequest().denyAll());
        return http.build();
    }

    private static CorsFilter cors(String configured, JsonMapper json) {
        var config = new CorsConfiguration();
        List<String> origins = configured.isBlank() ? List.of()
                : Arrays.stream(configured.split(",", -1)).map(String::trim).map(ApiSecurity::origin).toList();
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(List.of("GET", "POST", "PATCH", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        config.setExposedHeaders(List.of("Location", "Content-Disposition", "WWW-Authenticate", "Retry-After"));
        config.setAllowCredentials(false);
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/v1/**", config);
        var filter = new CorsFilter(source);
        filter.setCorsProcessor(new DefaultCorsProcessor() {
            @Override
            protected void rejectRequest(ServerHttpResponse response) throws IOException {
                var servlet = ((ServletServerHttpResponse) response).getServletResponse();
                problem(json, servlet, 403, "ORIGIN_FORBIDDEN", "Cross-origin request is not permitted.", "/api/v1");
            }
        });
        return filter;
    }

    private static String origin(String value) {
        try {
            URI uri = URI.create(value);
            if (("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) && uri.getHost() != null
                    && uri.getUserInfo() == null && uri.getRawQuery() == null && uri.getFragment() == null
                    && uri.getPath().isEmpty() && uri.getPort() != 0 && uri.getPort() <= 65535) {
                return value;
            }
        } catch (IllegalArgumentException ignored) {
            // The configured value is not echoed into startup errors.
        }
        throw new IllegalStateException("SETTLEGUARD_CORS_ORIGINS must contain explicit HTTP or HTTPS origins.");
    }

    private static void problem(JsonMapper json, HttpServletResponse response, int status, String code,
                                String detail, String path) throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        json.writeValue(response.getOutputStream(), ApiProblems.body(path, status, code, detail));
    }
}
