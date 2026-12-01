package ai.mindconnect.mail.index;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mail.domain.Location;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The windows as a file each. */
class FileMailIndexStoreTest extends MailIndexStoreContract {

    @TempDir
    Path dir;

    @Override
    protected MailIndexStore store() {
        return new FileMailIndexStore(dir, "local", new JsonMapperFactory(List.of()));
    }

    @Test
    void a_window_written_before_is_read_and_replaced_under_its_name() throws Exception {
        Path file = dir.resolve("local/mail-index/me/work/INBOX.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                {"location":{"account":"work","folderId":"INBOX"},"heads":[],"total":12,\
                "syncedAt":"2026-09-23T10:00:00Z","filledTo":50}""");
        MailIndexStore store = store();
        UserId me = UserId.of("me");
        Location inbox = new Location("work", "INBOX");

        assertThat(store.load(me, inbox)).get()
                .satisfies(window -> {
                    assertThat(window.total()).isEqualTo(12);
                    assertThat(window.filledTo()).isEqualTo(50);
                });

        store.save(me, new FolderWindow(inbox, List.of(), 13, Instant.parse("2026-09-24T10:00:00Z"), 50));

        assertThat(store.load(me, inbox)).get().extracting(FolderWindow::total).isEqualTo(13L);
        try (var files = Files.list(file.getParent())) {
            assertThat(files.map(f -> f.getFileName().toString())).containsExactly("INBOX.json");
        }
    }
}
