// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.test_support;

import org.springframework.lang.Nullable;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Minimal fetch-like SSE client for integration tests: sends {@code Authorization} and parses comment/event frames.
 */
public final class SseTestClient implements AutoCloseable {

    private static final Frame END = new Frame(null, null, null, "end-of-stream");

    private final HttpResponse<Stream<String>> response;
    private final BlockingQueue<Frame> frames = new LinkedBlockingQueue<>();
    private final Thread reader;

    private SseTestClient(HttpResponse<Stream<String>> response) {
        this.response = response;
        this.reader = Thread.ofVirtual().start(this::read);
    }

    /** A parsed SSE frame; heartbeats and {@code :connected} have only {@code comment}. */
    public record Frame(@Nullable String id, @Nullable String event, @Nullable String data, @Nullable String comment) {
    }

    public static SseTestClient connect(int port, String path, @Nullable String token) throws Exception {
        return connect(port, path, token, null);
    }

    public static SseTestClient connect(
            int port, String path, @Nullable String token, @Nullable String lastEventId) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Accept", "text/event-stream")
                .header("Cache-Control", "no-cache");
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (lastEventId != null) {
            request.header("Last-Event-ID", lastEventId);
        }
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        return new SseTestClient(client.send(request.build(), HttpResponse.BodyHandlers.ofLines()));
    }

    public int status() {
        return response.statusCode();
    }

    /** Next frame of any kind, or {@code null} on timeout; end-of-stream yields {@code null}. */
    public @Nullable Frame nextFrame(long timeoutMillis) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (true) {
            Frame frame = frames.poll(Math.max(deadline - System.currentTimeMillis(), 0), TimeUnit.MILLISECONDS);
            if (frame == null || frame == END) {
                return null;
            }
            return frame;
        }
    }

    /** Next event frame (comments are skipped), or {@code null} on timeout or end of stream. */
    public @Nullable Frame nextEvent(long timeoutMillis) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (true) {
            Frame frame = frames.poll(Math.max(deadline - System.currentTimeMillis(), 0), TimeUnit.MILLISECONDS);
            if (frame == null || frame == END) {
                return null;
            }
            if (frame.comment() == null) {
                return frame;
            }
        }
    }

    /** Waits until the server closes the stream. */
    public boolean awaitEnd(long timeoutMillis) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (true) {
            Frame frame = frames.poll(Math.max(deadline - System.currentTimeMillis(), 0), TimeUnit.MILLISECONDS);
            if (frame == null) {
                return false;
            }
            if (frame == END) {
                return true;
            }
        }
    }

    public @Nullable Frame nextComment(String text, long timeoutMillis) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (true) {
            Frame frame = frames.poll(Math.max(deadline - System.currentTimeMillis(), 0), TimeUnit.MILLISECONDS);
            if (frame == null || frame == END) {
                return null;
            }
            if (text.equals(frame.comment())) {
                return frame;
            }
        }
    }

    private void read() {
        String id = null;
        String event = null;
        StringBuilder data = null;
        String comment = null;
        try (Stream<String> lines = response.body()) {
            for (String line : (Iterable<String>) lines::iterator) {
                if (line.isEmpty()) {
                    if (id != null || event != null || data != null || comment != null) {
                        frames.add(new Frame(id, event, data == null ? null : data.toString(), comment));
                    }
                    id = null;
                    event = null;
                    data = null;
                    comment = null;
                } else if (line.startsWith(":")) {
                    comment = line.substring(1).trim();
                } else if (line.startsWith("id:")) {
                    id = line.substring(3).trim();
                } else if (line.startsWith("event:")) {
                    event = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    data = (data == null ? new StringBuilder() : data.append('\n'))
                            .append(line.substring(5).stripLeading());
                }
            }
        } catch (RuntimeException ignored) {
            // stream closed by the test
        }
        frames.add(END);
    }

    @Override
    public void close() {
        reader.interrupt();
        response.body().close();
    }
}