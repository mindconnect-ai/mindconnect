package ai.mindconnect.initialdata;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * One bundled entry an application seeds itself with: its file name and a way
 * to read its content. Where it comes from — a directory, named resources or a
 * location pattern on the class path — is the factory's business; an
 * {@link InitialDataInstaller} only reads it.
 *
 * @param name    the file name, e.g. {@code hello.json}; its {@link #id() id} is
 *                the name without the extension
 * @param content opens the content; every call opens it anew
 */
public record InitialData(String name, Content content) {

    /** Opens the content of one entry. */
    @FunctionalInterface
    public interface Content {
        InputStream open() throws IOException;
    }

    /** The name without its extension: {@code hello.json} is {@code hello}. */
    public String id() {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** Opens the content; the caller closes the stream. */
    public InputStream open() throws IOException {
        return content.open();
    }

    /**
     * The regular files directly in {@code directory}, sorted by name. A
     * directory that does not exist has none.
     */
    public static List<InitialData> fromDirectory(Path directory) {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(Files::isRegularFile)
                    .sorted(Comparator.comparing(file -> file.getFileName().toString()))
                    .map(file -> new InitialData(file.getFileName().toString(), () -> Files.newInputStream(file)))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot list " + directory, e);
        }
    }

    /**
     * The entries of a location pattern on the class path of the current thread's class loader, as Spring's
     * pattern resolver finds them: {@code classpath*:initial-data/agent-definitions/*.json} every root's,
     * {@code classpath:...} the first root's that has the folder; see {@link #onClasspath(ClassLoader, String)}.
     */
    public static List<InitialData> onClasspath(String locationPattern) {
        ClassLoader contextClassLoader = Thread.currentThread().getContextClassLoader();
        return onClasspath(contextClassLoader != null ? contextClassLoader : InitialData.class.getClassLoader(),
                locationPattern);
    }

    /**
     * The entries of {@code locationPattern} — {@code classpath*:} or {@code classpath:}, a folder, and a last
     * segment with one {@code *} — on the class path of {@code classLoader}: in each root (directory, jar or a
     * nested jar of an executable jar) the entries directly in the folder that match, sorted by name, the roots in
     * the class loader's order. A folder no root has is no entry; a root that cannot be read is logged and the
     * pattern finds nothing, as seeding is not worth failing a start for.
     */
    public static List<InitialData> onClasspath(ClassLoader classLoader, String locationPattern) {
        return new ClasspathLocationPattern(locationPattern).resolve(classLoader);
    }

    /**
     * Named resources of {@code classLoader}, e.g.
     * {@code initial-data/workflows/hello.json}, in the order given. Each is
     * named by the part after the last {@code /}. A resource that is not there
     * fails when it is opened, so the installer reports it and goes on with the
     * others.
     */
    public static List<InitialData> fromClasspath(ClassLoader classLoader, List<String> resourceNames) {
        return resourceNames.stream()
                .map(resourceName -> new InitialData(resourceName.substring(resourceName.lastIndexOf('/') + 1),
                        () -> {
                            InputStream in = classLoader.getResourceAsStream(resourceName);
                            if (in == null) {
                                throw new FileNotFoundException(resourceName + " is not on the class path");
                            }
                            return in;
                        }))
                .toList();
    }
}
