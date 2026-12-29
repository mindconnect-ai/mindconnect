package ai.mindconnect.namespace.domain;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Who may act on a definition of the namespace: an agent, a tool, an MCP server, a vector store, a skill, an
 * LLM config or a workflow, by its name (a workflow's id) or by a pattern of names. A definition no grant covers is open to every member of the
 * namespace; one a grant covers is for the principals the grant names, and the namespace's managers.
 *
 * @param kind   what kind of definition
 * @param name   the definition's name, or a pattern where {@code *} stands for any run of characters, such
 *               as {@code bank_*}
 * @param grantees {@code group:<name>} for a group of the namespace, {@code user:<email>} for one person
 * @param action what they may do: {@link AccessAction#USE}, which reading comes with
 */
public record AccessGrant(Kind kind, String name, Set<String> grantees, AccessAction action) {

    /** The prefix of a group of the namespace among {@link #grantees}, as group providers name groups. */
    public static final String GROUP = "group:";

    /** The prefix of one person among {@link #grantees}, by e-mail address. */
    public static final String USER = "user:";

    /** The kinds of definition a grant can name. */
    public enum Kind {
        AGENT, TOOL, MCP_SERVER, VECTOR_STORE, SKILL, LLM_CONFIG, WORKFLOW;

        /** The kind of {@code type}; empty for sessions and namespaces, which are no definitions. */
        public static Optional<Kind> of(Class<? extends AccessResource> type) {
            if (type == AccessResource.Agent.class) return Optional.of(AGENT);
            if (type == AccessResource.Tool.class) return Optional.of(TOOL);
            if (type == AccessResource.McpServer.class) return Optional.of(MCP_SERVER);
            if (type == AccessResource.VectorStore.class) return Optional.of(VECTOR_STORE);
            if (type == AccessResource.Skill.class) return Optional.of(SKILL);
            if (type == AccessResource.LlmConfig.class) return Optional.of(LLM_CONFIG);
            if (type == AccessResource.Workflow.class) return Optional.of(WORKFLOW);
            return Optional.empty();
        }
    }

    public AccessGrant {
        Objects.requireNonNull(kind, "A grant needs a kind");
        if (name == null || name.isBlank()) throw new IllegalArgumentException("A grant needs a name");
        name = name.strip();
        Set<String> entries = new LinkedHashSet<>();
        for (String entry : grantees == null ? Set.<String>of() : grantees) {
            entries.add(entry(entry));
        }
        grantees = Set.copyOf(entries);
        action = action == null ? AccessAction.USE : action;
    }

    /** {@code grantees} may use the definitions of {@code kind} that {@code name} names. */
    public static AccessGrant of(Kind kind, String name, Set<String> grantees) {
        return new AccessGrant(kind, name, grantees, AccessAction.USE);
    }

    public AccessGrant withName(String name) {
        return new AccessGrant(kind, name, grantees, action);
    }

    public AccessGrant withGrantees(Set<String> grantees) {
        return new AccessGrant(kind, name, grantees, action);
    }

    public AccessGrant withAction(AccessAction action) {
        return new AccessGrant(kind, name, grantees, action);
    }

    /** The grant of {@code grantees} on {@code what}'s name: the definition, or a pattern where its name has {@code *}. */
    public static AccessGrant on(AccessResource what, Set<String> grantees, AccessAction action) {
        Kind kind = Kind.of(what.getClass()).orElseThrow(() -> new IllegalArgumentException(
                what.getClass().getSimpleName() + " is no definition a grant can name"));
        return new AccessGrant(kind, nameOf(what), grantees, action);
    }

    /** The name a grant knows {@code what} by; null for a session, a namespace or an MCP export, which no grant names. */
    public static String nameOf(AccessResource what) {
        return switch (what) {
            case AccessResource.Agent agent -> agent.name();
            case AccessResource.Tool tool -> tool.name();
            case AccessResource.McpServer server -> server.name();
            case AccessResource.VectorStore store -> store.name();
            case AccessResource.Skill skill -> skill.name();
            case AccessResource.LlmConfig config -> config.name();
            case AccessResource.Workflow workflow -> workflow.id();
            case AccessResource.Session ignored -> null;
            case AccessResource.Namespace ignored -> null;
            case AccessResource.McpExport ignored -> null;
        };
    }

    /** {@code group:<group>}, as {@link #grantees} names a group. */
    public static String group(String group) {
        return GROUP + group.strip();
    }

    /** {@code user:<email>}, as {@link #grantees} names one person. */
    public static String user(Email email) {
        return USER + email.value();
    }

    /** The resource of {@code type} and {@code resourceName}, and the grant's name names it. */
    public boolean covers(Kind type, String resourceName) {
        return kind == type && resourceName != null && named(resourceName);
    }

    /** Whether {@link #name} names {@code resourceName}: equal, or matched where {@code *} stands for any run. */
    private boolean named(String resourceName) {
        if (name.indexOf('*') < 0) {
            return name.equals(resourceName);
        }
        StringBuilder regex = new StringBuilder();
        for (String part : name.split("\\*", -1)) {
            if (!regex.isEmpty()) regex.append(".*");
            regex.append(Pattern.quote(part));
        }
        return resourceName.matches(regex.toString());
    }

    /** An entry of {@link #grantees}, a group's name as the namespace keeps it or a person's address. */
    private static String entry(String raw) {
        String value = raw == null ? "" : raw.strip();
        if (value.startsWith(GROUP) && value.length() > GROUP.length()) {
            return GROUP + value.substring(GROUP.length()).strip();
        }
        if (value.startsWith(USER) && value.length() > USER.length()) {
            return user(Email.of(value.substring(USER.length())));
        }
        throw new IllegalArgumentException("'" + value + "' names nobody: use group:<name> or user:<email>");
    }
}
