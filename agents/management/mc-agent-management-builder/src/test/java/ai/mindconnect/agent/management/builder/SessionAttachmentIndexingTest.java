package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.attachment.IngestionWorkflow;
import ai.mindconnect.agent.management.attachment.SessionAttachmentPlugin;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService.AttachResult;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService.Indexing;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.filestore.FileStorePlugin;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.out.ToolActivation;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.llm.management.plugin.LlmConfigPlugin;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

/**
 * Whether an attached document goes into the session's search index is chosen with each attach. Not indexed, it is
 * copied and read with the file and document tools: no store, no ingestion, no {@code vector_search}. Indexed, it is
 * ingested as well; an ingestion that fails leaves it attached as if not indexed, and the result says why, in plain
 * words where the document has no text.
 */
@Timeout(60)
class SessionAttachmentIndexingTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.");
    private static final Namespace ACME = new Namespace("acme");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId CAROL = UserId.of("carol");
    private static final Scope AS_ANNA = Scope.of(ACME, ANNA);

    @TempDir
    Path data;

    private LocalManagementRuntime runtime;
    private SessionAttachmentService attachments;
    /** The runs of the ingestion workflow; the stand-in indexes nothing, as the real one for a scanned PDF. */
    private final AtomicInteger ingestionRuns = new AtomicInteger();

    @AfterEach
    void tearDown() {
        if (runtime != null) runtime.close();
    }

    @Test
    void a_document_not_indexed_is_copied_and_read_with_the_document_tools_without_a_store() throws Exception {
        start("file-ingestion");
        SessionId session = newSession();

        AttachResult result = as(() -> attachments.upload(session, "report.pdf", "application/pdf",
                text("%PDF-1.7 a report"), Indexing.NONE));

        assertThat(result.success()).as(result.message()).isTrue();
        assertThat(result.message()).isEqualTo("report.pdf attached — the agent can read it.");
        assertThat(result.store()).isNull();
        assertThat(ingestionRuns).as("no ingestion, no embedding call").hasValue(0);
        assertThat(as(() -> stores().findDefinition(stores().chatStoreName(session)))).as("no store").isEmpty();
        SessionAttachment attached = attachedOf(session);
        assertThat(attached.indexed()).isFalse();
        assertThat(Path.of(attached.path().orElseThrow())).exists();
        assertThat(activated(session)).contains("file_read", "document_read", "document_outline", "view_attachment")
                .doesNotContain("vector_search");
    }

    @Test
    void a_document_indexed_is_ingested_and_searched() throws Exception {
        start(null);
        SessionId session = newSession();

        // An empty file needs no embeddings.
        AttachResult result = as(() -> attachments.upload(session, "notes.md", "text/markdown", text(""),
                Indexing.SEARCH_INDEX));

        assertThat(result.success()).as(result.message()).isTrue();
        assertThat(result.message()).isEqualTo("notes.md attached — the agent can now search it.");
        assertThat(result.store()).isEqualTo(as(() -> stores().chatStoreName(session)));
        assertThat(attachedOf(session).indexed()).isTrue();
        assertThat(activated(session)).contains("vector_search", "document_read");
    }

    @Test
    void a_document_whose_ingestion_fails_stays_attached_and_the_result_says_why_it_is_not_indexed() throws Exception {
        start(null);
        SessionId session = newSession();

        // Text to embed, and no embedding model configured: the ingestion fails.
        AttachResult result = as(() -> attachments.upload(session, "notes.txt", "text/plain",
                text("some text to index"), Indexing.SEARCH_INDEX));

        assertThat(result.success()).as(result.message()).isTrue();
        assertThat(result.message()).startsWith("notes.txt attached — the agent can read it, but it is not in the "
                + "search index: ");
        assertThat(result.store()).isNull();
        SessionAttachment attached = attachedOf(session);
        assertThat(attached.indexed()).isFalse();
        assertThat(Path.of(attached.path().orElseThrow())).as("the copy stays").exists();
        assertThat(activated(session)).contains("file_read").doesNotContain("vector_search");
    }

    @Test
    void a_document_without_text_is_attached_and_the_reason_is_a_plain_sentence() throws Exception {
        start("file-ingestion");
        SessionId session = newSession();

        AttachResult result = as(() -> attachments.upload(session, "scan.pdf", "application/pdf",
                text("%PDF-1.7 only an image"), Indexing.SEARCH_INDEX));

        assertThat(ingestionRuns).hasValue(1);
        assertThat(result.success()).as(result.message()).isTrue();
        assertThat(result.message()).isEqualTo("scan.pdf attached — the agent can read it, but it is not in the "
                + "search index: no text was found in it — a scanned PDF has no text to index.");
        assertThat(attachedOf(session).indexed()).isFalse();
    }

    @Test
    void without_a_choice_the_sessions_agent_decides_and_an_explicit_choice_wins() throws Exception {
        start(null);
        SessionId offSession = sessionOf(agent("reader", Indexing.NONE));
        SessionId onSession = sessionOf(agent("indexer", Indexing.SEARCH_INDEX));
        SessionId onButNone = sessionOf(agent("indexer-two", Indexing.SEARCH_INDEX));
        SessionId offButIndexed = sessionOf(agent("reader-two", Indexing.NONE));

        as(() -> attachments.upload(offSession, "a.md", "text/markdown", text(""), Indexing.AS_AGENT));
        as(() -> attachments.upload(onSession, "b.md", "text/markdown", text(""), Indexing.AS_AGENT));
        as(() -> attachments.upload(onButNone, "c.md", "text/markdown", text(""), Indexing.NONE));
        as(() -> attachments.upload(offButIndexed, "d.md", "text/markdown", text(""), Indexing.SEARCH_INDEX));

        assertThat(attachedOf(offSession).indexed()).as("agent off").isFalse();
        assertThat(attachedOf(onSession).indexed()).as("agent on").isTrue();
        assertThat(attachedOf(onButNone).indexed()).as("NONE wins over the agent").isFalse();
        assertThat(attachedOf(offButIndexed).indexed()).as("SEARCH_INDEX wins over the agent").isTrue();
    }

    @Test
    void a_session_without_its_stored_agent_is_not_indexed() throws Exception {
        start(null);
        SessionId session = newSession();

        as(() -> attachments.upload(session, "a.md", "text/markdown", text(""), Indexing.AS_AGENT));

        assertThat(attachedOf(session).indexed()).isFalse();
    }

    @Test
    void an_agent_stored_before_the_setting_and_one_saying_none_leave_uploads_unindexed() {
        assertThat(Indexing.ofAgent(Map.of("callable", true))).isEqualTo(Indexing.NONE);
        assertThat(Indexing.ofAgent(null)).isEqualTo(Indexing.NONE);
        assertThat(Indexing.ofAgent(Indexing.SEARCH_INDEX.writeTo(Map.of("callable", true))))
                .isEqualTo(Indexing.SEARCH_INDEX);
        assertThat(Indexing.NONE.writeTo(Map.of(Indexing.METADATA_KEY, "SEARCH_INDEX", "callable", true)))
                .isEqualTo(Map.of("callable", true));
    }

    private ManagedAgent agent(String name, Indexing uploadIndexing) throws Exception {
        AgentDefinition definition = ASSISTANT.withName(name);
        return runtime.scopeSupplier().callIn(Scope.of(ACME, CAROL), () -> runtime.agentManagement().create(
                ManagedAgent.of(definition.withMetadata(uploadIndexing.writeTo(definition.metadata())))));
    }

    private SessionId sessionOf(ManagedAgent agent) throws Exception {
        return as(() -> runtime.get(SessionManagement.class).createSession(agent.sessionSpec(ANNA)).id());
    }

    /** @param ingestionWorkflow the workflow the chat store's template names; null for the direct ingestion */
    private void start(String ingestionWorkflow) throws Exception {
        IngestionWorkflow indexesNothing = new IngestionWorkflow() {
            @Override
            public String run(String workflowName, Map<String, Object> params) {
                ingestionRuns.incrementAndGet();
                return "ingested";
            }

            @Override
            public void runInSession(String workflowName, Map<String, Object> params, ToolCallScope scope) {
                ingestionRuns.incrementAndGet();
            }
        };
        runtime = new ManagementRuntimeBuilder().modelGateway(new ScriptedModel().alwaysAnswer("ok"))
                .dataDirectory(data.toRealPath()).userHomes().without(SessionTitleGeneratorPlugin.class)
                .plugin(new FileStorePlugin(), new SessionAttachmentPlugin(), new LlmConfigPlugin(),
                        new VectorStorePlugin(), Plugin.of("indexes-nothing",
                                registry -> registry.provide(IngestionWorkflow.class, () -> indexesNothing)))
                .build();
        runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
        attachments = runtime.get(SessionAttachmentService.class);
        VectorStoreTemplate template = VectorStoreTemplate.of(VectorStoreTemplate.CHAT_UPLOADS, "embeddings")
                .withIngestionWorkflow(ingestionWorkflow);
        runtime.scopeSupplier().callIn(Scope.system(ACME), () -> stores().saveTemplate(template));
    }

    private SessionId newSession() throws Exception {
        return as(() -> runtime.get(SessionManagement.class).createSession(SessionSpec.of(ASSISTANT)).id());
    }

    private SessionAttachment attachedOf(SessionId session) throws Exception {
        return as(() -> runtime.get(SessionManagement.class).getSession(session)).attachments().getFirst();
    }

    private Set<String> activated(SessionId session) throws Exception {
        return as(() -> runtime.get(ToolActivation.class).activated(session));
    }

    private VectorStoreService stores() {
        return runtime.get(VectorStoreService.class);
    }

    private <T> T as(Callable<T> body) throws Exception {
        return runtime.scopeSupplier().callIn(AS_ANNA, body);
    }

    private static ByteArrayInputStream text(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }
}
