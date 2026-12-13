// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.files;

import io.jmix.core.TimeSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SignedUrlServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-13T12:00:00Z");
    private static final String SECRET = "test-signing-secret-of-at-least-32-chars";

    private SignedUrlService service;

    @BeforeEach
    void setUp() {
        service = new SignedUrlService(properties(SECRET), fixedClock());
    }

    @Test
    void issuedUrlVerifiesUntilItExpires() {
        UUID id = UUID.randomUUID();
        SignedUrl signed = service.issue(FileKind.MEDIA, id);

        assertThat(signed.url().toString())
                .startsWith("https://lab.example.test/files/media/" + id + "?exp=");
        assertThat(signed.expiresAt()).isEqualTo(NOW.plusSeconds(900));
        Query query = Query.of(signed.url());
        assertThat(service.verify(FileKind.MEDIA, id, query.exp(), query.sig())).isTrue();
        assertThat(service.secondsLeft(query.exp())).isEqualTo(900);
    }

    @Test
    void tamperedOrExpiredUrlIsRejected() {
        UUID id = UUID.randomUUID();
        Query query = Query.of(service.issue(FileKind.MEDIA, id).url());

        assertThat(service.verify(FileKind.MEDIA, UUID.randomUUID(), query.exp(), query.sig())).isFalse();
        assertThat(service.verify(FileKind.EXPORT, id, query.exp(), query.sig())).isFalse();
        assertThat(service.verify(FileKind.MEDIA, id, query.exp() + 3600, query.sig())).isFalse();
        assertThat(service.verify(FileKind.MEDIA, id, query.exp(), query.sig() + "x")).isFalse();
        assertThat(service.verify(FileKind.MEDIA, id, query.exp(), null)).isFalse();

        Query expired = Query.of(service.issue(FileKind.MEDIA, id, NOW).url());
        assertThat(service.verify(FileKind.MEDIA, id, expired.exp(), expired.sig())).isFalse();
    }

    @Test
    void urlsOfAnotherKeyAreRejected() {
        UUID id = UUID.randomUUID();
        SignedUrlService other = new SignedUrlService(properties(SECRET + "-other"), fixedClock());
        Query query = Query.of(other.issue(FileKind.MEDIA, id).url());

        assertThat(service.verify(FileKind.MEDIA, id, query.exp(), query.sig())).isFalse();
    }

    @Test
    void shortSecretIsRefusedAndEmptySecretFallsBackToRandomKey() {
        assertThatThrownBy(() -> new SignedUrlService(properties("too-short"), fixedClock()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32");

        SignedUrlService random = new SignedUrlService(properties(""), fixedClock());
        UUID id = UUID.randomUUID();
        Query query = Query.of(random.issue(FileKind.MEDIA, id).url());
        assertThat(random.verify(FileKind.MEDIA, id, query.exp(), query.sig())).isTrue();
        assertThat(service.verify(FileKind.MEDIA, id, query.exp(), query.sig())).isFalse();
    }

    private static FilesProperties properties(String secret) {
        FilesProperties properties = new FilesProperties();
        properties.setSigningSecret(secret);
        properties.setPublicBaseUrl("https://lab.example.test/");
        return properties;
    }

    private static TimeSource fixedClock() {
        TimeSource timeSource = mock(TimeSource.class);
        when(timeSource.now()).thenReturn(ZonedDateTime.ofInstant(NOW, ZoneOffset.UTC));
        return timeSource;
    }

    private record Query(long exp, String sig) {

        static Query of(URI url) {
            long exp = 0;
            String sig = null;
            for (String pair : url.getRawQuery().split("&")) {
                String[] parts = pair.split("=", 2);
                if (parts[0].equals("exp")) {
                    exp = Long.parseLong(parts[1]);
                } else if (parts[0].equals("sig")) {
                    sig = parts[1];
                }
            }
            return new Query(exp, sig);
        }
    }
}
