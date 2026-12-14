package ai.mindconnect.agent.api.service.vectorstore;

import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;

import ai.mindconnect.agent.scope.Scope;

import ai.mindconnect.agent.management.port.in.ManagementRuntime;

import ai.mindconnect.agent.api.service.RegistryRuntime;

import ai.mindconnect.agent.api.service.NotConfiguredException;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.adapter.file.FilesystemFileStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.jackson.JsonMapperFactory;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Ingesting a stored file reads it as the caller: a file the caller may not
 * read is reported like a missing one, before any store is touched.
 */
class VectorStoreApiServiceIngestTest {

    @TempDir
    Path dir;

    @Test
    void aFileTheReaderMayNotReadIsReportedLikeAMissingOne() throws Exception {
        FileStore files = new FilesystemFileStore(dir.resolve("data"), ScopeSupplier.withHome(new Namespace("test")),
                new JsonMapperFactory(List.of(new IdJsonModule())));
        StoredFile alices = files.save("notes.txt", "text/plain",
                new ByteArrayInputStream("secret".getBytes(StandardCharsets.UTF_8)), "alice");
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(JsonMapperFactory.class, () -> new JsonMapperFactory(List.of(new IdJsonModule())));
        ManagementRuntime runtime = RegistryRuntime.over(registry);
        ThreadBoundScopeSupplier scope = ScopeSupplier.withHome(Scope.of(new Namespace("test"), UserId.of("bob")));
        VectorStoreApiService service = new VectorStoreApiService(runtime, new VectorStoreEditingService(runtime),
                new VectorStoreContentService(runtime), new VectorStoreIngestionService(runtime, files,
                new VectorStoreUploadSpool(dir.resolve("tools").toString()), Optional.empty(),
                new IngestionWorkflowService(runtime, Optional.empty())), scope);

        assertThatThrownBy(() -> service.ingest("handbook", alices.id().value()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("No such file");
        assertThatThrownBy(() -> scope.callIn(Scope.of(new Namespace("test"), UserId.of("alice")),
                () -> service.ingest("handbook", alices.id().value())))
                .isInstanceOf(NotConfiguredException.class);
    }
}
