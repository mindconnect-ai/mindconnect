package ai.mindconnect.agent.browsertest;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Predicate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The application's REST API as a client calls it, over HTTP and nothing else: agents, sessions, a
 * turn's stream, the session's stream, what a call asks and its answer, stop. What it returns is the JSON the server sent.
 */
final class ApiClient {

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final String base;

    ApiClient(int port) {
        this.base = "http://127.0.0.1:" + port;
    }

    /** A new agent on the smoke tests' scripted model, with these tools and nothing else; its name is made unique. */
    String createAgent(String name, String... tool) {
        List<Map<String, Object>> tools = new ArrayList<>();
        for (String each : tool) {
            tools.add(Map.of("name", each));
        }
        JsonNode agent = send("POST", "/api/agents", Map.of("definition", Map.of(
                "name", name + "-" + UUID.randomUUID().toString().substring(0, 8),
                "instructions", "You are a smoke test agent.",
                "modelSettings", Map.of("model", "scripted"), "maxRounds", 20, "tools", tools)));
        return idOf(agent);
    }

    String agentName(String agentId) {
        return send("GET", "/api/agents/" + agentId, null).path("definition").path("name").asText();
    }

    /** A change of the agent's definition, as a merge patch of {@code PATCH /api/agents/{id}}. */
    JsonNode updateAgent(String agentId, Map<String, Object> definitionChange) {
        return send("PATCH", "/api/agents/" + agentId, Map.of("definition", definitionChange));
    }

    String openSession(String agentId) {
        return send("POST", "/api/sessions", Map.of("agentId", agentId)).path("id").asText();
    }

    JsonNode session(String sessionId) {
        return send("GET", "/api/sessions/" + sessionId, null);
    }

    List<JsonNode> sessions(String agentId) {
        List<JsonNode> sessions = new ArrayList<>();
        send("GET", "/api/sessions?agentId=" + agentId, null).path("data").forEach(sessions::add);
        return sessions;
    }

    /** The stored messages, oldest first, each the {@code message} of the history entry. */
    List<JsonNode> history(String sessionId) {
        List<JsonNode> messages = new ArrayList<>();
        send("GET", "/api/sessions/" + sessionId + "/messages", null).path("data").forEach(entry -> messages.add(entry));
        return messages;
    }

    /** What the session tree waits for, of every kind. */
    List<JsonNode> interruptions(String sessionId) {
        List<JsonNode> open = new ArrayList<>();
        send("GET", "/api/sessions/" + sessionId + "/interruptions", null).path("data").forEach(open::add);
        return open;
    }

