package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.jackson.IdJsonPlugin;
import ai.mindconnect.agent.loop.domain.AgentSource;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.skill.domain.SkillSource;
import ai.mindconnect.agent.registry.domain.RegistryItemType;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.agent.tools.todo.TodoStatus;
import ai.mindconnect.agent.tools.usermemory.MemoryEntry;
import ai.mindconnect.agent.tools.usermemory.MemoryType;
import ai.mindconnect.agent.tools.usermemory.adapter.file.FileUserMemoryRepository;
import ai.mindconnect.credentials.domain.ConnectionState;
import ai.mindconnect.credentials.jackson.CredentialsJsonPlugin;
import ai.mindconnect.extension.domain.ExtensionRuntime;
import ai.mindconnect.jackson.plugin.JacksonPlugin;
import ai.mindconnect.llm.jackson.LlmJsonPlugin;
import ai.mindconnect.llm.management.domain.LlmCapability;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.taskqueue.TaskStatus;
import ai.mindconnect.user.domain.NotificationLevel;
import ai.mindconnect.vectorstore.domain.EntityType;
import ai.mindconnect.vectorstore.domain.IndexKind;
import ai.mindconnect.vectorstore.domain.MetadataField;
import ai.mindconnect.workflow.persist.FrameSnapshot;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Freezes how each enum of a stored document is spelled in it: a stored document is read back by the spelling
 * it was written with, so a renamed constant, an added or removed {@code JsonByWireName} or a changed wire name
 * needs a migration, and this test says so first. Written with the mapper the stores are given: the factory with
 * the modules the plugins contribute.
 */
class StoredEnumSpellingTest {

    private static final Map<Class<? extends Enum<?>>, List<String>> STORED_SPELLINGS = storedSpellings();

    private static Map<Class<? extends Enum<?>>, List<String>> storedSpellings() {
        Map<Class<? extends Enum<?>>, List<String>> spellings = new LinkedHashMap<>();
        // sessions, managed agents, turn tasks
        spellings.put(AgentSource.class, List.of("MANAGED", "USER", "PROJECT", "INLINE"));
        // steering
        spellings.put(WaitingMessage.Kind.class, List.of("STEERING", "FOLLOW_UP"));
        // managed agents
        spellings.put(ManagedAgent.Status.class, List.of("DRAFT", "ACTIVE", "DEPRECATED"));
        // skills
        spellings.put(SkillSource.class, List.of("MANAGED", "USER", "PROJECT"));
        // namespaces and their grants
        spellings.put(AccessGrant.Kind.class,
                List.of("AGENT", "TOOL", "MCP_SERVER", "VECTOR_STORE", "SKILL", "LLM_CONFIG", "WORKFLOW"));
        spellings.put(AccessAction.class, List.of("READ", "USE", "WRITE", "DELETE", "MANAGE"));
        // notifications
        spellings.put(NotificationLevel.class, List.of("INFO", "WARNING", "ACTION_REQUIRED"));
        // connections
        spellings.put(ConnectionState.class, List.of("CONNECTED", "EXPIRED", "ERROR"));
        // user memory in Postgres; the file store writes its front matter by hand, see below
        spellings.put(MemoryType.class, List.of("USER", "FEEDBACK", "PROJECT", "REFERENCE"));
        // todo lists
        spellings.put(TodoStatus.class, List.of("PENDING", "IN_PROGRESS", "COMPLETED"));
        // vector store indexes, members and entries
        spellings.put(IndexKind.class, List.of("pgvector", "file"));
        spellings.put(EntityType.class, List.of("file", "document", "mail", "calendar-event", "todo", "drive-item"));
        spellings.put(MetadataField.Kind.class, List.of("TEXT", "NUMBER", "TIMESTAMP"));
        // LLM configs
        spellings.put(LlmConfigType.class, List.of("CHAT", "EMBEDDING", "SPEECH_TO_TEXT", "TEXT_TO_SPEECH"));
        spellings.put(LlmCapability.class, List.of("TOOL_CALLING", "VISION", "DOCUMENTS", "AUDIO_INPUT"));
        // workflow instances
        spellings.put(WorkflowInstanceSnapshot.Status.class, List.of("HALTED", "FINISHED", "ERROR"));
        spellings.put(FrameSnapshot.Kind.class, List.of("ROOT", "STEP", "FOREACH_ITERATION", "IF_THEN", "IF_ELSE"));
        // tasks of the task queue
        spellings.put(TaskStatus.class, List.of("QUEUED", "RUNNING", "SUSPENDED", "COMPLETED", "FAILED", "CANCELLED"));
        // registry indexes and extension manifests, read through the same mapper
        spellings.put(RegistryItemType.class, List.of("llm-config", "agent", "workflow", "skill", "package"));
        spellings.put(ExtensionRuntime.class, List.of("jar", "remote"));
        return spellings;
    }

    private final ObjectMapper json = new DefaultPluginRegistry()
            .add(new JacksonPlugin())
            .add(new IdJsonPlugin())
            .add(new LlmJsonPlugin())
            .add(new CredentialsJsonPlugin())
            .get(ObjectMapper.class);

    @Test
    void every_constant_of_a_stored_enum_keeps_its_spelling_and_reads_back() throws Exception {
        for (var stored : STORED_SPELLINGS.entrySet()) {
            Enum<?>[] constants = stored.getKey().getEnumConstants();
            List<String> written = Arrays.stream(constants).map(this::write).toList();

            assertThat(written).as(stored.getKey().getName()).isEqualTo(stored.getValue());
            for (Enum<?> constant : constants) {
                String document = json.writeValueAsString(constant);
                assertThat(json.readValue(document, stored.getKey())).isEqualTo(constant);
            }
        }
    }

    @Test
    void an_llm_config_names_its_provider_by_the_constant() throws Exception {
        List<String> written = Arrays.stream(StandardLlmModelProvider.values())
                .map(provider -> writeAs(LlmModelProvider.class, provider)).toList();

        assertThat(written).containsExactly("LM_STUDIO", "OPENAI", "OPENAI_CHAT_COMPLETIONS", "AZURE_OPENAI", "GROQ",
                "ANTHROPIC", "OLLAMA", "MISTRAL", "DEEPSEEK", "TOGETHER", "OPENROUTER", "PERPLEXITY", "FIREWORKS",
                "XAI", "MOONSHOT", "GOOGLE_GEMINI", "ASSEMBLYAI");
    }

    @Test
    void the_file_store_of_user_memory_writes_the_lower_case_wire_name(@TempDir Path dir) throws Exception {
        var repository = new FileUserMemoryRepository(dir, ScopeSupplier.withHome(new Namespace("acme")));
        for (MemoryType type : MemoryType.values()) {
            repository.save(new MemoryEntry(UserId.of("alice"), null, type.name(), type, "", "", null,
                    Instant.EPOCH, Instant.EPOCH));
        }

        List<String> written;
        try (Stream<Path> files = Files.walk(dir)) {
            written = files.filter(file -> file.toString().endsWith(".md"))
                    .flatMap(file -> lines(file).stream())
                    .filter(line -> line.startsWith("type: "))
                    .map(line -> line.substring("type: ".length()))
                    .sorted().toList();
        }

        assertThat(written).containsExactly("feedback", "project", "reference", "user");
    }

    private String write(Enum<?> constant) {
        return writeAs(constant.getDeclaringClass(), constant);
    }

    private String writeAs(Class<?> declared, Object value) {
        try {
            String text = json.writerFor(declared).writeValueAsString(value);
            return json.readValue(text, String.class);
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static List<String> lines(Path file) {
        try {
            return Files.readAllLines(file);
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }
}
