package ai.mindconnect.agent.browsertest;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * One Server-Sent-Events stream as a client reads it: every {@code data:} frame, parsed, in the order
 * it came, and whether the server has closed the stream. A test waits on what it expects with a time
 * limit and never sleeps. A frame of the session's stream wraps the turn's frame under {@code event};
 * {@link #eventOf} gives the turn's frame for both kinds.
 */
final class SseStream implements AutoCloseable {

    static final Duration WAIT = Duration.ofSeconds(20);

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final List<JsonNode> frames = new ArrayList<>();
    private final CompletableFuture<Integer> status = new CompletableFuture<>();
    private final CompletableFuture<Void> closed = new CompletableFuture<>();
    private volatile InputStream body;
    private final String name;

    private SseStream(String name) {
        this.name = name;
    }

    /** Opens the stream and reads it on a thread of its own; returns once the server answered with its status. */
    static SseStream open(HttpClient client, HttpRequest request) {
        SseStream stream = new SseStream(request.method() + " " + request.uri().getPath());
        Thread.ofVirtual().start(() -> stream.read(client, request));
        try {
            int code = stream.status.get(WAIT.toSeconds(), TimeUnit.SECONDS);
            if (code != 200) {
                throw new IllegalStateException(stream.name + " answered " + code);
            }
        } catch (Exception e) {
            throw new IllegalStateException(stream.name + " did not open", e);
        }
        return stream;
    }

    /** What a frame of the turn or the session stream carries, its {@code event}; a user stream's frame itself. */
    static JsonNode eventOf(JsonNode frame) {
        return frame.has("event") && frame.get("event").isObject() ? frame.get("event") : frame;
    }

    static Predicate<JsonNode> type(String type) {
        return frame -> type.equals(eventOf(frame).path("type").asText());
    }

    /** The first frame that matches, waited for. */
    JsonNode await(Predicate<JsonNode> which) {
        return awaitCount(which, 1).getFirst();
    }

    /** The first {@code count} frames that match, waited for. */
    synchronized List<JsonNode> awaitCount(Predicate<JsonNode> which, int count) {
        long deadline = System.nanoTime() + WAIT.toNanos();
        while (true) {
            List<JsonNode> matching = frames.stream().filter(which).toList();
            if (matching.size() >= count) {
                return matching.subList(0, count);
            }
            long left = deadline - System.nanoTime();
            if (left <= 0 || (closed.isDone() && matching.size() < count)) {
                throw new AssertionError(name + ": " + matching.size() + " of " + count
                        + " expected frames" + (closed.isDone() ? " before the stream closed" : " within " + WAIT)
                        + "; frames: " + types());
            }
            try {
                wait(Math.max(1, left / 1_000_000));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("interrupted", e);
            }
        }
    }

    /** Waits until the server closes the stream. */
    void awaitClosed() {
        try {
            closed.get(WAIT.toSeconds(), TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            throw new AssertionError(name + " still open after " + WAIT + "; frames: " + types());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    boolean isClosed() {
        return closed.isDone();
    }

    synchronized List<JsonNode> frames() {
        return List.copyOf(frames);
    }

    /** The turn frames' types in order, for a message that says what came. */
    synchronized List<String> types() {
        return frames.stream().map(frame -> {
            JsonNode event = eventOf(frame);
            String type = event.path("type").asText();
            if (!type.equals("done")) {
                return type;
            }
            String verdict = event.path("status").isTextual() ? event.path("status").asText() : "";
            String reason = event.path("incompleteReason").isTextual() ? event.path("incompleteReason").asText() : "";
            return "done(" + verdict + (!verdict.isEmpty() && !reason.isEmpty() ? "/" : "") + reason + ")";
        }).toList();
    }

    @Override
    public void close() throws IOException {
        InputStream open = body;
        if (open != null) {
            open.close();
        }
    }

    private void read(HttpClient client, HttpRequest request) {
        try {
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            body = response.body();
            status.complete(response.statusCode());
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
                StringBuilder data = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("data:")) {
                        data.append(data.isEmpty() ? "" : "\n").append(line.substring(5));
                    } else if (line.isEmpty() && !data.isEmpty()) {
                        add(objectMapper.readTree(data.toString()));
                        data.setLength(0);
                    }
                }
            }
        } catch (IOException e) {
            // The stream was closed by the test, or the connection broke: either way it has ended.
            status.complete(-1);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            synchronized (this) {
                closed.complete(null);
                notifyAll();
            }
        }
    }

    private synchronized void add(JsonNode frame) {
        frames.add(frame);
        notifyAll();
    }
}
