package ai.mindconnect.initialdata;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/** Initial data found with a class loader alone: in directories and jars, every root or the first, by name. */
class InitialDataOnClasspathTest {

    @TempDir
    Path temp;

    @Test
    void every_root_is_read_in_the_class_loaders_order_each_sorted_by_name() throws IOException {
        Path directory = directory("seeds/agents/b.json", "seeds/agents/a.json", "seeds/agents/notes.md",
                "seeds/agents/deeper/c.json");
        Path jar = jar("seeds/agents/z.json", "seeds/agents/y.json", "seeds/other/x.json");

        try (URLClassLoader loader = loader(directory, jar)) {
            List<InitialData> found = InitialData.onClasspath(loader, "classpath*:seeds/agents/*.json");

            assertThat(found).extracting(InitialData::name).containsExactly("a.json", "b.json", "y.json", "z.json");
            assertThat(read(found.get(2))).isEqualTo("seeds/agents/y.json");
            assertThat(read(found.get(0))).isEqualTo("seeds/agents/a.json");
        }
    }

    @Test
    void a_single_root_pattern_reads_the_first_root_that_has_the_folder() throws IOException {
        Path jar = jar("seeds/agents/z.json");
        Path directory = directory("seeds/agents/a.json");

        try (URLClassLoader loader = loader(jar, directory)) {
            assertThat(InitialData.onClasspath(loader, "classpath:seeds/agents/*.json"))
                    .extracting(InitialData::name).containsExactly("z.json");
        }
    }

    @Test
    void a_folder_no_root_has_is_no_entry() throws IOException {
        try (URLClassLoader loader = loader(directory("seeds/agents/a.json"))) {
            assertThat(InitialData.onClasspath(loader, "classpath*:seeds/none/*.json")).isEmpty();
            assertThat(InitialData.onClasspath(loader, "classpath:seeds/none/*.json")).isEmpty();
        }
    }

    @Test
    void a_pattern_beyond_folder_and_one_star_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(() -> InitialData.onClasspath("classpath*:seeds/**/*.json"));
        assertThatIllegalArgumentException().isThrownBy(() -> InitialData.onClasspath("file:seeds/*.json"));
    }

    private Path directory(String... files) throws IOException {
        Path root = Files.createTempDirectory(temp, "classes");
        for (String file : files) {
            Path path = root.resolve(file);
            Files.createDirectories(path.getParent());
            Files.writeString(path, file);
        }
        return root;
    }

    /** A jar as Maven builds it: with an entry for every folder, which the class loader needs to find a folder. */
    private Path jar(String... files) throws IOException {
        Path jar = Files.createTempFile(temp, "seeds", ".jar");
        try (OutputStream out = Files.newOutputStream(jar); JarOutputStream entries = new JarOutputStream(out)) {
            Set<String> folders = new TreeSet<>();
            for (String file : files) {
                for (int slash = file.indexOf('/'); slash >= 0; slash = file.indexOf('/', slash + 1)) {
                    folders.add(file.substring(0, slash + 1));
                }
            }
            for (String folder : folders) {
                entries.putNextEntry(new JarEntry(folder));
                entries.closeEntry();
            }
            for (String file : files) {
                entries.putNextEntry(new JarEntry(file));
                entries.write(file.getBytes(StandardCharsets.UTF_8));
                entries.closeEntry();
            }
        }
        return jar;
    }

    private static URLClassLoader loader(Path... roots) throws IOException {
        URL[] urls = new URL[roots.length];
        for (int i = 0; i < roots.length; i++) {
            urls[i] = roots[i].toUri().toURL();
        }
        return new URLClassLoader(urls, null);
    }

    private static String read(InitialData entry) throws IOException {
        try (InputStream in = entry.open()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
