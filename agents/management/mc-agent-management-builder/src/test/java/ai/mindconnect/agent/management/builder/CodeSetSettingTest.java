package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.plugin.setting.SharedSetting;

/**
 * What a program sets in code is there for every plugin, the areas beside the agents included, as if
 * the installation had said it in its properties: the data directory the uploads are kept below, and
 * the namespace the start-up work runs in.
 */
class CodeSetSettingTest {

    @TempDir
    Path data;

    @Test
    void the_data_directory_and_the_namespace_set_in_code_reach_the_areas_and_the_start() throws Exception {
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
                .modelGateway(new ScriptedModel().alwaysAnswer("ok"))
                .scope(ScopeSupplier.strict())
                .dataDirectory(data)
                .setting(SharedSetting.NAMESPACE, "acme")
                .without(SessionTitleGeneratorPlugin.class)
                .build()) {
            FileStore files = runtime.get(FileStore.class);
            runtime.scopeSupplier().callIn(Scope.system(new Namespace("acme")), () -> files.save("a.txt", "text/plain",
                    new ByteArrayInputStream("text".getBytes(StandardCharsets.UTF_8)), null));

            assertThat(runtime.get(ai.mindconnect.plugin.PluginRegistry.class).getSetting(SharedSetting.NAMESPACE))
                    .isEqualTo("acme");
            // The upload below the data directory; the start-up migration in acme, not in the default namespace.
            List<String> written;
            try (Stream<Path> below = Files.walk(data)) {
                written = below.filter(Files::isRegularFile).map(path -> data.relativize(path).toString()).toList();
            }
            assertThat(written).as("%s", written)
                    .anyMatch(path -> path.startsWith("acme/") && !path.contains("a.txt"))
                    .noneMatch(path -> path.startsWith("default/"));
        }
    }
}
