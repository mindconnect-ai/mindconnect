package ai.mindconnect.agent.cli;

import ai.mindconnect.agent.session.directory.SettingsFilePlugin;
import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import ai.mindconnect.common.file.AtomicFiles;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads and writes {@link CliState} to {@code cli-state.json} in the mindconnect
 * home ({@code MC_HOME}, else {@code ~/.mindconnect}), beside the data the CLI
 * works on. Until that file exists, the one an earlier version left in
 * {@code ~/.mindconnect-cli/state.json} is read, so nobody loses where they were.
 * Failure-tolerant and best-effort: losing the state only means the user is not
 * resumed. Writes go through a temporary file and an atomic move, so a crash
 * never leaves a half-written state file.
 */
@Component
public class CliStateStore {

    private static final Logger log = LoggerFactory.getLogger(CliStateStore.class);
    private static final String FILE_NAME = "cli-state.json";

    private final ObjectMapper objectMapper;
    private final Path stateFile;
    private final Path legacyStateFile;

    /** {@code home} is {@code MC_HOME}; blank means {@code ~/.mindconnect}. */
    public CliStateStore(@Qualifier(SessionAutoConfiguration.OBJECT_MAPPER) ObjectMapper objectMapper, @Value("${MC_HOME:}") String home) {
        this.objectMapper = objectMapper;
        this.stateFile = (home == null || home.isBlank() ? SettingsFilePlugin.DEFAULT_HOME : Path.of(home))
                .resolve(FILE_NAME);
        this.legacyStateFile = Path.of(System.getProperty("user.home", "."), ".mindconnect-cli", "state.json");
    }

    public CliState load() {
        Path file = Files.exists(stateFile) ? stateFile : legacyStateFile;
        if (!Files.exists(file)) return CliState.empty();
        try {
            return objectMapper.readValue(file.toFile(), CliState.class);
        } catch (IOException e) {
            log.warn("Could not read CLI state from {} — starting at agent list. Reason: {}",
                    file, e.getMessage());
            return CliState.empty();
        }
    }

    public void save(CliState state) {
        try {
            AtomicFiles.write(stateFile, out -> objectMapper.writeValue(out, state));
        } catch (IOException e) {
            log.warn("Could not save CLI state to {}: {}", stateFile, e.getMessage());
        }
    }
}
