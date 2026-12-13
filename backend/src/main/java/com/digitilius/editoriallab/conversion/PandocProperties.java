// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import java.time.Duration;

/**
 * Settings of the external Pandoc process used for import and export (step 1.6).
 */
@ConfigurationProperties(prefix = "editorial.pandoc")
public class PandocProperties {

    /** Pandoc executable: a name on {@code PATH} or an absolute path. */
    private String executable = "pandoc";

    /** Wall-clock limit for one Pandoc run; the process is killed when it is exceeded. */
    private Duration timeout = Duration.ofSeconds(30);

    /** Largest accepted input (a docx file, markdown text or AST JSON). */
    private DataSize maxInputSize = DataSize.ofMegabytes(20);

    /** Largest accepted standard output; larger output kills the process. */
    private DataSize maxOutputSize = DataSize.ofMegabytes(64);

    public String getExecutable() {
        return executable;
    }

    public void setExecutable(String executable) {
        this.executable = executable;
    }

    public Duration getTimeout() {
        return timeout;
    }

    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }

    public DataSize getMaxInputSize() {
        return maxInputSize;
    }

    public void setMaxInputSize(DataSize maxInputSize) {
        this.maxInputSize = maxInputSize;
    }

    public DataSize getMaxOutputSize() {
        return maxOutputSize;
    }

    public void setMaxOutputSize(DataSize maxOutputSize) {
        this.maxOutputSize = maxOutputSize;
    }
}
