package ai.mindconnect.agent.migration.adapter.file;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

import ai.mindconnect.agent.migration.namespace.NamespaceDocuments;
import ai.mindconnect.common.file.AtomicFiles;
import ai.mindconnect.filerepo.FileRepo;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The namespace documents on files: {@code system/namespaces/{id}.json} under
 * the data directory, written pretty-printed as the namespace store writes them.
 */
public final class FileNamespaceDocuments implements NamespaceDocuments {

    private final Path base;
    private final ObjectMapper json;

    public FileNamespaceDocuments(Path base, ObjectMapper json) {
        this.base = base;
        this.json = json;
    }

    private Path directory() {
        return FileRepo.open(base, "system").resolve("namespaces");
    }

    @Override
    public Map<String, ObjectNode> withOwnerOrMembers() {
        Map<String, ObjectNode> found = new LinkedHashMap<>(all());
        found.values().removeIf(object -> !object.has("owner") && !object.has("members"));
        return found;
    }

    @Override
    public Map<String, ObjectNode> all() {
        Path directory = directory();
        Map<String, ObjectNode> found = new LinkedHashMap<>();
        if (!Files.isDirectory(directory)) {
            return found;
        }
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.filter(FileNamespaceDocuments::isDocument).sorted().toList()) {
                JsonNode document = json.readTree(file.toFile());
                if (document instanceof ObjectNode object) {
                    String name = file.getFileName().toString();
                    found.put(name.substring(0, name.length() - ".json".length()), object);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the namespaces in " + directory, e);
        }
        return found;
    }

    @Override
    public void replace(String id, ObjectNode document) {
        Path file = directory().resolve(id + ".json");
        try {
            AtomicFiles.writeString(file, json.writerWithDefaultPrettyPrinter().writeValueAsString(document));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write " + file, e);
        }
    }

    private static boolean isDocument(Path file) {
        String name = file.getFileName().toString();
        return name.endsWith(".json") && !name.startsWith(".") && Files.isRegularFile(file) && !AtomicFiles.isTemporary(file);
    }
}
