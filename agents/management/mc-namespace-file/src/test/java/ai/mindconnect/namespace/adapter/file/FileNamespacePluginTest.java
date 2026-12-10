package ai.mindconnect.namespace.adapter.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.namespace.plugin.NamespacePlugin;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.port.out.NamespacePurge;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.setting.SharedSetting;

class FileNamespacePluginTest {

    @TempDir
    Path data;

    @Test
    void deletingANamespaceRemovesItsFolder_afterEveryOtherPurgeCouldStillReadIt() throws Exception {
        DefaultPluginRegistry registry = new DefaultPluginRegistry();
        registry.set(SharedSetting.DATA_DIRECTORY, data);
        ObjectMapper mapper = new JsonMapperFactory(List.of(new IdJsonModule())).create()
                .registerModule(new JavaTimeModule());
        registry.provide(ObjectMapper.class, () -> mapper);
        List<Boolean> folderThereForOtherPurge = new ArrayList<>();
        registry.contribute(NamespacePurge.class,
                namespace -> folderThereForOtherPurge.add(Files.exists(data.resolve(namespace.value()))));
        registry.install(new NamespacePlugin());
        registry.install(new FileNamespacePlugin());
        NamespaceService namespaces = registry.get(NamespaceService.class);
        UserId anna = UserId.of("anna");
        namespaces.create("acme", null, anna);
        Files.createDirectories(data.resolve("acme/sessions"));
        Files.writeString(data.resolve("acme/sessions/s1.json"), "{}");

        namespaces.delete(new Namespace("acme"), anna);

        assertThat(folderThereForOtherPurge).containsExactly(true);
        assertThat(data.resolve("acme")).doesNotExist();
        assertThat(namespaces.findNamespace(new Namespace("acme"))).isEmpty();
    }
}
