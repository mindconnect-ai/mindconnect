package ai.mindconnect.agent.plugin.llmtrace.adapter.file;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Deleting a session's traces touches that session's folder and no other. */
class FileLlmCallTraceRepositoryTest {

    @TempDir
    Path directory;

    @Test
    void theSessionsTracesGoWithoutATraceOfAnotherSessionBeingRead() throws Exception {
        AtomicInteger reads = new AtomicInteger();
        ObjectMapper counting = new ObjectMapper() {
            @Override
            public ObjectReader readerFor(Class<?> type) {
                reads.incrementAndGet();
                return super.readerFor(type);
            }
        };
        var traces = new FileLlmCallTraceRepository(directory, counting, 0, ScopeSupplier.withHome(new Namespace("test")));
        Path conversations = directory.resolve("test").resolve("conversations");
        Path own = Files.createDirectories(conversations.resolve("s1").resolve("traces").resolve("turn-1"));
        Files.writeString(own.resolve("0000000000001-a.json"), "{}");
        Path other = Files.createDirectories(conversations.resolve("s2").resolve("traces").resolve("turn-2"));
        Files.writeString(other.resolve("0000000000002-b.json"), "{}");

        traces.deleteBySession(SessionId.of("s1"));

        assertThat(conversations.resolve("s1")).doesNotExist();
        assertThat(other.resolve("0000000000002-b.json")).exists();
        assertThat(reads).hasValue(0);
    }
}
