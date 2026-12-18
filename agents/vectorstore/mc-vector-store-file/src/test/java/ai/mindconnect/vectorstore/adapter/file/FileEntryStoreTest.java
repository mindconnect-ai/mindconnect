package ai.mindconnect.vectorstore.adapter.file;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.vectorstore.domain.EmbeddingChunk;
import ai.mindconnect.vectorstore.domain.EmbeddingQuery;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntityType;
import ai.mindconnect.vectorstore.domain.MetadataField;
import ai.mindconnect.vectorstore.port.out.EmbeddingIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import ai.mindconnect.jackson.JsonMapperFactory;

import static org.assertj.core.api.Assertions.assertThat;

/** The file persistence's index survives a restart: what is written is read back, moves and deletes included. */
class FileEntryStoreTest {

    private static final String MODEL = "nomic";
    private static final UserId ALICE = UserId.of("alice");
    private static final EntityRef INBOX = new EntityRef(EntityType.MAIL, "email.freemail", "INBOX", "7-1");
    private static final EntityRef FILE = EntityRef.of(EntityType.FILE, EntityRef.FILE_STORE, "file/with:odd chars");

    @TempDir
    Path dir;

    @Test
    void whatIsWrittenIsThereAfterARestart() {
        EmbeddingIndex index = FileEntryStore.index(dir, new JsonMapperFactory(List.of()));
        index.declareField(new MetadataField(EntityType.MAIL, "received_at", MetadataField.Kind.TIMESTAMP));
        index.replace(INBOX, Optional.of(ALICE), "v1", MODEL, List.of(new EmbeddingChunk("c0", 0, "invoice",
                Map.of("received_at", "2026-09-01T08:00:00Z"), new float[]{1f, 0f})));
        index.replace(FILE, Optional.empty(), "1", MODEL, List.of(new EmbeddingChunk("c0", 0, "podman", Map.of(), new float[]{0f, 1f})));
        EntityRef archived = INBOX.movedTo("Archive", "9-4");
        index.relocate(INBOX, archived);
        index.replace(FILE, Optional.empty(), "2", "other", List.of(new EmbeddingChunk("c0", 0, "x", Map.of(), new float[]{1f, 1f})));
        index.replace(FILE, Optional.empty(), "2", "other", List.of());

        FileEntryStore.forget(dir);
        EmbeddingIndex restarted = FileEntryStore.index(dir, new JsonMapperFactory(List.of()));

        assertThat(restarted).isNotSameAs(index);
        assertThat(restarted.indexedVersion(INBOX, MODEL)).isEmpty();
        assertThat(restarted.indexedVersion(archived, MODEL)).contains("v1");
        assertThat(restarted.indexedVersion(FILE, "other")).isEmpty();
        assertThat(restarted.fields()).containsExactly(
                new MetadataField(EntityType.MAIL, "received_at", MetadataField.Kind.TIMESTAMP));
        assertThat(restarted.search(EmbeddingQuery.ofTypes(MODEL, EntityType.MAIL).owner(ALICE)
                .atLeast("received_at", "2026-08-01T00:00:00Z"), new float[]{1f, 0f}, 5))
                .extracting(h -> h.ref()).containsExactly(archived);
        assertThat(restarted.search(EmbeddingQuery.of(MODEL, Set.of(FILE)), new float[]{0f, 1f}, 5))
                .extracting(h -> h.chunk().text()).containsExactly("podman");

        restarted.delete(FILE);
        FileEntryStore.forget(dir);
        assertThat(FileEntryStore.index(dir, new JsonMapperFactory(List.of())).indexedVersion(FILE, MODEL)).isEmpty();
    }

    @Test
    void theSameDirectoryIsOneIndexInTheJvm() throws Exception {
        assertThat(FileEntryStore.index(dir, new JsonMapperFactory(List.of()))).isSameAs(FileEntryStore.index(dir.resolve(".").normalize(), new JsonMapperFactory(List.of())));
        FileEntryStore.index(dir, new JsonMapperFactory(List.of())).replace(FILE, Optional.empty(), "1", MODEL,
                List.of(new EmbeddingChunk("c0", 0, "podman", Map.of(), new float[]{0f, 1f})));
        try (var files = Files.walk(dir.resolve("entries"))) {
            assertThat(files.filter(f -> f.toString().endsWith(".json")).count()).isEqualTo(1);
        }
    }

    @Test
    void an_entry_stored_with_its_owner_as_a_plain_string_reads_back_with_that_owner() throws Exception {
        Path entry = dir.resolve("entries").resolve("00").resolve("stored.json");
        Files.createDirectories(entry.getParent());
        Files.writeString(entry, """
                {"ref":{"type":"mail","source":"email.freemail","container":"INBOX","id":"7-1"},
                 "embeddingModel":"nomic","owner":"alice","version":"v1",
                 "chunks":[{"id":"c0","ordinal":0,"text":"invoice","metadata":{},"embedding":[1.0,0.0]}]}""");

        EmbeddingIndex index = FileEntryStore.index(dir, new JsonMapperFactory(List.of()));

        assertThat(index.search(EmbeddingQuery.ofTypes(MODEL, EntityType.MAIL).owner(ALICE), new float[]{1f, 0f}, 5))
                .extracting(h -> h.owner()).containsExactly(Optional.of(ALICE));
        index.replace(FILE, Optional.of(ALICE), "1", MODEL, List.of(new EmbeddingChunk("c0", 0, "podman", Map.of(), new float[]{0f, 1f})));
        try (var files = Files.walk(dir.resolve("entries"))) {
            assertThat(files.filter(f -> f.toString().endsWith(".json") && !f.equals(entry)).toList())
                    .singleElement().satisfies(f -> assertThat(Files.readString(f)).contains("\"owner\":\"alice\""));
        }
    }

    @Test
    void files_written_before_are_read_and_replaced_under_their_names() throws Exception {
        String hash = ai.mindconnect.common.crypto.Sha256.hex(INBOX.type() + "\u001f" + INBOX.source() + "\u001f"
                + INBOX.container() + "\u001f" + INBOX.id() + "\u001f" + MODEL);
        Path entry = dir.resolve("entries").resolve(hash.substring(0, 2)).resolve(hash + ".json");
        Files.createDirectories(entry.getParent());
        Files.writeString(entry, """
                {"ref":{"type":"mail","source":"email.freemail","container":"INBOX","id":"7-1"},
                 "embeddingModel":"nomic","owner":"alice","version":"v1",
                 "chunks":[{"id":"c0","ordinal":0,"text":"invoice","metadata":{},"embedding":[1.0,0.0]}]}""");
        Path fields = dir.resolve("fields.json");
        Files.writeString(fields, """
                [ {"type":"mail","key":"received_at","kind":"TIMESTAMP"} ]""");

        EmbeddingIndex index = FileEntryStore.index(dir, new JsonMapperFactory(List.of()));
        assertThat(index.indexedVersion(INBOX, MODEL)).contains("v1");
        assertThat(index.fields()).hasSize(1);

        index.replace(INBOX, Optional.of(ALICE), "v2", MODEL, List.of(new EmbeddingChunk("c0", 0, "invoice", Map.of(),
                new float[]{1f, 0f})));
        index.declareField(new MetadataField(EntityType.MAIL, "sender", MetadataField.Kind.TEXT));

        assertThat(Files.readString(entry)).contains("\"version\":\"v2\"");
        assertThat(Files.readString(fields)).contains("sender");
        try (var files = Files.walk(dir)) {
            assertThat(files.filter(Files::isRegularFile).toList()).containsExactlyInAnyOrder(entry, fields);
        }
    }
}
