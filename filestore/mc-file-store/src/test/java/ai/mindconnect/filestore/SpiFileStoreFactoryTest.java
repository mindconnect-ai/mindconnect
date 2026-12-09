package ai.mindconnect.filestore;

import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.filestore.port.out.FileStoreBackend;
import ai.mindconnect.scope.TenantScope;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SpiFileStoreFactoryTest {

    @Test
    void finds_a_registered_backend_by_its_type() {
        assertThat(SpiFileStoreFactory.backend("test")).get().isInstanceOf(TestBackend.class);
        assertThat(SpiFileStoreFactory.backend("nope")).isEmpty();
    }

    @Test
    void opens_the_backend_with_its_settings_and_scope() {
        TenantScope scope = TenantScope.fixed("ns");
        FileStore store = new SpiFileStoreFactory("test", Map.of("dir", "/x"), scope).fileStore();

        assertThat(TestBackend.lastConfig).isEqualTo(Map.of("dir", "/x"));
        assertThat(TestBackend.lastScope).isSameAs(scope);
        assertThat(store).isNotNull();
    }

    @Test
    void an_unknown_type_names_itself() {
        assertThatThrownBy(() -> new SpiFileStoreFactory("nope", Map.of(), TenantScope.fixed("ns")).fileStore())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'nope'");
    }

    /** Registered in this module's test resources. */
    public static final class TestBackend implements FileStoreBackend {

        static Map<String, String> lastConfig;
        static TenantScope lastScope;

        @Override
        public String type() {
            return "test";
        }

        @Override
        public FileStore open(Map<String, String> config, TenantScope scope) {
            lastConfig = config;
            lastScope = scope;
            return (FileStore) Proxy.newProxyInstance(FileStore.class.getClassLoader(),
                    new Class<?>[] {FileStore.class}, (proxy, method, args) -> null);
        }
    }
}
