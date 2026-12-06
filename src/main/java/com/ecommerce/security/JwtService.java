package com.ecommerce.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;

import java.util.Date;
import java.util.function.Function;

@Service
public class JwtService {

    private static final int MIN_KEY_BYTES = 32;

    @Value("${jwt.secret}")
    private String secretKey;

    @Value("${jwt.expiration}")
    private long jwtExpiration;

    @PostConstruct
    void validateConfiguration() {
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalStateException("JWT_SECRET must be configured and non-blank.");
        }
        byte[] keyBytes;
        try {
            keyBytes = Decoders.BASE64.decode(secretKey.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("JWT_SECRET must be a valid Base64-encoded key.", e);
        }
        if (keyBytes.length < MIN_KEY_BYTES) {
            throw new IllegalStateException("JWT_SECRET must decode to at least 256 bits (32 bytes).");
        }
        if (jwtExpiration <= 0) {
            throw new IllegalStateException("jwt.expiration must be greater than 0 ms.");
        }
    }


    // Generate JWT token with default tokenVersion 0
    public String generateToken(UserDetails userDetails) {
        return generateToken(userDetails, 0);
    }

    // Generate JWT token bound to user's tokenVersion
    public String generateToken(UserDetails userDetails, int tokenVersion) {

        return Jwts.builder()
                .subject(userDetails.getUsername())
                .claim("tv", tokenVersion)
                .issuedAt(new Date(System.currentTimeMillis()))
                .expiration(
                        new Date(
                                System.currentTimeMillis()
                                        + jwtExpiration
                        )
                )
                .signWith(getSigningKey())
                .compact();
    }

    // Extract token version claim (defaults to 0 if absent in legacy tokens)
    public int extractTokenVersion(String token) {
        Integer tv = extractClaim(token, claims -> claims.get("tv", Integer.class));
        return tv != null ? tv : 0;
    }


    // Extract username/email from JWT
    public String extractUsername(String token) {

        return extractClaim(
                token,
                Claims::getSubject
        );
    }


    // Check whether JWT is valid for an active, unlocked user and current tokenVersion
    public boolean isTokenValid(
            String token,
            UserDetails userDetails
    ) {

        String username =
                extractUsername(token);

        boolean versionMatches = true;
        if (userDetails instanceof CustomUserDetails customUserDetails) {
            versionMatches = extractTokenVersion(token) == customUserDetails.getTokenVersion();
        }

        return username.equals(userDetails.getUsername())
                && !isTokenExpired(token)
                && versionMatches
                && userDetails.isEnabled()
                && userDetails.isAccountNonLocked();
    }


    // Check token expiration
    private boolean isTokenExpired(String token) {

        return extractExpiration(token)
                .before(new Date());
    }


    // Extract expiration date
    private Date extractExpiration(String token) {

        return extractClaim(
                token,
                Claims::getExpiration
        );
    }


    // Extract a particular claim
    public <T> T extractClaim(
            String token,
            Function<Claims, T> claimsResolver
    ) {

        Claims claims =
                extractAllClaims(token);

        return claimsResolver.apply(claims);
    }


    // Extract all JWT claims
    private Claims extractAllClaims(String token) {

        return Jwts.parser()
                .verifyWith(getSigningKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }


    // Create signing key
    private SecretKey getSigningKey() {

        byte[] keyBytes =
                Decoders.BASE64.decode(secretKey.trim());

        return Keys.hmacShaKeyFor(keyBytes);
    }
}