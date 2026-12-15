package ai.mindconnect.vectorstore.adapter.file;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.port.out.VectorStoreTemplateRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A template saved from a form opened before another save is refused. */
class TemplateVersioningTest {

    @Test
    void a_save_against_a_stale_version_is_refused(@TempDir Path dir) {
        VectorStoreTemplateRepository templates = new FileVectorStorePersistence(dir,
                ScopeSupplier.withHome(new Namespace("acme")), new JsonMapperFactory(List.of())).templates();
        VectorStoreTemplate template = VectorStoreTemplate.of("knowledge", "embeddings");

        VectorStoreTemplate first = templates.save(template.withVersion(0L));
        assertThat(first.version()).contains(1L);
        VectorStoreTemplate second = templates.save(first.withVersion(1L));
        assertThat(second.version()).contains(2L);

        assertThatThrownBy(() -> templates.save(first))
                .isInstanceOf(StaleVersionException.class);
        assertThatThrownBy(() -> templates.save(template.withVersion(0L)))
                .as("a new template does not overwrite one of the same name")
                .isInstanceOf(StaleVersionException.class);
        assertThat(templates.findById("knowledge")).flatMap(VectorStoreTemplate::version).contains(2L);

        assertThat(templates.save(template).version()).as("no version: no check").contains(3L);
    }
}
