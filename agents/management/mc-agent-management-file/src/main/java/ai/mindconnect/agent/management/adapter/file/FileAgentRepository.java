package ai.mindconnect.agent.management.adapter.file;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessFilterSupplier;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.filerepo.DocumentDirectory;
import ai.mindconnect.filerepo.FileRepo;
import ai.mindconnect.filerepo.FileRepoException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Agents under {@code {base}/{namespace}/managed-agents/{agentId}.json}, one
 * file each: an agent can be read, copied and put under version control as
 * a file. Updates of one agent take turns (see {@code mc-file-repo}).
 */
public final class FileAgentRepository implements AgentRepository {

    private static final Logger log = LoggerFactory.getLogger(FileAgentRepository.class);
    private static final String AGENTS = "managed-agents";
    private static final String SUFFIX = ".json";

    private final Path base;
    private final ScopeSupplier scope;
    private final DocumentDirectory<AgentId, ManagedAgent> agentDirectory;
    private final AccessFilterSupplier access;

    public FileAgentRepository(Path base, ObjectMapper json, ScopeSupplier scope, AccessFilterSupplier access) {
        this.base = base;
        this.scope = scope;
        this.access = access;
        this.agentDirectory = DocumentDirectory.of(ManagedAgent.class)
                .path((AgentId id) -> AGENTS + "/" + id.value() + ".json")
                // The partition of the namespace the current call works in.
                .build(() -> FileRepo.open(base, scope.namespace().value()), json);
    }

    @Override
    public ManagedAgent insert(ManagedAgent agent) {
        if (!agentDirectory.insert(agent.id(), agent)) {
            throw new IllegalStateException("Agent " + agent.id().value() + " exists already");
        }
        return agent;
    }

    @Override
    public Optional<ManagedAgent> findById(AgentId id) {
        return agentDirectory.findById(id);
    }

    /**
     * Every agent of the namespace the current scope may read; a file that is no agent any more is logged
     * and left out, the rest still listed.
     */
    @Override
    public Optional<ManagedAgent> findByName(String name) {
        return stored().stream().filter(agent -> agent.definition().name().equals(name)).findFirst();
    }

    @Override
    public List<ManagedAgent> findAll() {
        AccessFilter readable = access.filterFor(AccessAction.READ, AccessResource.Agent.class);
        // An agent names no owner; its name is its key.
        return stored().stream().filter(agent -> readable.matches(null, agent.definition().name())).toList();
    }

    private List<ManagedAgent> stored() {
        List<ManagedAgent> found = new ArrayList<>();
        for (AgentId id : storedIds()) {
            try {
                agentDirectory.findById(id).ifPresent(found::add);
            } catch (FileRepoException e) {
                log.warn("Agent {} cannot be read and is left out: {}", id.value(), e.getMessage());
            }
        }
        return found;
    }

    private List<AgentId> storedIds() {
        try (var files = Files.list(base.resolve(scope.namespace().value()).resolve(AGENTS))) {
            return files.map(file -> file.getFileName().toString())
                    .filter(name -> name.endsWith(SUFFIX) && !name.startsWith("."))
                    .sorted()
                    .map(name -> AgentId.of(name.substring(0, name.length() - SUFFIX.length())))
                    .toList();
        } catch (NoSuchFileException e) {
            return List.of();
        } catch (IOException e) {
            throw new FileRepoException("Cannot list the agents", e);
        }
    }

    @Override
    public Optional<ManagedAgent> update(AgentId id, UnaryOperator<ManagedAgent> change) {
        return agentDirectory.update(id, change);
    }

    @Override
    public boolean deleteById(AgentId id) {
        return agentDirectory.deleteById(id);
    }
}
