package ai.mindconnect.initialdata;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.JarURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * A location pattern such as {@code classpath*:initial-data/agent-definitions/*.json} resolved with a class
 * loader alone, as Spring's pattern resolver resolves it: {@code classpath*:} every class path root that has
 * the folder, in the class loader's order, {@code classpath:} the first one; in each the entries directly in
 * the folder whose name matches the last segment, which holds one {@code *}, sorted by name — in a directory
 * and in a jar, nested jars of an executable jar included. A folder no root has is no entry; a root that cannot
 * be read is said and left out.
 */
final class ClasspathLocationPattern {

    private static final Logger log = LoggerFactory.getLogger(ClasspathLocationPattern.class);

    static final String ALL_ROOTS = "classpath*:";
    static final String FIRST_ROOT = "classpath:";

    private final boolean everyRoot;
    private final String folder;
    private final String namePrefix;
    private final String nameSuffix;

    ClasspathLocationPattern(String locationPattern) {
        String location;
        if (locationPattern.startsWith(ALL_ROOTS)) {
            everyRoot = true;
            location = locationPattern.substring(ALL_ROOTS.length());
        } else if (locationPattern.startsWith(FIRST_ROOT)) {
            everyRoot = false;
            location = locationPattern.substring(FIRST_ROOT.length());
        } else {
            throw new IllegalArgumentException("Not a class path pattern: " + locationPattern);
        }
        int slash = location.lastIndexOf('/');
        String folderPart = location.substring(0, slash + 1);
        String namePart = location.substring(slash + 1);
        int star = namePart.indexOf('*');
        if (folderPart.isEmpty() || folderPart.contains("*") || star < 0 || namePart.indexOf('*', star + 1) >= 0) {
            throw new IllegalArgumentException("Only <folder>/<prefix>*<suffix> is supported: " + locationPattern);
        }
        this.folder = folderPart.startsWith("/") ? folderPart.substring(1) : folderPart;
        this.namePrefix = namePart.substring(0, star);
        this.nameSuffix = namePart.substring(star + 1);
    }

    List<InitialData> resolve(ClassLoader classLoader) {
        Map<String, InitialData> found = new LinkedHashMap<>();
        try {
            for (URL root : roots(classLoader)) {
                for (Map.Entry<String, InitialData> entry : entriesIn(root).entrySet()) {
                    found.putIfAbsent(entry.getKey(), entry.getValue());
                }
            }
        } catch (IOException e) {
            log.warn("Cannot scan initial data at {}{}{}*{}: {}", everyRoot ? ALL_ROOTS : FIRST_ROOT, folder,
                    namePrefix, nameSuffix, e.getMessage());
            return List.of();
        }
        return List.copyOf(found.values());
    }

    private List<URL> roots(ClassLoader classLoader) throws IOException {
        if (everyRoot) {
            return Collections.list(classLoader.getResources(folder));
        }
        URL first = classLoader.getResource(folder);
        return first == null ? List.of() : List.of(first);
    }

    private Map<String, InitialData> entriesIn(URL root) throws IOException {
        if ("file".equals(root.getProtocol())) {
            return entriesInDirectory(root);
        }
        URLConnection connection = root.openConnection();
        if (connection instanceof JarURLConnection jar) {
            return entriesInJar(root, jar);
        }
        log.debug("Initial data at {} is neither a directory nor a jar; left out", root);
        return Map.of();
    }

    private Map<String, InitialData> entriesInDirectory(URL root) throws IOException {
        Path directory;
        try {
            directory = Path.of(root.toURI());
        } catch (URISyntaxException e) {
            throw new IOException("Not a path: " + root, e);
        }
        Map<String, InitialData> entries = new LinkedHashMap<>();
        try (Stream<Path> files = Files.list(directory)) {
            files.filter(Files::isRegularFile).map(file -> file.getFileName().toString()).filter(this::matches)
                    .sorted()
                    .forEach(name -> entries.put(directory.resolve(name).toUri().toString(),
                            new InitialData(name, () -> Files.newInputStream(directory.resolve(name)))));
        }
        return entries;
    }

    private Map<String, InitialData> entriesInJar(URL root, JarURLConnection jar) throws IOException {
        JarFile jarFile = jar.getJarFile();
        boolean closeJarFile = !jar.getUseCaches();
        try {
            JarEntry folderEntry = jar.getJarEntry();
            String folderInJar = folderEntry == null ? "" : folderEntry.getName();
            if (!folderInJar.isEmpty() && !folderInJar.endsWith("/")) {
                folderInJar = folderInJar + "/";
            }
            TreeSet<String> names = new TreeSet<>();
            for (Enumeration<JarEntry> jarEntries = jarFile.entries(); jarEntries.hasMoreElements(); ) {
                String entryName = jarEntries.nextElement().getName();
                if (entryName.startsWith(folderInJar)) {
                    String name = entryName.substring(folderInJar.length());
                    if (!name.contains("/") && matches(name)) {
                        names.add(name);
                    }
                }
            }
            String rootUrl = root.toExternalForm().endsWith("/") ? root.toExternalForm() : root.toExternalForm() + "/";
            Map<String, InitialData> entries = new LinkedHashMap<>();
            for (String name : names) {
                URL entryUrl = URI.create(rootUrl + name).toURL();
                entries.put(entryUrl.toExternalForm(), new InitialData(name, entryUrl::openStream));
            }
            return entries;
        } finally {
            if (closeJarFile) {
                jarFile.close();
            }
        }
    }

    private boolean matches(String name) {
        return name.length() >= namePrefix.length() + nameSuffix.length()
                && name.startsWith(namePrefix) && name.endsWith(nameSuffix);
    }

    @Override
    public String toString() {
        return (everyRoot ? ALL_ROOTS : FIRST_ROOT) + folder + namePrefix + "*" + nameSuffix;
    }
}
