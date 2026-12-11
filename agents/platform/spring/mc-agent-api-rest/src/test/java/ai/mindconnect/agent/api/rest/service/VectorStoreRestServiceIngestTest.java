package ai.mindconnect.agent.api.rest.service;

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
import org.junit.jupiter.api.Test;
import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Ingesting a stored file reads it as the caller: a file the caller may not
 * read is reported like a missing one, before any store is touched.
 */
class VectorStoreRestServiceIngestTest {

    @TempDir
    Path dir;

    @Test
    void aFileTheReaderMayNotReadIsReportedLikeAMissingOne() throws Exception {
        FileStore files = new FilesystemFileStore(dir.resolve("data"), ScopeSupplier.fixed(new Namespace("test")),
                new JsonMapperFactory(List.of(new IdJsonModule())));
        StoredFile alices = files.save("notes.txt", "text/plain",
                new ByteArrayInputStream("secret".getBytes(StandardCharsets.UTF_8)), "alice");
        var beans = new StaticListableBeanFactory();
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(JsonMapperFactory.class, () -> new JsonMapperFactory(List.of(new IdJsonModule())));
        beans.addBean("files", files);
        VectorStoreRestService service = new VectorStoreRestService(beans.getBeanProvider(VectorStoreService.class),
                beans.getBeanProvider(FileStore.class), dir.resolve("tools").toString(),
                beans.getBeanProvider(DocumentTextReader.class),
                new IngestionWorkflowExecution(beans.getBeanProvider(WorkflowDataRepository.class),
                        beans.getBeanProvider(ai.mindconnect.common.env.EnvVarResolver.class), registry));

        assertThatThrownBy(() -> service.ingestStoredFile("handbook", alices.id().value(), UserId.of("bob")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("No such file");
        // Alice's own file passes the check and goes on to the stores — which this host has none of.
        assertThatThrownBy(() -> service.ingestStoredFile("handbook", alices.id().value(), UserId.of("alice")))
                .isInstanceOf(NotConfiguredException.class);
    }
}
