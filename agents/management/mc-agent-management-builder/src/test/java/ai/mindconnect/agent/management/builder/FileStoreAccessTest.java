package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.plugin.Plugin;

/**
 * The runtime's file store as the access plugin hands it out: Anna's file is hers to find, read, list and delete;
 * Ben finds nothing of it, reads nothing and deletes nothing; the system reaches it; nobody does not. A file stored
 * for nobody is found by anyone, listed and deleted by none but the system.
 */
class FileStoreAccessTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId BEN = UserId.of("ben");
    private static final Scope AS_ANNA = Scope.of(ACME, ANNA);
    private static final Scope AS_BEN = Scope.of(ACME, BEN);
    private static final Scope AS_SYSTEM = Scope.system(ACME);
    private static final Scope AS_NOBODY = Scope.of(ACME);

    @TempDir
    Path data;

    private LocalManagementRuntime runtime;
    private FileStore files;

    @BeforeEach
    void setUp() {
        runtime = new ManagementRuntimeBuilder().modelGateway(new ScriptedModel().alwaysAnswer("ok"))
                .dataDirectory(data).without(SessionTitleGeneratorPlugin.class)
                .plugin(Plugin.of("files", registry -> registry.provide(FileStore.class, MapFileStore::new)))
                .build();
        files = runtime.get(FileStore.class);
    }

    @AfterEach
    void tearDown() {
        runtime.close();
    }

    @Test
    void the_owner_reaches_her_file_another_user_and_nobody_find_nothing_the_system_everything() throws Exception {
        StoredFile annas = as(AS_ANNA, () -> files.save("a.txt", "text/plain", in("secret"), ANNA.value()));

        assertThat(as(AS_ANNA, () -> files.find(annas.id()))).isPresent();
        assertThat(as(AS_ANNA, () -> read(annas))).isEqualTo("secret");
        assertThat(as(AS_ANNA, files::list)).containsExactly(annas);

        for (Scope stranger : List.of(AS_BEN, AS_NOBODY)) {
            assertThat(as(stranger, () -> files.find(annas.id()))).isEmpty();
            assertThatThrownBy(() -> as(stranger, () -> read(annas))).isInstanceOf(IOException.class);
            assertThat(as(stranger, files::list)).isEmpty();
            as(stranger, () -> {
                files.delete(annas.id());
                return null;
            });
            assertThat(as(AS_SYSTEM, () -> files.find(annas.id()))).isPresent();
        }

        assertThat(as(AS_SYSTEM, () -> read(annas))).isEqualTo("secret");
        assertThat(as(AS_SYSTEM, files::list)).containsExactly(annas);
        as(AS_ANNA, () -> {
            files.delete(annas.id());
            return null;
        });
        assertThat(as(AS_SYSTEM, () -> files.find(annas.id()))).isEmpty();
    }

    @Test
    void a_file_is_stored_only_for_whoever_stores_it_or_by_the_system() throws Exception {
        assertThatThrownBy(() -> as(AS_BEN, () -> files.save("p.txt", "text/plain", in("x"), ANNA.value())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> as(AS_NOBODY, () -> files.save("p.txt", "text/plain", in("x"), ANNA.value())))
                .isInstanceOf(IllegalArgumentException.class);
        StoredFile forAnna = as(AS_SYSTEM, () -> files.save("s.txt", "text/plain", in("x"), ANNA.value()));

        assertThat(as(AS_ANNA, files::list)).containsExactly(forAnna);
    }

    @Test
    void a_file_stored_for_nobody_is_found_by_anyone_but_listed_and_deleted_only_by_the_system() throws Exception {
        StoredFile old = as(AS_SYSTEM, () -> files.save("old.txt", "text/plain", in("old")));

        for (Scope anyone : List.of(AS_ANNA, AS_BEN, AS_NOBODY)) {
            assertThat(as(anyone, () -> read(old))).isEqualTo("old");
            assertThat(as(anyone, files::list)).isEmpty();
            as(anyone, () -> {
                files.delete(old.id());
                return null;
            });
        }
        assertThat(as(AS_SYSTEM, () -> files.find(old.id()))).isPresent();
    }

    private <T> T as(Scope scope, Callable<T> body) throws Exception {
        return runtime.scopeSupplier().callIn(scope, body);
    }

    private String read(StoredFile file) throws IOException {
        try (InputStream content = files.content(file.id())) {
            return new String(content.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static InputStream in(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    /** A file store in memory, checking nothing itself. */
    private static final class MapFileStore implements FileStore {

        private final Map<FileId, StoredFile> stored = new ConcurrentHashMap<>();
        private final Map<FileId, byte[]> contents = new ConcurrentHashMap<>();

        @Override
        public StoredFile save(String name, String contentType, InputStream content, String creator)
                throws IOException {
            FileId id = FileId.of("file-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
            byte[] bytes = content.readAllBytes();
            StoredFile file = new StoredFile(id, name, contentType, bytes.length, Instant.now(), creator);
            stored.put(id, file);
            contents.put(id, bytes);
            return file;
        }

        @Override
        public Optional<StoredFile> find(FileId id) {
            return Optional.ofNullable(stored.get(id));
        }

        @Override
        public InputStream content(FileId id) throws IOException {
            byte[] bytes = contents.get(id);
            if (bytes == null) throw new IOException("No stored file with id '" + id + "'");
            return new ByteArrayInputStream(bytes);
        }

        @Override
        public List<StoredFile> list() {
            return new ArrayList<>(stored.values());
        }

        @Override
        public void delete(FileId id) {
            stored.remove(id);
            contents.remove(id);
        }
    }
}
