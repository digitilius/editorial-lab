// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.files;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import java.time.Duration;

/**
 * Settings of file storage and signed file URLs ({@code editorial.files.*}).
 */
@ConfigurationProperties(prefix = "editorial.files")
public class FilesProperties {

    /**
     * HMAC key for signed file URLs, at least 32 characters. When empty, a random key is generated at
     * startup: signed URLs then stop working after a restart and cannot be shared between instances.
     */
    private String signingSecret = "";

    /** Lifetime of a signed file URL. */
    private Duration urlTtl = Duration.ofMinutes(15);

    /**
     * Absolute base URL of the core used in signed file URLs, for example {@code https://lab.example.com}.
     * When empty, the base URL is taken from the current HTTP request.
     */
    private String publicBaseUrl = "";

    /** Largest accepted image upload. */
    private DataSize maxImageSize = DataSize.ofMegabytes(10);

    public String getSigningSecret() {
        return signingSecret;
    }

    public void setSigningSecret(String signingSecret) {
        this.signingSecret = signingSecret;
    }

    public Duration getUrlTtl() {
        return urlTtl;
    }

    public void setUrlTtl(Duration urlTtl) {
        this.urlTtl = urlTtl;
    }

    public String getPublicBaseUrl() {
        return publicBaseUrl;
    }

    public void setPublicBaseUrl(String publicBaseUrl) {
        this.publicBaseUrl = publicBaseUrl;
    }

    public DataSize getMaxImageSize() {
        return maxImageSize;
    }

    public void setMaxImageSize(DataSize maxImageSize) {
        this.maxImageSize = maxImageSize;
    }
}
