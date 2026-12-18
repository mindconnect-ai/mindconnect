package ai.mindconnect.initialdata;

import java.util.function.Predicate;

/**
 * {@link InitialDataInstaller} for non-file targets (a database, a repository,
 * an in-memory store): the app passes the existence check and the importer.
 */
public class ImportInitialDataInstaller implements InitialDataInstaller {

    /** Parses and persists one bundled entry under {@code id}. */
    @FunctionalInterface
    public interface Importer {
        void importEntry(String id, InitialData entry) throws Exception;
    }

    private final Predicate<String> existsCheck;
    private final Importer importer;

    public ImportInitialDataInstaller(Predicate<String> existsCheck, Importer importer) {
        this.existsCheck = existsCheck;
        this.importer = importer;
    }

    @Override
    public boolean exists(String id) {
        return existsCheck.test(id);
    }

    @Override
    public void install(String id, InitialData entry) throws Exception {
        importer.importEntry(id, entry);
    }
}
