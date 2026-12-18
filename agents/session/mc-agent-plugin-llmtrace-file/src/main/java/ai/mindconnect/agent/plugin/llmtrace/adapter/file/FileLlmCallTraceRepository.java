package ai.mindconnect.agent.plugin.llmtrace.adapter.file;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceId;
import ai.mindconnect.common.file.AtomicFiles;

import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTrace;
import ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * LLM call traces on files, one JSON document per trace.
 *
 * <p>Layout:
 * <pre>
 * {base}/conversations/{sessionId}/traces/
 *   {turnId}/
 *     {startedAtMs}-{traceId}.json
 * </pre>
 *
 * <p>The folder is called {@code conversations} so older traces stay readable.
 * The filename sorts by start time, which retention relies on: after each save,
 * traces beyond {@link #maxTracesPerSession} are deleted oldest-first.
 */
public class FileLlmCallTraceRepository implements LlmCallTraceRepository {

    private static final Logger log = LoggerFactory.getLogger(FileLlmCallTraceRepository.class);

    private final Path dataDir;
    private final ScopeSupplier scope;
    private final int maxTracesPerSession;
    private final ObjectMapper mapper;

    public FileLlmCallTraceRepository(Path dataDir, ObjectMapper mapper, int maxTracesPerSession, ScopeSupplier scope) {
        this.dataDir = dataDir.toAbsolutePath().normalize();
        this.mapper = mapper;
        this.scope = scope;
        this.maxTracesPerSession = maxTracesPerSession;
    }

    @Override
    public void save(LlmCallTrace trace) {
        Path turnDir = turnDirFor(trace.context().sessionId(), trace.context().turnId());
        Path file = turnDir.resolve(filenameFor(trace));
        try {
            Files.createDirectories(turnDir);
            AtomicFiles.write(file, out -> mapper.writerWithDefaultPrettyPrinter().writeValue(out, trace));
            log.debug("Saved LLM trace {} for turn {} ({} ms, {} prompt + {} completion tokens)",
                    trace.id(), trace.context().turnId(), trace.durationMs(),
                    trace.promptTokens(), trace.completionTokens());
            enforceRetention(trace.context().sessionId());
        } catch (IOException e) {
            log.warn("Failed to save LLM trace {} for turn {}: {}",
                    trace.id(), trace.context().turnId(), e.getMessage());
        }
    }

    @Override
    public List<LlmCallTrace> findByTurn(TurnId turnId) {
        List<LlmCallTrace> result = new ArrayList<>();
        if (!Files.isDirectory(conversationsDir())) return result;
        try (DirectoryStream<Path> convs = Files.newDirectoryStream(conversationsDir())) {
            for (Path conv : convs) {
                Path turnDir = conv.resolve("traces").resolve(turnId.value());
                if (Files.isDirectory(turnDir)) {
                    result.addAll(loadTurnDir(turnDir));
                }
            }
        } catch (IOException e) {
            log.warn("Failed to scan traces for turn {}: {}", turnId, e.getMessage());
        }
        result.removeIf(t -> !turnId.equals(t.context().turnId()));
        result.sort(Comparator.comparing(LlmCallTrace::startedAt));
        return result;
    }

    @Override
    public List<LlmCallTrace> findDescendants(TurnId rootTurnId) {
        java.util.Map<TurnId, List<LlmCallTrace>> byParent = new java.util.HashMap<>();
        for (LlmCallTrace t : allTraces()) {
            TurnId parent = t.context() != null ? t.context().parentTurnId() : null;
            if (parent == null) continue;
            byParent.computeIfAbsent(parent, k -> new ArrayList<>()).add(t);
        }
        List<LlmCallTrace> out = new ArrayList<>();
        java.util.ArrayDeque<TurnId> frontier = new java.util.ArrayDeque<>();
        java.util.Set<TurnId> visited = new java.util.HashSet<>();
        frontier.add(rootTurnId);
        while (!frontier.isEmpty()) {
            TurnId parent = frontier.poll();
            if (!visited.add(parent)) continue; // protect against pathological cycles
            List<LlmCallTrace> children = byParent.get(parent);
            if (children == null) continue;
            for (LlmCallTrace c : children) {
                out.add(c);
                if (c.context() != null && c.context().turnId() != null) {
                    frontier.add(c.context().turnId());
                }
            }
        }
        out.sort(Comparator.comparing(LlmCallTrace::startedAt));
        return out;
    }

    @Override
    public List<LlmCallTrace> findBySession(SessionId sessionId) {
        Path tracesRoot = conversationsDir().resolve(sessionId.value()).resolve("traces");
        if (!Files.isDirectory(tracesRoot)) return List.of();
        List<LlmCallTrace> result = new ArrayList<>();
        try (DirectoryStream<Path> turns = Files.newDirectoryStream(tracesRoot)) {
            for (Path turn : turns) {
                if (Files.isDirectory(turn)) result.addAll(loadTurnDir(turn));
            }
        } catch (IOException e) {
            log.warn("Failed to scan traces for session {}: {}", sessionId, e.getMessage());
        }
        result.removeIf(t -> !sessionId.equals(t.context().sessionId()));
        result.sort(Comparator.comparing(LlmCallTrace::startedAt));
        return result;
    }

    @Override
    public Optional<LlmCallTrace> findById(TraceId id) {
        return allTraces().stream().filter(t -> id.equals(t.id())).findFirst();
    }

    /**
     * The session's own folder of traces, without reading a trace: every trace is saved under the
     * session it was recorded in. The conversation folder goes too once nothing else is in it.
     */
    @Override
    public void deleteBySession(SessionId sessionId) {
        Path conv = conversationsDir().resolve(sessionId.value());
        Path tracesRoot = conv.resolve("traces");
        if (!Files.isDirectory(tracesRoot)) return;
        try (Stream<Path> below = Files.walk(tracesRoot)) {
            for (Path path : below.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
            deleteIfEmpty(conv);
        } catch (IOException e) {
            log.warn("Failed to delete traces for session {}: {}", sessionId, e.getMessage());
        }
    }

    private static void deleteIfEmpty(Path directory) throws IOException {
        try (DirectoryStream<Path> left = Files.newDirectoryStream(directory)) {
            if (left.iterator().hasNext()) return;
        }
        Files.delete(directory);
    }

    private Path turnDirFor(SessionId sessionId, TurnId turnId) {
        return conversationsDir().resolve(sessionId.value()).resolve("traces").resolve(turnId.value());
    }

    private String filenameFor(LlmCallTrace trace) {
        return String.format("%013d-%s.json", trace.startedAt().toEpochMilli(), trace.id().value());
    }

    /** Every trace under every conversation, in the current namespace. */
    private List<LlmCallTrace> allTraces() {
        List<LlmCallTrace> out = new ArrayList<>();
        if (!Files.isDirectory(conversationsDir())) return out;
        try (DirectoryStream<Path> convs = Files.newDirectoryStream(conversationsDir())) {
            for (Path conv : convs) {
                Path tracesRoot = conv.resolve("traces");
                if (!Files.isDirectory(tracesRoot)) continue;
                try (DirectoryStream<Path> turns = Files.newDirectoryStream(tracesRoot)) {
                    for (Path turn : turns) {
                        if (Files.isDirectory(turn)) out.addAll(loadTurnDir(turn));
                    }
                }
            }
        } catch (IOException e) {
            log.warn("Failed to scan traces: {}", e.getMessage());
        }
        return out;
    }

    private List<LlmCallTrace> loadTurnDir(Path turnDir) {
        List<LlmCallTrace> out = new ArrayList<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(turnDir, "*.json")) {
            for (Path f : files) {
                LlmCallTrace t = readQuietly(f);
                if (t != null) out.add(t);
            }
        } catch (IOException e) {
            log.warn("Failed to list traces under {}: {}", turnDir, e.getMessage());
        }
        return out;
    }

    private LlmCallTrace readQuietly(Path file) {
        try {
            return mapper.readerFor(LlmCallTrace.class)
                    .readValue(file.toFile());
        } catch (IOException e) {
            log.warn("Failed to read LLM trace {}: {}", file, e.getMessage());
            return null;
        }
    }

    private void enforceRetention(SessionId sessionId) {
        if (maxTracesPerSession <= 0) return;
        Path tracesRoot = conversationsDir().resolve(sessionId.value()).resolve("traces");
        if (!Files.isDirectory(tracesRoot)) return;
        List<Path> all = new ArrayList<>();
        try (DirectoryStream<Path> turns = Files.newDirectoryStream(tracesRoot)) {
            for (Path turn : turns) {
                if (!Files.isDirectory(turn)) continue;
                try (DirectoryStream<Path> files = Files.newDirectoryStream(turn, "*.json")) {
                    for (Path f : files) all.add(f);
                }
            }
        } catch (IOException e) {
            log.warn("Failed to enumerate traces for retention sweep ({}): {}", sessionId, e.getMessage());
            return;
        }
        if (all.size() <= maxTracesPerSession) return;
        all.sort(Comparator.comparing(p -> p.getFileName().toString()));
        int toDelete = all.size() - maxTracesPerSession;
        for (int i = 0; i < toDelete; i++) {
            try {
                Files.deleteIfExists(all.get(i));
            } catch (IOException e) {
                log.warn("Failed to prune old trace {}: {}", all.get(i), e.getMessage());
            }
        }
        log.debug("Retention sweep pruned {} oldest trace(s) for session {}", toDelete, sessionId);
    }

    /** The conversations directory of the namespace the current call works in. */
    private Path conversationsDir() {
        return dataDir.resolve(scope.namespace().value()).resolve("conversations");
    }
}
