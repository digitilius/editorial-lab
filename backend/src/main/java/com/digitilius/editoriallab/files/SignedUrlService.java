// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.files;

import io.jmix.core.TimeSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * Issues and verifies signed temporary file URLs: {@code /files/{kind}/{id}?exp={epochSeconds}&sig={hmac}}.
 * <p>
 * The signature is HMAC-SHA256 over the kind, the id and the expiry, so a URL cannot be reused for another
 * file or extended. Whoever holds a valid URL can download the file until it expires; access is checked
 * when the URL is issued.
 */
@Component("editlab_SignedUrlService")
public class SignedUrlService {

    public static final String PATH_PREFIX = "/files";

    static final int MIN_SECRET_LENGTH = 32;

    private static final Logger log = LoggerFactory.getLogger(SignedUrlService.class);
    private static final String ALGORITHM = "HmacSHA256";

    private final FilesProperties properties;
    private final TimeSource timeSource;
    private final SecretKeySpec key;

    public SignedUrlService(FilesProperties properties, TimeSource timeSource) {
        this.properties = properties;
        this.timeSource = timeSource;
        this.key = new SecretKeySpec(secretBytes(properties.getSigningSecret()), ALGORITHM);
    }

    /** Issues a URL that lives for {@code editorial.files.url-ttl}. */
    public SignedUrl issue(FileKind kind, UUID id) {
        return issue(kind, id, now().plus(properties.getUrlTtl()));
    }

    /** Issues a URL that stops working at {@code expiresAt} (rounded down to a second). */
    public SignedUrl issue(FileKind kind, UUID id, Instant expiresAt) {
        long exp = expiresAt.getEpochSecond();
        String url = baseUrl() + PATH_PREFIX + "/" + kind.pathSegment() + "/" + id
                + "?exp=" + exp + "&sig=" + signature(kind, id, exp);
        return new SignedUrl(URI.create(url), Instant.ofEpochSecond(exp));
    }

    /** Checks the signature and the expiry of a URL. */
    public boolean verify(FileKind kind, UUID id, long exp, @Nullable String sig) {
        if (sig == null || exp <= now().getEpochSecond()) {
            return false;
        }
        byte[] expected = signature(kind, id, exp).getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, sig.getBytes(StandardCharsets.US_ASCII));
    }

    /** Seconds until {@code exp}, never negative. */
    public long secondsLeft(long exp) {
        return Math.max(0, exp - now().getEpochSecond());
    }

    private String signature(FileKind kind, UUID id, long exp) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            byte[] digest = mac.doFinal((kind.pathSegment() + "\n" + id + "\n" + exp)
                    .getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC-SHA256 is not available", exception);
        }
    }

    private String baseUrl() {
        String configured = properties.getPublicBaseUrl();
        if (configured != null && !configured.isBlank()) {
            return configured.endsWith("/") ? configured.substring(0, configured.length() - 1) : configured;
        }
        if (RequestContextHolder.getRequestAttributes() == null) {
            throw new IllegalStateException(
                    "editorial.files.public-base-url must be set to issue file URLs outside an HTTP request");
        }
        return ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
    }

    private Instant now() {
        return timeSource.now().toInstant();
    }

    private static byte[] secretBytes(@Nullable String secret) {
        if (secret == null || secret.isBlank()) {
            log.warn("editorial.files.signing-secret is not set: using a random key, so signed file URLs "
                    + "stop working after a restart and cannot be shared between instances");
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            return random;
        }
        if (secret.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException(
                    "editorial.files.signing-secret must be at least " + MIN_SECRET_LENGTH + " characters");
        }
        return secret.getBytes(StandardCharsets.UTF_8);
    }
}
