package ai.mindconnect.vectorstore.service;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.vectorstore.domain.ChunkPage;
import ai.mindconnect.vectorstore.domain.EmbeddingChunk;
import ai.mindconnect.vectorstore.domain.EmbeddingHit;
import ai.mindconnect.vectorstore.domain.EmbeddingQuery;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntityType;
import ai.mindconnect.vectorstore.domain.IndexedEntity;
import ai.mindconnect.vectorstore.domain.MetadataField;
import ai.mindconnect.vectorstore.port.out.EmbeddingIndex;
import ai.mindconnect.vectorstore.port.out.EntryStore;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MemoryEmbeddingIndexTest {

    private static final String MODEL = "nomic";
    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");

    private static final EntityRef FILE_A = EntityRef.of(EntityType.FILE, "files", "file-a");
    private static final EntityRef FILE_B = EntityRef.of(EntityType.FILE, "files", "file-b");
    private static final EntityRef INBOX_1 = new EntityRef(EntityType.MAIL, "email.freemail", "INBOX", "7-1");
    private static final EntityRef INBOX_2 = new EntityRef(EntityType.MAIL, "email.freemail", "INBOX", "7-2");
    private static final EntityRef ARCHIVE_1 = new EntityRef(EntityType.MAIL, "email.freemail", "Archive", "9-1");

    private final EmbeddingIndex index = new MemoryEmbeddingIndex(EntryStore.NONE);

    @Test
    void searchesOnlyTheNamedEntitiesAndStillFillsTopK() {
        List<EmbeddingChunk> near = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            near.add(chunk("n" + i, 1f, 0.001f * i, 0f));
        }
        index.replace(EntityRef.of(EntityType.FILE, "files", "big"), Optional.empty(), "1", MODEL, near);
        index.replace(FILE_A, Optional.of(ALICE), "1", MODEL, List.of(chunk("a0", 0.8f, 0.2f, 0f), chunk("a1", 0.5f, 0.5f, 0f)));
        index.replace(FILE_B, Optional.of(ALICE), "1", MODEL, List.of(chunk("b0", 0f, 0f, 1f)));

        List<EmbeddingHit> hits = index.search(EmbeddingQuery.of(MODEL, Set.of(FILE_A, FILE_B)), vec(1f, 0f, 0f), 3);

        assertThat(hits).extracting(h -> h.chunk().id()).containsExactly("a0", "a1", "b0");
        assertThat(hits).extracting(EmbeddingHit::ref).containsExactly(FILE_A, FILE_A, FILE_B);
        assertThat(hits.get(0).score()).isCloseTo(0.970, org.assertj.core.data.Offset.offset(0.001));
        assertThat(hits).allSatisfy(h -> assertThat(h.chunk().embedding()).isEmpty());
        assertThat(index.search(EmbeddingQuery.of(MODEL, Set.of()), vec(1f, 0f, 0f), 3)).isEmpty();
    }

    @Test
    void searchesMailOfOneFolderOfOneOwner() {
        index.replace(INBOX_1, Optional.of(ALICE), "v", MODEL, List.of(chunk("c0", 1f, 0f, 0f)));
        index.replace(INBOX_2, Optional.of(ALICE), "v", MODEL, List.of(chunk("c0", 0.9f, 0.1f, 0f)));
        index.replace(ARCHIVE_1, Optional.of(ALICE), "v", MODEL, List.of(chunk("c0", 1f, 0f, 0f)));
        index.replace(new EntityRef(EntityType.MAIL, "email.freemail", "INBOX", "7-3"), Optional.of(BOB), "v", MODEL,
                List.of(chunk("c0", 1f, 0f, 0f)));
        index.replace(FILE_A, Optional.of(ALICE), "1", MODEL, List.of(chunk("a0", 1f, 0f, 0f)));

        List<EmbeddingHit> inbox = index.search(
                EmbeddingQuery.ofTypes(MODEL, EntityType.MAIL).owner(ALICE).in("email.freemail", "INBOX"), vec(1f, 0f, 0f), 10);
        List<EmbeddingHit> allMail = index.search(
                EmbeddingQuery.ofTypes(MODEL, EntityType.MAIL).owner(ALICE).in("email.freemail"), vec(1f, 0f, 0f), 10);
        List<EmbeddingHit> everything = index.search(
                EmbeddingQuery.ofTypes(MODEL, EntityType.MAIL, EntityType.FILE).owner(ALICE), vec(1f, 0f, 0f), 10);

        assertThat(inbox).extracting(EmbeddingHit::ref).containsExactly(INBOX_1, INBOX_2);
        assertThat(allMail).extracting(EmbeddingHit::ref).containsExactlyInAnyOrder(INBOX_1, INBOX_2, ARCHIVE_1);
        assertThat(everything).extracting(EmbeddingHit::ref).containsExactlyInAnyOrder(INBOX_1, INBOX_2, ARCHIVE_1, FILE_A);
    }

    @Test
    void ownerOrSharedIncludesWhatBelongsToNobody() {
        index.replace(FILE_A, Optional.of(ALICE), "1", MODEL, List.of(chunk("a0", 1f, 0f, 0f)));
        index.replace(FILE_B, Optional.empty(), "1", MODEL, List.of(chunk("b0", 1f, 0f, 0f)));
        index.replace(EntityRef.of(EntityType.FILE, "files", "file-c"), Optional.of(BOB), "1", MODEL, List.of(chunk("c0", 1f, 0f, 0f)));

        assertThat(index.search(EmbeddingQuery.ofTypes(MODEL, EntityType.FILE).ownerOrShared(ALICE), vec(1f, 0f, 0f), 10))
                .extracting(EmbeddingHit::ref).containsExactlyInAnyOrder(FILE_A, FILE_B);
        assertThat(index.search(EmbeddingQuery.ofTypes(MODEL, EntityType.FILE).owner(ALICE), vec(1f, 0f, 0f), 10))
                .extracting(EmbeddingHit::ref).containsExactly(FILE_A);
    }

    @Test
    void relocateMovesEveryModelWithoutReembedding() {
        index.replace(INBOX_1, Optional.of(ALICE), "v1", "nomic", List.of(chunk("c0", 1f, 0f, 0f)));
        index.replace(INBOX_1, Optional.of(ALICE), "v1", "other", List.of(chunk("c0", 0f, 1f, 0f)));
        EntityRef moved = INBOX_1.movedTo("Archive", "9-5");

        index.relocate(INBOX_1, moved);

        assertThat(index.chunkCount(INBOX_1, "nomic")).isZero();
        assertThat(index.indexedVersion(moved, "nomic")).contains("v1");
        assertThat(index.chunkCount(moved, "other")).isEqualTo(1);
        assertThat(index.search(EmbeddingQuery.ofTypes(MODEL, EntityType.MAIL).owner(ALICE).in("email.freemail", "Archive"),
                vec(1f, 0f, 0f), 10)).extracting(EmbeddingHit::ref).containsExactly(moved);
        assertThatThrownBy(() -> index.relocate(moved, EntityRef.of(EntityType.FILE, "files", "x")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void versionsModelsAndReplacement() {
        index.replace(FILE_A, Optional.of(ALICE), "v1", "nomic", List.of(chunk("a0", 1f, 0f, 0f), chunk("a1", 0f, 1f, 0f)));
        index.replace(FILE_A, Optional.of(ALICE), "v1", "other", List.of(chunk("x0", 1f, 0f, 0f)));
        index.replace(FILE_A, Optional.of(ALICE), "v2", "nomic", List.of(chunk("a2", 0f, 0f, 1f)));

        assertThat(index.indexedVersion(FILE_A, "nomic")).contains("v2");
        assertThat(index.indexedVersion(FILE_A, "other")).contains("v1");
        assertThat(index.chunkCount(FILE_A, "nomic")).isEqualTo(1);

        index.replace(FILE_A, Optional.of(ALICE), "v3", "nomic", List.of());
        assertThat(index.indexedVersion(FILE_A, "nomic")).isEmpty();
        index.delete(FILE_A);
        assertThat(index.indexedVersion(FILE_A, "other")).isEmpty();
    }

    @Test
    void keepsItsOwnCopyOfTheVectors() {
        float[] buffer = vec(1f, 0f, 0f);
        index.replace(FILE_A, Optional.of(ALICE), "1", MODEL, List.of(new EmbeddingChunk("a0", 0, "a0", Map.of(), buffer)));
        buffer[0] = 0f;
        buffer[1] = 1f;

        assertThat(index.search(EmbeddingQuery.of(MODEL, Set.of(FILE_A)), vec(1f, 0f, 0f), 1).get(0).score())
                .isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-6));
    }

    @Test
    void rejectsBadInput() {
        assertThatThrownBy(() -> index.replace(FILE_A, Optional.of(ALICE), "1", MODEL, List.of(chunk("a0", 1f, 0f, 0f), chunk("a0", 0f, 1f, 0f))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> index.replace(FILE_A, Optional.of(ALICE), "1", MODEL, List.of(
                chunk("a0", 1f, 0f, 0f), new EmbeddingChunk("a1", 1, "a1", Map.of(), vec(1f, 0f)))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> index.replace(FILE_A, Optional.of(ALICE), "1", MODEL, List.of(chunk("a0", 0f, 0f, 0f))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> index.replace(FILE_A, Optional.of(ALICE), null, MODEL, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> index.search(EmbeddingQuery.of(MODEL, Set.of(FILE_A)), vec(0f, 0f, 0f), 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EmbeddingQuery.ofTypes(MODEL)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void relocatingSomethingNeverIndexedLeavesTheTargetAlone() {
        EntityRef moved = INBOX_1.movedTo("Archive", "9-5");
        index.replace(moved, Optional.of(ALICE), "v1", MODEL, List.of(chunk("c0", 1f, 0f, 0f)));

        index.relocate(INBOX_1, moved);

        assertThat(index.indexedVersion(moved, MODEL)).contains("v1");
    }

    @Test
    void anAttributeSearchMustSayWhoseEntriesItMeans() {
        index.replace(FILE_A, Optional.of(ALICE), "1", MODEL, List.of(chunk("a0", 1f, 0f, 0f)));
        index.replace(FILE_B, Optional.of(BOB), "1", MODEL, List.of(chunk("b0", 1f, 0f, 0f)));

        assertThatThrownBy(() -> index.search(EmbeddingQuery.ofTypes(MODEL, EntityType.FILE), vec(1f, 0f, 0f), 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(index.search(EmbeddingQuery.ofTypes(MODEL, EntityType.FILE).anyOwner(), vec(1f, 0f, 0f), 10))
                .extracting(EmbeddingHit::ref).containsExactlyInAnyOrder(FILE_A, FILE_B);
        assertThat(index.search(EmbeddingQuery.ofTypes(MODEL, EntityType.FILE).sharedOnly(), vec(1f, 0f, 0f), 10)).isEmpty();
        // A ref list was authorised by whoever built it: no owner needed.
        assertThat(index.search(EmbeddingQuery.of(MODEL, Set.of(FILE_B)), vec(1f, 0f, 0f), 10)).hasSize(1);
    }

    @Test
    void rejectsChunksWithoutTextAndVectorsThatAreNotFinite() {
        assertThatThrownBy(() -> index.replace(FILE_A, Optional.of(ALICE), "1", MODEL, List.of(
                new EmbeddingChunk("a0", 0, null, Map.of(), vec(1f, 0f, 0f)))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> index.replace(FILE_A, Optional.of(ALICE), "1", MODEL, List.of(chunk("a0", Float.NaN, 1f, 0f))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> index.search(EmbeddingQuery.of(MODEL, Set.of(FILE_A)),
                vec(Float.POSITIVE_INFINITY, 0f, 0f), 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void metadataWithoutAValueIsDropped() {
        Map<String, String> metadata = new java.util.HashMap<>();
        metadata.put("from", null);
        metadata.put("subject", "Rechnung");
        index.replace(FILE_A, Optional.of(ALICE), "1", MODEL, List.of(new EmbeddingChunk("a0", 0, "a0", metadata, vec(1f, 0f, 0f))));

        assertThat(index.search(EmbeddingQuery.of(MODEL, Set.of(FILE_A)), vec(1f, 0f, 0f), 1).get(0).chunk().metadata())
                .containsExactly(Map.entry("subject", "Rechnung"));
    }

    @Test
    void declaredFieldsTakeRangeAndListFilters() {
        index.declareField(new MetadataField(EntityType.MAIL, "received_at", MetadataField.Kind.TIMESTAMP));
        index.declareField(new MetadataField(EntityType.MAIL, "size", MetadataField.Kind.NUMBER));
        index.replace(INBOX_1, Optional.of(ALICE), "v", MODEL, List.of(new EmbeddingChunk("c0", 0, "early",
                Map.of("received_at", "2026-09-01T08:00:00Z", "size", "9"), vec(1f, 0f, 0f))));
        index.replace(INBOX_2, Optional.of(ALICE), "v", MODEL, List.of(new EmbeddingChunk("c0", 0, "late",
                Map.of("received_at", "2026-09-10T08:00:00.5Z", "size", "100"), vec(1f, 0f, 0f))));
        index.replace(ARCHIVE_1, Optional.of(ALICE), "v", MODEL, List.of(new EmbeddingChunk("c0", 0, "later",
                Map.of("received_at", "2026-09-20T00:00:00Z", "size", "2000"), vec(1f, 0f, 0f))));
        EmbeddingQuery mail = EmbeddingQuery.ofTypes(MODEL, EntityType.MAIL).owner(ALICE);

        assertThat(index.search(mail.atLeast("received_at", "2026-09-05T00:00:00Z"), vec(1f, 0f, 0f), 10))
                .extracting(EmbeddingHit::ref).containsExactlyInAnyOrder(INBOX_2, ARCHIVE_1);
        assertThat(index.search(mail.between("received_at", "2026-09-01T00:00:00Z", "2026-09-10T08:00:00.500Z"),
                vec(1f, 0f, 0f), 10)).extracting(EmbeddingHit::ref).containsExactlyInAnyOrder(INBOX_1, INBOX_2);
        // Numbers compare as numbers: 9 < 100, although "9" > "100" as text.
        assertThat(index.search(mail.atMost("size", "100"), vec(1f, 0f, 0f), 10))
                .extracting(EmbeddingHit::ref).containsExactlyInAnyOrder(INBOX_1, INBOX_2);
        assertThat(index.search(mail.whereIn("size", "9", "2000.0"), vec(1f, 0f, 0f), 10))
                .extracting(EmbeddingHit::ref).containsExactlyInAnyOrder(INBOX_1, ARCHIVE_1);
        // A ref list reaches the fields of its refs' types.
        assertThat(index.search(EmbeddingQuery.of(MODEL, Set.of(INBOX_1, INBOX_2)).atLeast("size", "50"),
                vec(1f, 0f, 0f), 10)).extracting(EmbeddingHit::ref).containsExactly(INBOX_2);
        // Stored in the fixed UTC form.
        assertThat(index.search(EmbeddingQuery.of(MODEL, Set.of(INBOX_2)), vec(1f, 0f, 0f), 1).get(0).chunk().metadata())
                .containsEntry("received_at", "2026-09-10T08:00:00.500Z");
    }

    @Test
    void equality_on_a_timestamp_field_finds_the_instant_however_it_was_written() {
        index.declareField(new MetadataField(EntityType.MAIL, "received_at", MetadataField.Kind.TIMESTAMP));
        index.replace(INBOX_1, Optional.of(ALICE), "v", MODEL, List.of(new EmbeddingChunk("c0", 0, "millis",
                Map.of("received_at", "2026-09-01T08:00:00.000Z"), vec(1f, 0f, 0f))));
        index.replace(INBOX_2, Optional.of(ALICE), "v", MODEL, List.of(new EmbeddingChunk("c0", 0, "offset",
                Map.of("received_at", "2026-09-01T10:00:00+02:00"), vec(1f, 0f, 0f))));
        index.replace(ARCHIVE_1, Optional.of(ALICE), "v", MODEL, List.of(new EmbeddingChunk("c0", 0, "other",
                Map.of("received_at", "2026-09-02T08:00:00Z"), vec(1f, 0f, 0f))));

        assertThat(index.search(EmbeddingQuery.ofTypes(MODEL, EntityType.MAIL).owner(ALICE)
                        .where("received_at", "2026-09-01T08:00:00Z"), vec(1f, 0f, 0f), 10))
                .extracting(EmbeddingHit::ref).containsExactlyInAnyOrder(INBOX_1, INBOX_2);
    }

    @Test
    void rangesNeedADeclaredFieldAndValuesMustFitIt() {
        index.declareField(new MetadataField(EntityType.MAIL, "size", MetadataField.Kind.NUMBER));
        index.replace(FILE_A, Optional.of(ALICE), "1", MODEL, List.of(new EmbeddingChunk("a0", 0, "a0", Map.of("size", "9"), vec(1f, 0f, 0f))));

        assertThatThrownBy(() -> index.search(EmbeddingQuery.ofTypes(MODEL, EntityType.FILE).owner(ALICE)
                .atLeast("size", "1"), vec(1f, 0f, 0f), 10)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not declared");
        assertThatThrownBy(() -> index.replace(INBOX_1, Optional.of(ALICE), "v", MODEL, List.of(new EmbeddingChunk("c0", 0, "x",
                Map.of("size", "large"), vec(1f, 0f, 0f))))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> index.declareField(new MetadataField(EntityType.MAIL, "size", MetadataField.Kind.TEXT)))
                .isInstanceOf(IllegalArgumentException.class);
        index.declareField(new MetadataField(EntityType.MAIL, "size", MetadataField.Kind.NUMBER));
        assertThat(index.fields()).containsExactly(new MetadataField(EntityType.MAIL, "size", MetadataField.Kind.NUMBER));
        // Equality needs no declaration, on any key.
        assertThat(index.search(EmbeddingQuery.ofTypes(MODEL, EntityType.FILE).owner(ALICE).where("size", "9"),
                vec(1f, 0f, 0f), 10)).hasSize(1);
    }

    @Test
    void listsWhatIsIndexedWithoutRanking() {
        index.replace(FILE_A, Optional.of(ALICE), "v1", MODEL, List.of(chunk("a0", 1f, 0f, 0f), chunk("a1", 0f, 1f, 0f)));
        index.replace(FILE_B, Optional.empty(), "v2", MODEL, List.of(chunk("b0", 1f, 0f, 0f)));
        index.replace(INBOX_1, Optional.of(ALICE), "v", MODEL, List.of(chunk("c0", 1f, 0f, 0f)));
        index.replace(FILE_A, Optional.of(ALICE), "v1", "other", List.of(chunk("x0", 1f, 0f, 0f)));

        assertThat(index.list(EmbeddingQuery.of(MODEL, Set.of(FILE_A, FILE_B))))
                .containsExactly(
                        new IndexedEntity(FILE_A, Optional.of(ALICE), MODEL, "v1", 2),
                        new IndexedEntity(FILE_B, Optional.empty(), MODEL, "v2", 1));
        assertThat(index.list(EmbeddingQuery.ofTypes(MODEL, EntityType.MAIL, EntityType.FILE).owner(ALICE)))
                .extracting(IndexedEntity::ref).containsExactly(FILE_A, INBOX_1);
    }

    @Test
    void chunksAreListedInOrder_searchedByText_andPaged() {
        index.replace(FILE_B, Optional.of(ALICE), "1", MODEL, List.of(
                new EmbeddingChunk("b1", 1, "second of b", Map.of(), vec(1f, 0f, 0f)),
                new EmbeddingChunk("b0", 0, "first of b, 100% sure_", Map.of(), vec(0f, 1f, 0f))));
        index.replace(FILE_A, Optional.of(ALICE), "1", MODEL, List.of(chunk("a0", 1f, 0f, 0f)));
        EmbeddingQuery both = EmbeddingQuery.of(MODEL, Set.of(FILE_A, FILE_B));

        ChunkPage all = index.chunks(both, null, 0, 10);
        assertThat(all.total()).isEqualTo(3);
        assertThat(all.chunks()).extracting(c -> c.chunk().id()).containsExactly("a0", "b0", "b1");
        assertThat(all.chunks()).allSatisfy(c -> assertThat(c.chunk().embedding()).isEmpty());

        assertThat(index.chunks(both, "OF B", 0, 10).chunks()).extracting(c -> c.chunk().id()).containsExactly("b0", "b1");
        assertThat(index.chunks(both, "100%", 0, 10).chunks()).extracting(c -> c.chunk().id()).containsExactly("b0");
        assertThat(index.chunks(both, "_", 0, 10).total()).as("wildcards are taken literally").isEqualTo(1);

        ChunkPage second = index.chunks(both, null, 1, 1);
        assertThat(second.total()).isEqualTo(3);
        assertThat(second.chunks()).extracting(c -> c.ref()).containsExactly(FILE_B);
        assertThat(index.chunks(EmbeddingQuery.of(MODEL, Set.of(FILE_B)), null, 0, 10).total()).isEqualTo(2);
        assertThat(index.chunks(EmbeddingQuery.of(MODEL, Set.of()), null, 0, 10).total()).isZero();
    }

    private static EmbeddingChunk chunk(String id, float x, float y, float z) {
        return new EmbeddingChunk(id, 0, id + " text", Map.of(), vec(x, y, z));
    }

    private static float[] vec(float... values) {
        return values;
    }
}
