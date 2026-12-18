package ai.mindconnect.initialdata;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ImportInitialDataInstallerTest {

    private static final ClassLoader CLASS_LOADER = ImportInitialDataInstallerTest.class.getClassLoader();

    private final Map<String, String> store = new LinkedHashMap<>();

    private final ImportInitialDataInstaller installer = new ImportInitialDataInstaller(
            store::containsKey,
            (id, entry) -> {
                try (InputStream in = entry.open()) {
                    store.put(id, new String(in.readAllBytes(), StandardCharsets.UTF_8).trim());
                }
            });

    @Test
    void a_class_path_resource_is_imported_under_its_id() {
        List<String> installed = installer.install(
                InitialData.fromClasspath(CLASS_LOADER, List.of("initial-data-test/hello.json")));

        assertThat(installed).containsExactly("hello");
        assertThat(store).containsEntry("hello", "{\"greeting\": \"hello\"}");
    }

    @Test
    void an_entry_already_stored_is_left_as_it_is() {
        store.put("hello", "mine");

        List<String> installed = installer.install(
                InitialData.fromClasspath(CLASS_LOADER, List.of("initial-data-test/hello.json")));

        assertThat(installed).isEmpty();
        assertThat(store).containsEntry("hello", "mine");
    }

    @Test
    void a_resource_that_is_missing_does_not_stop_the_others() {
        List<String> installed = installer.install(InitialData.fromClasspath(CLASS_LOADER,
                List.of("initial-data-test/missing.json", "initial-data-test/hello.json")));

        assertThat(installed).containsExactly("hello");
        assertThat(store).containsOnlyKeys("hello");
    }

    @Test
    void an_import_that_fails_does_not_stop_the_others() {
        ImportInitialDataInstaller failingFirst = new ImportInitialDataInstaller(
                store::containsKey,
                (id, entry) -> {
                    if (id.equals("missing")) {
                        throw new IllegalArgumentException("not a workflow");
                    }
                    store.put(id, "imported");
                });

        List<String> installed = failingFirst.install(InitialData.fromClasspath(CLASS_LOADER,
                List.of("initial-data-test/missing.json", "initial-data-test/hello.json")));

        assertThat(installed).containsExactly("hello");
    }
}
