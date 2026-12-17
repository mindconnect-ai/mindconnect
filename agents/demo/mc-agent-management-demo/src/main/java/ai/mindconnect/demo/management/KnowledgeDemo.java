package ai.mindconnect.demo.management;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.port.out.TokenCounter;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.vectorstore.domain.TextChunk;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import ai.mindconnect.vectorstore.port.out.TextChunker;
import ai.mindconnect.vectorstore.service.DefaultChunker;

/**
 * An agent that answers from a document. The program writes the staff handbook, {@code handbook.md} of the
 * demo's resources, into the vector store {@code handbook} — in chunks of up to 60 tokens that end where a
 * paragraph or a sentence ends ({@code DefaultChunker}), embedded by the LLM config named
 * {@code embeddings} — and the agent, given the knowledge tool {@code vector_search}, looks up what it is
 * asked there before it answers.
 *
 * <p>With {@code mc-agent-tools-vector} and {@code mc-vector-store} on the classpath the installation offers
 * the knowledge tools ({@code vector_search}, {@code vector_upsert}, {@code vector_delete_file},
 * {@code vector_ingest_file}); the runtime's {@code VectorStoreService} opens the same stores for the program.
 * With {@code mc-vector-store-file} on file persistence the index is kept under the data directory.
 *
 * <p>Prints the question and the answer.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls, a chat and an embedding model):
 * {@code mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.KnowledgeDemo}
 */
public final class KnowledgeDemo {

    static final UserId ADA = UserId.of("ada");
    static final String STORE = "handbook";
    static final AgentDefinition HELPDESK = AgentDefinition.of("helpdesk", "gpt-6-luna")
            .withDescription("Answers questions about the staff handbook.")
            .withInstructions("Answer from the staff handbook in one sentence: search the vector store 'handbook' "
                    + "with vector_search first.")
            .withTools("vector_search");
    static final String QUESTION = "How long before my holiday do I have to book it?";

    private KnowledgeDemo() {
    }

    public static void main(String[] args) throws IOException {
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                                .withApiKey(System.getenv("OPENAI_API_KEY")),
                        LlmConfig.of("embeddings", StandardLlmModelProvider.OPENAI, "text-embedding-3-small")
                                .withType(LlmConfigType.EMBEDDING)
                                .withApiKey(System.getenv("OPENAI_API_KEY")))
                .dataDirectory(Files.createTempDirectory("knowledge-demo"))
                .build()) {
            index(runtime);
            System.out.println(run(runtime));
        }
    }

    /** Writes the handbook into the store in chunks of up to 60 tokens; returns how many chunks it has. */
    static long index(LocalManagementRuntime runtime) {
        VectorStore handbook = runtime.get(VectorStoreService.class).getOrCreate(STORE, VectorStoreSpec.of());
        // The runtime's counter: JTokkit's with mc-agent-plugin-jtokkit, else the estimate of four characters a token.
        TextChunker chunker = DefaultChunker.of(runtime.get(TokenCounter.class)).withMaxTokens(60).withOverlapTokens(0);
        List<TextChunk> chunks = chunker.chunk(resource("/handbook.md")).stream()
                .map(text -> TextChunk.of(text).withMetadata(Map.of("source", "handbook.md")))
                .toList();
        return handbook.index(handbook.documentRef("handbook.md"), "1", chunks);
    }

    /** The demo on a runtime given to it: {@link #main} gives it one on a real model, the test one on a scripted model. */
    static String run(LocalManagementRuntime runtime) {
        ManagementRuntime ada = runtime.in(Scope.of(Namespace.DEFAULT, ADA));
        ManagedAgent helpdesk = ada.agentManagement().create(ManagedAgent.of(HELPDESK));
        try (ManagedSessionHandle session = ada.openSession(helpdesk.id())) {
            System.out.println("> " + QUESTION);
            return session.ask(QUESTION);
        }
    }

    private static String resource(String name) {
        try (InputStream in = KnowledgeDemo.class.getResourceAsStream(name)) {
            return new String(Objects.requireNonNull(in, name + " not on the classpath").readAllBytes(),
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
