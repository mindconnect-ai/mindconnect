package ai.mindconnect.cli;

import ai.mindconnect.common.util.AtomicFiles;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads and writes {@link CliState} to {@code ~/.mindconnect-cli/state.json}.
 * Failure-tolerant and best-effort: losing the state only means the user is not
 * resumed. Writes go through a temporary file and an atomic move, so a crash
 * never leaves a half-written state file.
 */
@Component
public class CliStateStore {

    private static final Logger log = LoggerFactory.getLogger(CliStateStore.class);
    private static final String DIR_NAME = ".mindconnect-cli";
    private static final String FILE_NAME = "state.json";

    private final ObjectMapper objectMapper;
    private final Path stateFile;

    public CliStateStore(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        Path home = Path.of(System.getProperty("user.home", "."));
        this.stateFile = home.resolve(DIR_NAME).resolve(FILE_NAME);
    }

    public CliState load() {
        if (!Files.exists(stateFile)) return CliState.empty();
        try {
            return objectMapper.readValue(stateFile.toFile(), CliState.class);
        } catch (IOException e) {
            log.warn("Could not read CLI state from {} — starting at agent list. Reason: {}",
                    stateFile, e.getMessage());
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
