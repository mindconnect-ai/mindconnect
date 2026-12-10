package ai.mindconnect.agent.registry.adapter.installer;

import ai.mindconnect.agent.registry.domain.ImportMode;
import ai.mindconnect.agent.registry.domain.ImportStatus;
import ai.mindconnect.agent.registry.domain.ImportedItem;
import ai.mindconnect.agent.registry.domain.RegistryEntry;
import ai.mindconnect.agent.registry.domain.RegistryItemType;
import ai.mindconnect.agent.registry.port.out.RegistryInstaller;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.format.AgentJson;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Optional;

/**
 * Installs an {@code agent} entry.
 *
 * <p>A new agent gets a fresh {@link AgentId}; a re-import keeps the local id
 * and version so that sessions, lists of sub-agents and tool bindings still
 * point at the same agent.
 *
 * <p>What the agent refers to is not checked: refusing the import would make
 * the two halves of a package impossible to install in any order.
 */
public class AgentDefinitionInstaller implements RegistryInstaller {

    private static final Logger log = LoggerFactory.getLogger(AgentDefinitionInstaller.class);

    private final AgentManagement agentManagement;
    private final AgentJson agentJson;
    private final ObjectMapper plain;

    public AgentDefinitionInstaller(AgentManagement agentManagement, JsonMapperFactory json) {
        this.agentManagement = agentManagement;
        this.plain = json.create();
        this.agentJson = new AgentJson(json.create()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS));
    }

    @Override
    public RegistryItemType type() {
        return RegistryItemType.AGENT;
    }

    @Override
    public boolean exists(String name) {
        return name != null && agentManagement.findAgentByName(name).isPresent();
    }

    /**
     * Agents running on that LLM config, calling or reviewing with that agent,
     * or naming that skill. An agent that loads every skill is not listed:
     * it loads whatever is here and misses nothing by name.
     */
    @Override
    public List<String> referencesTo(RegistryItemType type, String name) {
        if (name == null) {
            return List.of();
        }
        return agentManagement.getAgents().stream()
                .map(ManagedAgent::definition)
                .filter(agent -> switch (type) {
                    case LLM_CONFIG -> name.equals(agent.modelSettings().model());
                    case AGENT -> !name.equals(agent.name())
                            && (agent.subAgents().contains(name)
                                    || ResponseReviewPlugin.reviewersOf(agent).contains(name));
                    case SKILL -> agent.skills().map(picked -> picked.contains(name)).orElse(false);
                    default -> false;
                })
                .map(AgentDefinition::name)
                .toList();
    }

    @Override
    public ImportedItem remove(RegistryEntry entry) {
        Optional<ManagedAgent> existing = agentManagement.findAgentByName(entry.name());
        if (existing.isEmpty()) {
            return ImportedItem.skipped(entry, entry.name(), "no agent of this name is here");
        }
        agentManagement.delete(existing.get().id());
        log.info("Removed agent '{}' (registry entry '{}')", entry.name(), entry.id());
        return ImportedItem.removed(entry, entry.name());
    }

    @Override
    public ImportedItem install(RegistryEntry entry, String content, ImportMode mode) throws Exception {
        ManagedAgent incoming = agentJson.read(withName(content, entry.name()));
        String name = incoming.definition().name();
        Optional<ManagedAgent> existing = agentManagement.findAgentByName(name);

        if (existing.isPresent() && mode == ImportMode.SKIP_EXISTING) {
            return ImportedItem.skipped(entry, name, "an agent of this name is already here");
        }
        if (existing.isPresent()) {
            agentManagement.update(existing.get().id(), existing.get().version(), stored -> incoming);
        } else {
            // A new agent gets an id of this installation: the author's may be taken here.
            agentManagement.create(new ManagedAgent(null, incoming.definition(), incoming.group(), incoming.icon(),
                    incoming.welcomeMessage(), incoming.status(), Optional.empty(), Optional.empty(), 0));
        }
        log.info("Imported agent '{}' from registry entry '{}'", name, entry.id());

        return new ImportedItem(entry.id(), type(), name,
                existing.isPresent() ? ImportStatus.UPDATED : ImportStatus.IMPORTED, null);
    }

    /** The file's text, named after its registry entry when it names no agent itself. */
    private String withName(String content, String entryName) throws Exception {
        JsonNode agent = plain.readTree(content);
        if (!(agent instanceof ObjectNode fields)) {
            return content;
        }
        JsonNode holder = fields.has("definition") ? fields.get("definition") : fields;
        if (holder instanceof ObjectNode named && !(named.hasNonNull("name") && !named.get("name").asText().isBlank())) {
            named.put("name", entryName);
        }
        return plain.writeValueAsString(fields);
    }
}
