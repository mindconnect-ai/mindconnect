package ai.mindconnect.agent.tool.adapter.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.domain.ToolSettings;

/** Whether users may add a tool is kept per namespace, and a file from before reads as "inherit". */
class FileToolRepositoryTest {

    @TempDir
    Path storage;

    @Test
    void users_may_add_survives_a_restart_and_is_absent_until_said() {
        ObjectMapper mapper = new ObjectMapper();
        ScopeSupplier acme = ScopeSupplier.withHome(new Namespace("acme"));
        new FileToolRepository(storage, mapper, acme).save("mail_send",
                new ToolSettings(null, null, Map.of(), true));
        new FileToolRepository(storage, mapper, acme).save("glob", new ToolSettings(false, null, Map.of(), null));

        FileToolRepository reread = new FileToolRepository(storage, mapper, acme);
        assertThat(reread.getSettings("mail_send").usersMayAdd()).isTrue();
        assertThat(reread.getSettings("glob").usersMayAdd()).isNull();
        assertThat(new FileToolRepository(storage, mapper, ScopeSupplier.withHome(new Namespace("other")))
                .getSettings("mail_send").usersMayAdd()).as("another namespace decides for itself").isNull();
    }
}
