package ai.mindconnect.extension.adapter.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.extension.plugin.ExtensionRepositoryFactory;
import ai.mindconnect.extension.port.in.ExtensionService;

/** A host that builds its runtime by hand has the extensions, on files, wherever this module is on its class path. */
class ExtensionsOnTheClassPathTest {

    @TempDir
    Path data;

    @Test
    void a_runtime_built_without_a_starter_has_the_extension_service_and_keeps_the_decisions_on_files() {
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(new ScriptedModel())
                .dataDirectory(data).build()) {
            assertThat(runtime.find(ExtensionService.class)).isPresent();
            assertThat(runtime.get(ExtensionRepositoryFactory.class).activations())
                    .isInstanceOf(FileExtensionActivationRepository.class);
        }
    }
}
