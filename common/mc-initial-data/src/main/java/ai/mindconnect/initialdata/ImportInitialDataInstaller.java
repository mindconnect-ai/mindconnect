package ai.mindconnect.initialdata;

import java.util.function.Predicate;

/**
 * {@link InitialDataInstaller} for non-file targets (a database, a repository,
 * an in-memory store). The app supplies two callbacks:
 *
 * <ul>
 *   <li>an <b>existence check</b> — does an entry with this id already exist?</li>
 *   <li>an <b>importer</b> — parse the entry and persist it (JSON → object →
 *       {@code repository.save(...)}, say).</li>
 * </ul>
 *
 * <p>Example:
 * <pre>{@code
 * var installer = new ImportInitialDataInstaller(
 *         id -> store.load(id).isPresent(),
 *         (id, entry) -> {
 *             try (InputStream in = entry.open()) {
 *                 store.save(id, parse(in));
 *             }
 *         });
 * installer.install(InitialData.fromDirectory(Path.of("seeds/workflows")));
 * }</pre>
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