    /** Submits the message and follows the turn's own stream. */
    SseStream chat(String sessionId, String message) {
        return SseStream.open(client, HttpRequest.newBuilder(uri("/api/sessions/" + sessionId + "/chat"))
                .header("Content-Type", "application/json").header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(json(Map.<String, Object>of("message", message)))).build());
    }

    /** Attaches to the session's stream after {@code lastSeq}. */
    SseStream attach(String sessionId, long lastSeq) {
        return SseStream.open(client, HttpRequest.newBuilder(uri("/api/sessions/" + sessionId + "/stream?lastSequence="
                + lastSeq)).header("Accept", "text/event-stream").GET().build());
    }

    /** Attaches to the session's stream from its beginning, without the pieces of a message while it is written. */
    SseStream attachWithoutDeltas(String sessionId) {
        return SseStream.open(client, HttpRequest.newBuilder(uri("/api/sessions/" + sessionId
                + "/stream?lastSequence=0&deltas=false")).header("Accept", "text/event-stream").GET().build());
    }

    /** Attaches to the caller's own stream: what changes about their sessions. */
    SseStream attachUser() {
        return SseStream.open(client, HttpRequest.newBuilder(uri("/api/users/me/stream"))
                .header("Accept", "text/event-stream").GET().build());
    }

    /**
     * @param answer a decision ({@code approved}, with {@code remember} or {@code text} as a note) or a reply in words ({@code text})
     * @return the status: 200 delivered, 404 nothing waits under the id, 409 the question is of the other kind
     */
    int answer(String sessionId, String interruptionId, Map<String, Object> answer) {
        try {
            return client.send(HttpRequest.newBuilder(uri("/api/sessions/" + sessionId + "/interruptions/"
                            + interruptionId + "/answer")).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(answer))).build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (IOException e) {
            throw new AssertionError("answering " + interruptionId + " failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    /** @return the status: 204 a turn was told to stop, 404 none ran */
    int stop(String sessionId) {
        return status("POST", "/api/sessions/" + sessionId + "/cancel");
    }

    int deleteMessages(String sessionId, long fromSeq, long toSeq) {
        return status("DELETE", "/api/sessions/" + sessionId + "/messages?fromSequence=" + fromSeq + "&toSequence=" + toSeq);
    }

    /** The chat page of the session as a browser loads it, as JSON text. */
    String chatPage(String sessionId) {
        return send("GET", "/chat/sessions/" + sessionId, null).toString();
    }

    /** The chat page's stream of the session: the patches that draw it. */
    SseStream attachChat(String sessionId) {
        return SseStream.open(client, HttpRequest.newBuilder(uri("/chat/streams/msg-list-" + sessionId + "/sse"))
                .header("Accept", "text/event-stream").GET().build());
    }

    /** What the chat page's form sends; the turn is drawn on the chat page's stream. */
    void chatSubmit(String sessionId, String message) {
        send("POST", "/chat/sessions/" + sessionId + "/messages", Map.of("message", message));
    }

    /** The chat page's "new session with this history"; the chat page answers with the new page. */
    int forkOnCurrentAgent(String sessionId) {
        return status("POST", "/chat/sessions/" + sessionId + "/fork-on-current-agent");
    }

    /** Polls a state the server offers no stream for, such as a session's status, until it holds. */
    JsonNode awaitSession(String sessionId, Predicate<JsonNode> state) {
        long deadline = System.nanoTime() + SseStream.WAIT.toNanos();
        JsonNode session = session(sessionId);
        while (!state.test(session)) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("session " + sessionId + " never reached the state; last: " + session);
            }
            LockSupport.parkNanos(Duration.ofMillis(20).toNanos());
            session = session(sessionId);
        }
        return session;
    }

    private JsonNode send(String method, String path, Object body) {
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(uri(path)).header("Accept", "application/json");
            if (body == null) {
                request.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                request.header("Content-Type", "application/json")
                        .method(method, HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)));
            }
            HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                throw new AssertionError(method + " " + path + " answered " + response.statusCode() + ": "
                        + response.body());
            }
            return response.body().isEmpty() ? objectMapper.nullNode() : objectMapper.readTree(response.body());
        } catch (IOException e) {
            throw new AssertionError(method + " " + path + " failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    private int status(String method, String path) {
        try {
            return client.send(HttpRequest.newBuilder(uri(path)).method(method, HttpRequest.BodyPublishers.noBody())
                    .build(), HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (IOException e) {
            throw new AssertionError(method + " " + path + " failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    private URI uri(String path) {
        return URI.create(base + path);
    }

    private static String idOf(JsonNode entity) {
        JsonNode id = entity.path("id");
        return id.isObject() ? id.path("value").asText() : id.asText();
    }

    /** The script lines as one message, the marker first. */
    static String script(String... line) {
        return "#script\n" + String.join("\n", line);
    }

    /** A script as a JSON string, to pass as an argument: a sub-agent's task. */
    static String quoted(String text) {
        try {
            return new ObjectMapper().writeValueAsString(text);
        } catch (IOException e) {
            throw new IllegalArgumentException(e);
        }
    }

    /** Arguments as the JSON a script line writes. */
    static String json(Map<String, Object> arguments) {
        try {
            return new ObjectMapper().writeValueAsString(new LinkedHashMap<>(arguments));
        } catch (IOException e) {
            throw new IllegalArgumentException(e);
        }
    }
}
