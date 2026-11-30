package ai.mindconnect.initialdata;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Seeds an application from bundled entries on first run.
 *
 * <p>The shared part — skipping entries that already exist and going on past
 * one that fails — lives here as {@link #install(List)}. A concrete installer
 * only decides two things per entry: whether it already
 * {@link #exists(String) exists}, and how to {@link #install(String, InitialData)
 * install} it. That keeps the file-copy and import strategies tiny and lets
 * apps add their own (S3, JPA, …). Which entries there are is the host's
 * business: {@link InitialData} has plain-Java factories, a Spring host
 * resolves a resource pattern with mc-initial-data-spring.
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
