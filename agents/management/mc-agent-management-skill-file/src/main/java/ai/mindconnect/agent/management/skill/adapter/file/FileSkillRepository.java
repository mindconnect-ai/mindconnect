package ai.mindconnect.agent.management.skill.adapter.file;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.common.Versions;
import ai.mindconnect.filerepo.DocumentDirectory;
import ai.mindconnect.filerepo.FileRepo;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Stores the installation's own skills under
 * {@code {base}/{namespace}/system/skills/{id}.json}.
 *
 * <p>{@link #save} checks the version a skill carries against the stored one
 * and stores it one higher, both under the file's write lock — two edits of
 * the same skill cannot both pass the check.
 */
public class FileSkillRepository implements SkillRepository {

    private static final Logger log = LoggerFactory.getLogger(FileSkillRepository.class);
    private static final String DIR = "system/skills";

    private final DocumentDirectory<SkillId, Skill> skillDirectory;

    public FileSkillRepository(Path agentStorageDir, ObjectMapper objectMapper, ScopeSupplier scope) {
        this.skillDirectory = DocumentDirectory.of(Skill.class)
                .path((SkillId id) -> DIR + "/" + id.value() + ".json")
                .build(() -> FileRepo.open(agentStorageDir, scope.namespace().value()), objectMapper);
        log.info("SkillRepository storage: {}", agentStorageDir.resolve("<namespace>").resolve(DIR));
    }

    @Override
    public List<Skill> findAll() {
        return skillDirectory.findAll(DIR).stream()
                .sorted(Comparator.comparing(Skill::name))
                .toList();
    }

    @Override
    public Optional<Skill> findById(SkillId id) {
        // A file whose content carries another id is not this skill.
        return skillDirectory.findById(id).filter(skill -> skill.id().equals(id));
    }

    @Override
    public Skill save(Skill skill) {
        Skill valid = skill.validatedAmong(findAll());
        return skillDirectory.compute(valid.id(), current -> valid.withVersion(Versions.next(
                current.map(Skill::version).orElse(null), valid.version(),
                "Skill", valid.id().value())));
    }

    @Override
    public void deleteById(SkillId id) {
        skillDirectory.deleteById(id);
    }
}
