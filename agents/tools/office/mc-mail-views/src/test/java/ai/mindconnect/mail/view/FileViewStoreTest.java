package ai.mindconnect.mail.view;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.UserId;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Views in a file per user: written whole, read back the same, one user's never another's. */
class FileViewStoreTest extends ViewStoreContract {

    @TempDir
    Path dir;

    @Override
    protected FileViewStore store() {
        return new FileViewStore(() -> dir, () -> new Namespace("local"), new ObjectMapper().findAndRegisterModules());
    }

    @Test
    void a_users_views_are_one_file_under_the_namespace() {
        store().save(new StoredView(ViewId.saved(), "agent", UserId.of("me"), "Werbung", ViewState.EMPTY,
                Map.of(), null));

        assertThat(Files.exists(dir.resolve("local/mail-views/me.json"))).isTrue();
    }

    @Test
    void views_saved_at_once_are_all_kept() throws Exception {
        FileViewStore store = store();
        UserId me = UserId.of("me");

        // Every save reads the user's one file, adds its view and writes the
        // lot back. Without a lock around that, saves at the same moment each
        // wrote the file as they had read it and all but one view was lost —
        // and sharing one .tmp, they also wrote into each other's file.
        List<Thread> savers = new java.util.ArrayList<>();
        for (int i = 0; i < 40; i++) {
            StoredView view = new StoredView(ViewId.saved(), "agent", me, "List " + i, ViewState.EMPTY, Map.of(),
                    Instant.parse("2026-09-23T10:00:00Z").plusSeconds(i));
            savers.add(Thread.ofVirtual().start(() -> store.save(view)));
        }
        for (Thread saver : savers) saver.join();

        assertThat(store.findByUserIdAndKind(me, "agent")).hasSize(40);
        try (var files = Files.list(dir.resolve("local/mail-views"))) {
            assertThat(files.map(f -> f.getFileName().toString())).containsExactly("me.json");
        }
    }

    @Test
    void nothing_saved_writes_no_file() {
        store().findView(UserId.of("me"), ViewId.allInboxes());
        store().findByUserIdAndKind(UserId.of("me"), null);

        assertThat(Files.exists(dir.resolve("local"))).isFalse();
    }

    @Test
    void a_file_written_before_is_read_and_replaced_under_its_name() throws Exception {
        Path file = dir.resolve("local/mail-views/me.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                {"s/old":{"kind":"agent","title":"Werbung","selected":["m1"],"query":"rabatt","page":2,
                "extra":{},"data":{},"updatedAt":"2026-09-23T10:00:00Z"}}""");
        FileViewStore store = store();
        UserId me = UserId.of("me");

        assertThat(store.findView(me, ViewId.of("s/old"))).get()
                .satisfies(view -> {
                    assertThat(view.title()).isEqualTo("Werbung");
                    assertThat(view.state().query()).isEqualTo("rabatt");
                    assertThat(view.state().page()).isEqualTo(2);
                });

        store.save(new StoredView(ViewId.saved(), "agent", me, "Neu", ViewState.EMPTY, Map.of(),
                Instant.parse("2026-09-24T10:00:00Z")));

        assertThat(store.findByUserIdAndKind(me, "agent")).extracting(StoredView::title).containsExactly("Neu", "Werbung");
        try (var files = Files.list(file.getParent())) {
            assertThat(files.map(f -> f.getFileName().toString())).containsExactly("me.json");
        }
    }

    @Test
    void two_ids_that_once_shared_a_file_have_a_file_each() {
        FileViewStore store = store();
        UserId spaced = UserId.of("a b");
        UserId underscored = UserId.of("a_b");

        store.save(new StoredView(ViewId.saved(), "agent", spaced, "Mine", ViewState.EMPTY, Map.of(), null));
        store.save(new StoredView(ViewId.saved(), "agent", underscored, "Theirs", ViewState.EMPTY, Map.of(), null));

        assertThat(store.findByUserIdAndKind(spaced, null)).extracting(StoredView::title).containsExactly("Mine");
        assertThat(store.findByUserIdAndKind(underscored, null)).extracting(StoredView::title).containsExactly("Theirs");
        assertThat(dir.resolve("local/mail-views/a+b.json")).exists();
        assertThat(dir.resolve("local/mail-views/a_b.json")).exists();
    }

    @Test
    void a_file_under_its_old_name_is_moved_to_the_new_one_and_read() throws Exception {
        Path old = dir.resolve("local/mail-views/alice@example.com.json");
        Files.createDirectories(old.getParent());
        Files.writeString(old, """
                {"s/old":{"kind":"agent","title":"Werbung","selected":[],"page":1,
                "extra":{},"data":{},"updatedAt":"2026-09-23T10:00:00Z"}}""");
        UserId alice = UserId.of("alice@example.com");

        assertThat(store().findByUserIdAndKind(alice, null)).extracting(StoredView::title).containsExactly("Werbung");
        assertThat(dir.resolve("local/mail-views/alice%40example.com.json")).exists();
        assertThat(old).doesNotExist();
    }
}
