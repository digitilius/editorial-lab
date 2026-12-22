// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;

final class LimitedInputStream extends InputStream {

    private final InputStream delegate;
    private final long maxBytes;
    private final Instant deadline;
    private long read;

    LimitedInputStream(InputStream delegate, long maxBytes, Instant deadline) {
        this.delegate = delegate;
        this.maxBytes = maxBytes;
        this.deadline = deadline;
    }

    @Override
    public int read() throws IOException {
        checkDeadline();
        int value = delegate.read();
        if (value >= 0) {
            increment(1);
        }
        return value;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        checkDeadline();
        int count = delegate.read(buffer, offset, length);
        if (count > 0) {
            increment(count);
        }
        return count;
    }

    private void increment(int count) throws IOException {
        read += count;
        if (read > maxBytes) {
            throw new IOException("response too large");
        }
    }

    private void checkDeadline() throws IOException {
        if (Instant.now().isAfter(deadline)) {
            throw new IOException("deadline exceeded");
        }
    }
}
