package ai.mindconnect.initialdata;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Seeds an application from bundled entries on first run: skips what exists and
 * goes on past a failing entry. A concrete installer only decides whether an entry
 * {@link #exists(String) exists} and how to {@link #install(String, InitialData) install} it.
 *
 * <p><b>id</b> is the entry's file name without its extension — e.g.
 * {@code hello.json} → {@code "hello"}.
 */
public interface InitialDataInstaller {

    Logger log = LoggerFactory.getLogger(InitialDataInstaller.class);

    /** Whether an entry with this id is already present in the target. */
    boolean exists(String id);

    /** Install one entry under {@code id} (copy a file, import a row, …). */
    void install(String id, InitialData entry) throws Exception;

    /**
     * Installs every entry whose id is not yet {@link #exists present}. One
     * that fails is logged and the others are installed all the same.
     *
     * @return the ids that were newly installed, in the order given
     */
    default List<String> install(List<InitialData> entries) {
        List<String> installed = new ArrayList<>();
        for (InitialData entry : entries) {
            String id = entry.id();
            if (exists(id)) {
                continue; // keep what the user already has
            }
            try {
                install(id, entry);
                installed.add(id);
                log.info("Installed initial data '{}'", id);
            } catch (Exception e) {
                log.warn("Could not install initial data '{}' from {}: {}", id, entry.name(), e.getMessage());
            }
        }
        return installed;
    }
}
