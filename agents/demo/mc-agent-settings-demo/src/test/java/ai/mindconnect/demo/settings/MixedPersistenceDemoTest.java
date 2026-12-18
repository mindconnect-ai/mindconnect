package ai.mindconnect.demo.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository;
import ai.mindconnect.jdbc.plugin.DataSourceSetting;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.model.domain.FinishReason;
import ai.mindconnect.llm.model.domain.LlmCallEvent;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;

/**
 * One store elsewhere: the traces of the model calls in a Postgres database of their own, everything else in
 * memory. A named setting is read before the unnamed one, component by component, so
 * {@code setting("llm-traces", ...)} moves the traces alone and {@code setting("traces", dataSource)} names
 * the database they go to — as the properties would say:
 *
 * <pre>
 * persistence.kind=memory
 * persistence.llm-traces.kind=postgres
 * persistence.llm-traces.datasource=traces
 * datasource.traces.url=jdbc:postgresql://db/traces
 * </pre>
 */
class MixedPersistenceDemoTest {

    static final UserId ADA = UserId.of("ada");
    static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "fast").withInstructions("You help.");

    @TempDir
    Path data;

    @Test
    void the_traces_go_to_postgres_and_the_sessions_stay_in_memory() throws Exception {
        DataSourceSetting traces = DemoDatabase.freshSchema();
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
                .chatGateway(ANSWERING).defaultModel("fast")
                .dataDirectory(data)
                .setting(PersistenceSetting.of(Persistence.MEMORY))
                .setting("llm-traces", PersistenceSetting.of(Persistence.POSTGRES).withDatasource("traces"))
                .setting("traces", traces)
                .build()) {
            ManagementRuntime ada = runtime.in(Scope.of(Namespace.DEFAULT, ADA));
            ManagedAgent assistant = ada.agentManagement().create(ManagedAgent.of(ASSISTANT));
            SessionId session;
            try (ManagedSessionHandle handle = ada.openSession(assistant.id())) {
                handle.ask("I am Ada.");
                session = handle.sessionId();
            }

            assertThat(runtime.get(LlmCallTraceRepository.class).findBySession(session)).isNotEmpty();
            assertThat(runtime.get(SessionRepository.class).getClass().getSimpleName())
                    .isEqualTo("InMemorySessionRepository");
        }
        assertThat(DemoDatabase.rows(traces, "mc_llm_call_trace")).isPositive();
    }

    /** The same without a database: the traces alone on files, so they outlive the sessions in memory. */
    @Test
    void the_traces_alone_go_to_files() {
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
                .chatGateway(ANSWERING).defaultModel("fast")
                .dataDirectory(data)
                .setting(PersistenceSetting.of(Persistence.MEMORY))
                .setting("llm-traces", PersistenceSetting.of(Persistence.FILE))
                .build()) {
            ManagementRuntime ada = runtime.in(Scope.of(Namespace.DEFAULT, ADA));
            ManagedAgent assistant = ada.agentManagement().create(ManagedAgent.of(ASSISTANT));
            SessionId session;
            try (ManagedSessionHandle handle = ada.openSession(assistant.id())) {
                handle.ask("I am Ada.");
                session = handle.sessionId();
            }

            assertThat(runtime.get(LlmCallTraceRepository.class).findBySession(session)).isNotEmpty();
            assertThat(traceFilesOf(session)).as("the calls on files").isNotEmpty();
            assertThat(runtime.get(SessionRepository.class).getClass().getSimpleName())
                    .isEqualTo("InMemorySessionRepository");
        }
    }

    private List<Path> traceFilesOf(SessionId session) {
        try (Stream<Path> files = Files.walk(data)) {
            return files.filter(Files::isRegularFile).filter(file -> file.toString()
                    .contains(session.value() + File.separator + "traces")).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A model that answers at once and reports its call, as a provider's adapter does: what a trace is made of. */
    private static final LlmChatGateway ANSWERING = (request, handler, cancellation, listener) -> {
        handler.accept(new LlmChatStreamChunk.TextDelta("Hello, Ada."));
        handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 12, 3, 0, 0));
        listener.onCall(new LlmCallEvent(Instant.now(), 5, "fast", "fast", 12, 3, 0, 0, "stop", "{}", List.of(),
                new LlmCallEvent.ResponseSummary("Hello, Ada.", List.of()), null, null));
    };
}
