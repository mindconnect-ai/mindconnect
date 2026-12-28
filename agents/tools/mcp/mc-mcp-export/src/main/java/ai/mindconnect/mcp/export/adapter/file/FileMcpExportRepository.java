package ai.mindconnect.mcp.export.adapter.file;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.file.AtomicFiles;
import ai.mindconnect.mcp.export.service.McpExportJsonConverter;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.port.out.McpExportRepository;

/**
 * Exports as one JSON file each, {@code <storage>/<namespace>/system/mcp-exports/<name>.json}, where
 * every configuration store keeps its documents; the namespace is the one of the current call. A
 * file is named after its export, whose name is checked to be safe for that. A broken file is
 * skipped with a warning: one bad export must not cost the others.
 */
public final class FileMcpExportRepository implements McpExportRepository {

    private static final Logger log = LoggerFactory.getLogger(FileMcpExportRepository.class);

    private final Path storageDir;
    private final ScopeSupplier scope;
    private final ObjectMapper mapper;
    private final McpExportJsonConverter converter;

    public FileMcpExportRepository(Path storageDir, ScopeSupplier scope, ObjectMapper mapper) {
        this.storageDir = storageDir.toAbsolutePath();
        this.scope = scope;
        this.mapper = mapper;
        this.converter = new McpExportJsonConverter(mapper);
    }

    private Path directory() {
        return storageDir.resolve(scope.namespace().value()).resolve("system").resolve("mcp-exports");
    }

    @Override
    public Optional<McpExportDefinition> findByName(String name) {
        return findAll().stream().filter(export -> export.name().equals(name)).findFirst();
    }

    @Override
    public List<McpExportDefinition> findAll() {
        if (!Files.isDirectory(directory())) {
            return List.of();
        }
        List<McpExportDefinition> exports = new ArrayList<>();
        try (Stream<Path> files = Files.list(directory())) {
            for (Path file : files.filter(path -> path.getFileName().toString().endsWith(".json")).sorted().toList()) {
                read(file).ifPresent(exports::add);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot list the MCP exports in " + directory(), e);
        }
        return List.copyOf(exports);
    }

    private Optional<McpExportDefinition> read(Path file) {
        try {
            return Optional.of(converter.toExport(mapper.readTree(file.toFile())));
        } catch (IOException | IllegalArgumentException e) {
            log.warn("MCP export in {} is not readable and is left out: {}", file, e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void save(McpExportDefinition export) {
        Path file = directory().resolve(export.name() + ".json");
        try {
            AtomicFiles.write(file, out -> mapper.writerWithDefaultPrettyPrinter()
                    .writeValue(out, converter.toDocument(export)));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot save the MCP export '" + export.name() + "'", e);
        }
    }

    @Override
    public void deleteByName(String name) {
        // Looked up first, so that a name is never made a path unless it is an export's.
        findByName(name).ifPresent(export -> {
            try {
                Files.deleteIfExists(directory().resolve(export.name() + ".json"));
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot delete the MCP export '" + name + "'", e);
            }
        });
    }
}
