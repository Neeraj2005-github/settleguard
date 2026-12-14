package com.settleguard.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.settleguard.auth.AccountPrincipal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

import javax.crypto.spec.SecretKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;

@Component
public class JwtTokens {
    static final String ISSUER = "settleguard";
    static final String AUDIENCE = "settleguard-api";
    static final Duration LIFETIME = Duration.ofMinutes(15);
    private static final Duration SKEW = Duration.ofSeconds(30);
    private final JwtEncoder encoder;
    private final NimbusJwtDecoder decoder;
    private final Clock clock;

    JwtTokens(@Value("${SETTLEGUARD_JWT_KEY:}") String encodedKey, Clock clock) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(encodedKey);
        } catch (IllegalArgumentException e) {
            throw invalidKey();
        }
        if (bytes.length < 32) {
            Arrays.fill(bytes, (byte) 0);
            throw invalidKey();
        }
        var key = new SecretKeySpec(bytes, "HmacSHA256");
        Arrays.fill(bytes, (byte) 0);
        this.clock = clock;
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        this.decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        this.decoder.setJwtValidator(this::validate);
    }

    public AccessToken issue(AccountPrincipal account) {
        Instant issued = clock.instant().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        var claims = JwtClaimsSet.builder().issuer(ISSUER).audience(java.util.List.of(AUDIENCE))
                .subject(account.id().toString()).issuedAt(issued).expiresAt(issued.plus(LIFETIME))
                .claim("organizationId", account.organizationId().toString())
                .claim("credentialVersion", account.credentialVersion()).build();
        var jwt = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims));
        return new AccessToken(jwt.getTokenValue(), "Bearer", LIFETIME.toSeconds());
    }

    JwtDecoder decoder() {
        return decoder;
    }

    private OAuth2TokenValidatorResult validate(Jwt jwt) {
        Instant now = clock.instant();
        Instant issued = jwt.getIssuedAt();
        Instant expires = jwt.getExpiresAt();
        Instant before = jwt.getNotBefore();
        Object version = jwt.getClaims().get("credentialVersion");
        var audiences = jwt.getAudience();
        boolean valid = ISSUER.equals(jwt.getClaimAsString("iss")) && audiences != null && audiences.contains(AUDIENCE)
                && canonicalUuid(jwt.getClaims().get("sub")) && canonicalUuid(jwt.getClaims().get("organizationId"))
                && (version instanceof Integer || version instanceof Long) && ((Number) version).longValue() >= 0
                && issued != null && expires != null && expires.isAfter(issued)
                && Duration.between(issued, expires).compareTo(LIFETIME) <= 0
                && !issued.isAfter(now.plus(SKEW)) && expires.isAfter(now.minus(SKEW))
                && (before == null || !before.isAfter(now.plus(SKEW)));
        return valid ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid access token.", null));
    }

    private static boolean canonicalUuid(Object claim) {
        if (!(claim instanceof String value)) {
            return false;
        }
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static IllegalStateException invalidKey() {
        return new IllegalStateException("SETTLEGUARD_JWT_KEY must contain at least 32 random bytes encoded as Base64.");
    }

    public record AccessToken(String accessToken, String tokenType, long expiresIn) {
        @Override
        public String toString() {
            return "AccessToken[redacted]";
        }
    }
}
