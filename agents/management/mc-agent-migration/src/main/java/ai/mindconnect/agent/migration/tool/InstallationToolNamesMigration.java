package ai.mindconnect.agent.migration.tool;

import java.util.Map;

import ai.mindconnect.agent.migration.Migration;
import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.migration.keys.StoredDocuments.Kind;
import ai.mindconnect.agent.migration.namespace.NamespaceDocuments;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The renamed tools and parameters under their new names where the installation names them, beside every
 * namespace: the tools users keep in their own account with their fixed parameters, and the grants of a
 * namespace on one tool. A grant on a pattern, such as {@code *_document}, is left as it was written.
 */
public final class InstallationToolNamesMigration implements Migration {

    private final StoredDocuments documents;
    private final NamespaceDocuments namespaces;

    public InstallationToolNamesMigration(StoredDocuments documents, NamespaceDocuments namespaces) {
        this.documents = documents;
        this.namespaces = namespaces;
    }

    @Override
    public String id() {
        return "tools-and-parameters-renamed-installation";
    }

    @Override
    public String version() {
        return "0.9.0";
    }

    @Override
    public boolean installationWide() {
        return true;
    }

    @Override
    public String migrate() {
        int tools = documents.rewrite(Kind.USER_TOOL, ToolRenames.formerNames(), InstallationToolNamesMigration::userTool);
        int granted = 0;
        for (Map.Entry<String, ObjectNode> namespace : namespaces.all().entrySet()) {
            if (grants(namespace.getValue())) {
                namespaces.replace(namespace.getKey(), namespace.getValue());
                granted++;
            }
        }
        return "Renamed tools and parameters in " + tools + " user tool(s) and the grants of " + granted + " namespace(s)";
    }

    static boolean userTool(ObjectNode tool) {
        boolean changed = ToolRenames.renamed(tool, "toolName");
        changed |= ToolRenames.parameterValues(tool.path("toolName").asText(), tool.get("params"));
        return ToolRenames.keys(tool.get("members")) | changed;
    }

    static boolean grants(ObjectNode namespace) {
        boolean changed = false;
        for (JsonNode grant : namespace.path("grants")) {
            if (grant instanceof ObjectNode object && "TOOL".equals(object.path("kind").asText())) {
                changed |= ToolRenames.renamed(object, "name");
            }
        }
        return changed;
    }
}
