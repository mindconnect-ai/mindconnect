package ai.mindconnect.mcp.gateway.local.config;

import ai.mindconnect.mcp.gateway.port.out.McpServerRepository;
import ai.mindconnect.mcp.gateway.local.service.McpRegistrationJson;
import ai.mindconnect.mcp.gateway.local.adapter.file.FileMcpServerRepository;

import ai.mindconnect.initialdata.FileCopyInitialDataInstaller;
import ai.mindconnect.initialdata.ImportInitialDataInstaller;
import ai.mindconnect.initialdata.InitialData;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.util.List;

/**
 * The registrations an installation ships, put into a store at start-up.
 * Only the default namespace gets them: a namespace somebody creates starts
 * empty. Existing ones are never overwritten — an operator who changed or
 * deleted a bundled server meant to.
 */
public final class BundledMcpRegistrations {

    private BundledMcpRegistrations() {
    }

    /**
     * Puts the registrations {@code entries} into {@code repository}. Files are
     * copied as they are; any other store gets them read and saved.
     */
    public static void seed(McpServerRepository repository, List<InitialData> entries, JsonMapperFactory json) {
        if (repository instanceof FileMcpServerRepository fileMcpServerRepository) {
            new FileCopyInitialDataInstaller(fileMcpServerRepository.directory()).install(entries);
            return;
        }
        ObjectMapper mapper = json.create();
        new ImportInitialDataInstaller(
                id -> repository.findAll().stream().anyMatch(r -> r.id().value().equals(id)),
                (id, entry) -> {
                    try (InputStream in = entry.open()) {
                        repository.save(McpRegistrationJson.read(mapper.readTree(in), entry.name()));
                    }
                }).install(entries);
    }
}
