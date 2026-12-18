package ai.mindconnect.agent.migration.tool;

import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.migration.Migration;
import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.migration.keys.StoredDocuments.Kind;
import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The renamed tools and parameters under their new names wherever a namespace names them: the bindings with
 * their fixed and required parameters and the instructions of managed agents and of the agent copy each session
 * keeps, the tools a session's user approved or switched on, the tools of a stored skill, the tool call steps
 * with their arguments and the inline agents of a workflow, and the operator's tool settings with their
 * parameter texts.
 *
 * <p>Messages already in a session's history keep the name the tool was called by: they record what happened.
 * A tool that is renamed already is left as it is, so a run that broke off runs again without harm.
 */
public final class ToolNamesMigration implements Migration {

    /** The lists of tool names a session keeps in its metadata. */
    private static final String[] SESSION_LISTS = {"approvedTools", "activatedTools"};

    private final StoredDocuments documents;
    private final Supplier<Optional<ToolRepository>> settings;
    private final ObjectMapper json;

    /**
     * @param settings the operator's tool settings of the namespace, where the installation keeps any
     * @param json     reads and writes the arguments a workflow step keeps as JSON text
     */
    public ToolNamesMigration(StoredDocuments documents, Supplier<Optional<ToolRepository>> settings, ObjectMapper json) {
        this.documents = documents;
        this.settings = settings;
        this.json = json;
    }

    @Override
    public String id() {
        return "tools-and-parameters-renamed";
    }

    @Override
    public String version() {
        return "0.9.0";
    }

    @Override
    public String migrate() {
        int sessions = documents.rewrite(Kind.SESSION, ToolRenames.formerNames(), ToolNamesMigration::session);
        int agents = documents.rewrite(Kind.MANAGED_AGENT, ToolRenames.formerNames(), ToolNamesMigration::managedAgent);
        int skills = documents.rewrite(Kind.SKILL, ToolRenames.formerNames(), ToolNamesMigration::skill);
        int workflows = documents.rewrite(Kind.WORKFLOW, ToolRenames.formerNames(), this::workflow);
        int tools = settings.get().map(ToolNamesMigration::settings).orElse(0);
        return "Renamed tools and parameters in " + sessions + " session(s), " + agents + " managed agent(s), " + skills
                + " skill(s), " + workflows + " workflow(s) and the settings of " + tools + " tool(s)";
    }

    static boolean session(ObjectNode session) {
        boolean changed = ToolRenames.agent(session.get("agent"), "instructions");
        for (String list : SESSION_LISTS) {
            changed |= ToolRenames.names(session.path("metadata").get(list));
        }
        return changed;
    }

    static boolean managedAgent(ObjectNode agent) {
        return ToolRenames.agent(agent.get("definition"), "instructions");
    }

    static boolean skill(ObjectNode skill) {
        boolean changed = ToolRenames.names(skill.get("tools"));
        return ToolRenames.mentions(skill, "instructions") | changed;
    }

    /** Every tool call step and every inline agent, wherever it lies in the workflow. */
    private boolean workflow(JsonNode node) {
        boolean changed = false;
        if (node instanceof ObjectNode object) {
            if ("toolcall".equals(object.path("type").asText())) {
                changed = ToolRenames.renamed(object, "tool");
                String tool = object.path("tool").asText();
                changed |= ToolRenames.parameterValues(tool, object.get("argumentValues"));
                changed |= ToolRenames.parameterText(json, tool, object, "arguments");
            }
            changed |= ToolRenames.agent(object.get("agentSpec"), "systemPrompt");
        }
        for (JsonNode child : node) {
            changed |= workflow(child);
        }
        return changed;
    }

    /**
     * The settings of each renamed tool moved to its new name, where the new name has none yet, and the
     * descriptions of renamed parameters under their new names.
     */
    static int settings(ToolRepository repository) {
        int changed = 0;
        for (Map.Entry<String, ToolSettings> stored : repository.getAllSettings().entrySet()) {
            String former = stored.getKey();
            String name = ToolRenames.TOOLS.getOrDefault(former, former);
            ToolSettings was = stored.getValue();
            Map<String, String> descriptions = ToolRenames.parameterDescriptions(name, was.parameterDescriptions());
            if (name.equals(former) && descriptions.equals(was.parameterDescriptions())) continue;
            ToolSettings settings = new ToolSettings(was.enabled(), was.description(), descriptions, was.usersMayAdd());
            if (name.equals(former) || repository.getSettings(name).isEmpty()) {
                repository.save(name, settings);
            }
            if (!name.equals(former)) {
                repository.delete(former);
            }
            changed++;
        }
        return changed;
    }
}
