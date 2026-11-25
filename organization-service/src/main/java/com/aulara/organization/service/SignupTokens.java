package com.aulara.organization.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Verification-token minting and hashing (Phase 25). The raw token is a 256-bit URL-safe secret sent
 * only in the email link; the database stores its SHA-256 hash, so the token table is never a set of
 * usable links (a plain hash is right here — the token is already high-entropy, so it needs no salt
 * or slow KDF, unlike a password).
 */
public final class SignupTokens {

    private static final SecureRandom RANDOM = new SecureRandom();

    private SignupTokens() {
    }

    public static String generate() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(rawToken.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(64);
            for (byte b : digest) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
