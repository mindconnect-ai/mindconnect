package ai.mindconnect.extension.adapter.file;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.extension.domain.ExtensionActivation;
import ai.mindconnect.extension.domain.ExtensionId;
import ai.mindconnect.extension.port.out.ExtensionActivationRepository;
import ai.mindconnect.filerepo.DocumentDirectory;
import ai.mindconnect.filerepo.FileRepo;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * A namespace's decisions about extensions on the file system: one JSON
 * document per decision under {@code <storageDir>/<namespace>/system/extensions/<id>.json}.
 * In the namespace the scope names for the current call, like every other store. No file
 * means no decision — the manifest's default applies.
 */
public class FileExtensionActivationRepository implements ExtensionActivationRepository {

    private static final String DIR = "system/extensions";

    private final DocumentDirectory<ExtensionId, ExtensionActivation> directory;

    public FileExtensionActivationRepository(Path storageDir, ObjectMapper objectMapper, ScopeSupplier scope) {
        this.directory = DocumentDirectory.of(ExtensionActivation.class)
                .path((ExtensionId id) -> DIR + "/" + id.value() + ".json")
                .prettyPrint()
                .build(() -> FileRepo.open(storageDir, scope.namespace().value()), objectMapper);
    }

    @Override
    public Optional<ExtensionActivation> findById(ExtensionId id) {
        // The path is built from the id; a file named like another id is not this decision.
        return directory.findById(id).filter(activation -> activation.extensionId().equals(id));
    }

    @Override
    public List<ExtensionActivation> findAll() {
        return directory.findAll(DIR).stream()
                .sorted(Comparator.comparing(activation -> activation.extensionId().value()))
                .toList();
    }

    @Override
    public void save(ExtensionActivation activation) {
        directory.save(activation.extensionId(), activation);
    }

    @Override
    public void deleteById(ExtensionId id) {
        directory.deleteById(id);
    }
}
