// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.files;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Registers the file storage settings.
 */
@Configuration
@EnableConfigurationProperties(FilesProperties.class)
public class FilesConfiguration {
}
