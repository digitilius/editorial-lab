// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import com.digitilius.editoriallab.api.error.ApiException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UrlSourceValidatorTest {

    @Test
    void acceptsHttpAndHttpsAndStripsFragment() {
        String normalized = UrlSourceValidator.validateAndNormalize("  https://Example.com/path#frag  ");
        assertThat(normalized).isEqualTo("https://Example.com/path");
    }

    @Test
    void rejectsMissingBlankUserinfoWrongSchemeAndLocalhost() {
        assertThatThrownBy(() -> UrlSourceValidator.validateAndNormalize(null))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("url is required");
        assertThatThrownBy(() -> UrlSourceValidator.validateAndNormalize("   "))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> UrlSourceValidator.validateAndNormalize("ftp://example.com/a"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("url is not valid");
        assertThatThrownBy(() -> UrlSourceValidator.validateAndNormalize("https://user@example.com"))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> UrlSourceValidator.validateAndNormalize("https://localhost/x"))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> UrlSourceValidator.validateAndNormalize("https://evil.localhost/x"))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> UrlSourceValidator.validateAndNormalize("javascript:alert(1)"))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void rejectsTooLongAndPrivateLiteral() {
        String longUrl = "https://example.com/" + "a".repeat(UrlSourceValidator.MAX_URL_LENGTH);
        assertThatThrownBy(() -> UrlSourceValidator.validateAndNormalize(longUrl))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> UrlSourceValidator.validateAndNormalize("http://127.0.0.1/"))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void resolveRedirectResolvesRelativePath() throws Exception {
        var base = UrlSourceValidator.validateFetchTarget(new java.net.URI("https://example.com/a/b"));
        var target = UrlSourceValidator.resolveRedirect(base, "../c");
        assertThat(target.toString()).isEqualTo("https://example.com/c");
    }
}
