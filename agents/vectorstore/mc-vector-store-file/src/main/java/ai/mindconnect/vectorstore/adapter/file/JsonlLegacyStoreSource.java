package ai.mindconnect.vectorstore.adapter.file;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.vectorstore.service.LegacyStoreSource;
import com.fasterxml.jackson.databind.MappingIterator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;

/** The stores of before 0.9 on files: {@code <dataDir>/<namespace>/vector-stores/<store>.jsonl}, a chunk per line. */
public final class JsonlLegacyStoreSource implements LegacyStoreSource {

    private static final Logger log = LoggerFactory.getLogger(JsonlLegacyStoreSource.class);
    private static final String SUFFIX = ".jsonl";

    private final Path dataDir;
    private final Supplier<JsonMapperFactory> jsonMapperFactory;

    public JsonlLegacyStoreSource(Path dataDir, Supplier<JsonMapperFactory> jsonMapperFactory) {
        this.dataDir = dataDir;
        this.jsonMapperFactory = jsonMapperFactory;
    }

    @Override
    public Map<String, Supplier<List<LegacyChunk>>> stores(Namespace namespace) {
        Map<String, Supplier<List<LegacyChunk>>> stores = new LinkedHashMap<>();
        Path dir = dataDir.resolve(namespace.value()).resolve("vector-stores");
        if (!Files.isDirectory(dir)) {
            return stores;
        }
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(f -> f.getFileName().toString().endsWith(SUFFIX)).sorted().forEach(file -> {
                String name = file.getFileName().toString();
                stores.put(name.substring(0, name.length() - SUFFIX.length()), () -> read(file));
            });
        } catch (IOException e) {
            log.warn("Cannot list {}: {}", dir, e.getMessage());
        }
        return stores;
    }

    private List<LegacyChunk> read(Path file) {
        List<LegacyChunk> chunks = new ArrayList<>();
        try (MappingIterator<LegacyChunk> it = jsonMapperFactory.get().create().readerFor(LegacyChunk.class).readValues(file.toFile())) {
            while (it.hasNext()) {
                chunks.add(it.next());
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read " + file + ": " + e.getMessage(), e);
        }
        return chunks;
    }
}
