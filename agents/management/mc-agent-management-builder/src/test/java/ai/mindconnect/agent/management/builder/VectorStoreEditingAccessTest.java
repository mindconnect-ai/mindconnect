package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.port.out.AccessRule;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.management.attachment.IngestionWorkflow;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.vectorstore.VectorStoreEditingService;
import ai.mindconnect.agent.plugin.filestore.FileStorePlugin;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.plugin.toolregistry.ToolSettingSource;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.management.plugin.LlmConfigPlugin;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

/**
 * The vector store editing the runtime offers asks the access policy as the vector store service and the file store
 * do. Carol manages the namespace's indexes, whose passwords nobody is shown; Anna fills the store notes, which Ben
 * may not read, and only reads the handbook; a file of Anna's is unknown to Ben; the system does everything,
 * nobody nothing. A refused upload leaves no file behind.
 */
class VectorStoreEditingAccessTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId BEN = UserId.of("ben");
    private static final Scope AS_CAROL = Scope.of(ACME, CAROL);
    private static final Scope AS_ANNA = Scope.of(ACME, ANNA);
    private static final Scope AS_BEN = Scope.of(ACME, BEN);
    private static final Scope AS_SYSTEM = Scope.system(ACME);
    private static final Scope AS_NOBODY = Scope.of(ACME);
    private static final IndexDefinition OWN_DATABASE = IndexDefinition.file("own")
            .withDatabase("jdbc:postgresql://db.example/vectors", "vectors", "s3cret");

    @TempDir
    Path data;

    private LocalManagementRuntime runtime;
    private VectorStoreEditingService editing;
    private final List<Map<String, Object>> runs = new CopyOnWriteArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        Path tools = data.resolve("tools");
        runtime = new ManagementRuntimeBuilder().modelGateway(new ScriptedModel().alwaysAnswer("ok"))
                .dataDirectory(data.resolve("data")).without(SessionTitleGeneratorPlugin.class)
                .plugin(new FileStorePlugin(), new LlmConfigPlugin(), new VectorStorePlugin())
                .plugin(Plugin.of("ingestion-workflow", registry -> registry.provide(IngestionWorkflow.class,
                        () -> new IngestionWorkflow() {
                            @Override
                            public String run(String workflowName, Map<String, Object> params) {
                                runs.add(params);
                                return "ingested";
                            }

                            @Override
                            public void runInSession(String workflowName, Map<String, Object> params,
                                                     ToolCallScope scope) {
                                throw new UnsupportedOperationException();
                            }
                        })))
                .plugin(Plugin.of("tools-in-the-test-directory", registry -> registry.provide(ToolSettingSource.class,
                        () -> key -> key.equals(ToolEnvironment.DEFAULT_BASE_DIR) ? Optional.of(tools.toString())
                                : Optional.empty())))
                .plugin(Plugin.of("notes-are-annas-and-the-handbook-read-only", registry -> registry.contribute(
                        AccessRule.class, (who, action, what) -> {
                            if (!(what instanceof AccessResource.VectorStore store) || who.isSystem() || who.is(CAROL)) {
                                return AccessVote.ABSTAIN;
                            }
                            if (store.name().equals("notes")) {
                                return who.is(ANNA) ? AccessVote.ALLOW : AccessVote.DENY;
                            }
                            return store.name().equals("handbook") && action == AccessAction.WRITE ? AccessVote.DENY
                                    : AccessVote.ABSTAIN;
                        })))
                .build();
        runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
        editing = runtime.get(VectorStoreEditingService.class);
        as(AS_SYSTEM, () -> {
            vectorStoreService().getOrCreate("notes", VectorStoreSpec.of()).addMember(EntityRef.file("listed"));
            return vectorStoreService().getOrCreate("handbook", VectorStoreSpec.of());
        });
    }

    @AfterEach
    void tearDown() {
        runtime.close();
    }

    @Test
    void the_manager_saves_an_index_whose_password_nobody_is_shown_and_a_masked_one_keeps_it() throws Exception {
        IndexView saved = as(AS_CAROL, () -> editing.saveIndex(OWN_DATABASE));
        as(AS_CAROL, () -> editing.saveIndex(OWN_DATABASE.withPassword(VectorStoreEditingService.MASKED_PASSWORD)
                .withDescription("moved")));

        assertThat(saved.definition().password()).contains(VectorStoreEditingService.MASKED_PASSWORD);
        assertThat(as(AS_SYSTEM, () -> vectorStoreService().findIndex("own")).orElseThrow().definition())
                .satisfies(stored -> assertThat(stored.password()).contains("s3cret"))
                .satisfies(stored -> assertThat(stored.description()).isEqualTo("moved"));
        for (Scope anyone : List.of(AS_CAROL, AS_ANNA, AS_SYSTEM)) {
            assertThat(as(anyone, () -> editing.findIndex("own"))).get()
                    .satisfies(index -> assertThat(index.definition().password())
                            .contains(VectorStoreEditingService.MASKED_PASSWORD));
            assertThat(as(anyone, () -> editing.findIndexes())).extracting(index -> index.definition().password())
                    .doesNotContain(Optional.of("s3cret"));
        }
        for (Scope stranger : List.of(AS_ANNA, AS_NOBODY)) {
            assertThatThrownBy(() -> as(stranger, () -> editing.saveIndex(OWN_DATABASE.withPassword("other"))))
                    .isInstanceOf(AccessDeniedException.class);
        }
        assertThat(as(AS_SYSTEM, () -> vectorStoreService().findIndex("own")).orElseThrow().definition().password())
                .contains("s3cret");
    }

    @Test
    void the_writer_and_the_system_ingest_a_file_the_others_do_not() throws Exception {
        StoredFile annas = as(AS_ANNA, () -> fileStore().save("annas.txt", "text/plain", in(""), ANNA.value()));
        StoredFile bens = as(AS_BEN, () -> fileStore().save("bens.txt", "text/plain", in(""), BEN.value()));

        assertThat(as(AS_ANNA, () -> editing.ingest("notes", annas.id().value()))).isEqualTo("annas.txt: ingested");
        assertThat(as(AS_SYSTEM, () -> editing.ingest("notes", annas.id().value()))).isEqualTo("annas.txt: ingested");
        assertThatThrownBy(() -> as(AS_BEN, () -> editing.ingest("handbook", annas.id().value())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> as(AS_BEN, () -> editing.ingest("notes", bens.id().value())))
                .isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> as(AS_ANNA, () -> editing.ingest("handbook", annas.id().value())))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(AS_NOBODY, () -> editing.ingest("notes", annas.id().value())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(runs).hasSize(2).allSatisfy(params -> assertThat(params)
                .containsEntry("store", "notes").containsEntry("file_id", annas.id().value())
                .containsEntry("file", "vector-store-uploads/notes/annas.txt"));
        assertThat(data.resolve("tools/vector-store-uploads")).isDirectoryContaining(path -> true)
                .satisfies(spool -> assertThat(spool.resolve("handbook")).doesNotExist());
    }

    @Test
    void an_upload_is_the_uploaders_file_and_a_refused_one_leaves_none_behind() throws Exception {
        assertThat(as(AS_ANNA, () -> editing.ingest("notes", "a.txt", "text/plain", in(""))))
                .isEqualTo("a.txt: ingested");
        assertThat(as(AS_ANNA, () -> fileStore().list())).extracting(StoredFile::name).containsExactly("a.txt");

        assertThatThrownBy(() -> as(AS_BEN, () -> editing.ingest("notes", "b.txt", "text/plain", in(""))))
                .isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> as(AS_ANNA, () -> editing.ingest("handbook", "c.txt", "text/plain", in(""))))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(AS_NOBODY, () -> editing.ingest("notes", "d.txt", "text/plain", in(""))))
                .isInstanceOf(NoSuchElementException.class);

        assertThat(as(AS_SYSTEM, () -> fileStore().list())).extracting(StoredFile::name).containsExactly("a.txt");
    }

    @Test
    void the_writer_takes_a_member_off_a_store_the_others_do_not() throws Exception {
        as(AS_SYSTEM, () -> {
            vectorStoreService().get("handbook").addMember(EntityRef.file("listed"));
            return null;
        });

        assertThatThrownBy(() -> as(AS_BEN, () -> editing.removeMember("notes", "listed")))
                .isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> as(AS_NOBODY, () -> editing.removeMember("notes", "listed")))
                .isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> as(AS_ANNA, () -> editing.removeMember("handbook", "listed")))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(as(AS_SYSTEM, () -> vectorStoreService().get("notes").members())).hasSize(1);

        assertThat(as(AS_ANNA, () -> editing.removeMember("notes", "listed"))).isEqualTo(1);
        assertThat(as(AS_SYSTEM, () -> editing.removeMember("handbook", "listed"))).isEqualTo(1);
        assertThat(as(AS_SYSTEM, () -> vectorStoreService().get("notes").members())).isEmpty();
    }

    private VectorStoreService vectorStoreService() {
        return runtime.get(VectorStoreService.class);
    }

    private FileStore fileStore() {
        return runtime.get(FileStore.class);
    }

    private <T> T as(Scope scope, Callable<T> body) throws Exception {
        return runtime.scopeSupplier().callIn(scope, body);
    }

    private static InputStream in(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}
