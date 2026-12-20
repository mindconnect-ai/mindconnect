package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Admin UI start: a runtime without the extensions is refused once, with every service it lacks named. */
class AdminUiRequiredServicesTest {

    @TempDir
    Path data;

    @Test
    void a_runtime_that_lacks_services_is_refused_with_all_of_them_in_one_message() {
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(new ScriptedModel())
                .dataDirectory(data).build()) {
            AdminUiInput input = new AdminUiInput(runtime, null, null, null, null, null, null);

            assertThatThrownBy(() -> new AdminUi(input))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageStartingWith("The admin UI needs services no plugin provides: ")
                    .hasMessageContaining("ExtensionService")
                    .hasMessageContaining("InstalledSeedRepository");
        }
    }

    @Test
    void every_service_a_part_needs_is_named_once() {
        assertThat(AdminUi.requiredServices()).doesNotHaveDuplicates()
                .contains(ProfileAdminUi.REQUIRED_SERVICES.toArray(Class<?>[]::new));
    }
}
