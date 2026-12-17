package ai.mindconnect.agent.registry.domain;

import java.util.Locale;

import ai.mindconnect.common.JsonByWireName;

/**
 * What a registry entry installs. The wire name is the hyphenated lower-case
 * form ({@code llm-config}), because a registry's index is written by hand.
 *
 * <p>{@link #SKILL} is a {@code SKILL.md} rather than a JSON file.
 * {@link #PACKAGE} installs nothing itself: its file is a manifest of other
 * entries.
 */
@JsonByWireName
public enum RegistryItemType {

    LLM_CONFIG("llm-config", "LLM config"),
    AGENT("agent", "Agent"),
    WORKFLOW("workflow", "Workflow"),
    SKILL("skill", "Skill"),
    PACKAGE("package", "Package");

    private final String wireName;
    private final String label;

    RegistryItemType(String wireName, String label) {
        this.wireName = wireName;
        this.label = label;
    }
    public String wireName() {
        return wireName;
    }

    /** For screens and reports. */
    public String label() {
        return label;
    }

    /**
     * Reads a type from an index. Tolerant about spelling — {@code llm-config},
     * {@code llm_config} and {@code LLM_CONFIG} all name the same thing, and an
     * index author should not have to guess which.
     *
     * @throws IllegalArgumentException when the text names no known type
     */
    public static RegistryItemType fromWire(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Registry entry has no type");
        }
        RegistryItemType type = fromWireOrNull(text);
        if (type == null) {
            throw new IllegalArgumentException("Unknown registry entry type '" + text + "'");
        }
        return type;
    }

    /**
     * {@link #fromWire} for a reader that can live with not knowing: the type,
     * or {@code null} when the text names none this version has — the way an
     * index written for a newer Mindconnect is read by an older one.
     */
    public static RegistryItemType fromWireOrNull(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String normalised = text.strip().toLowerCase(Locale.ROOT).replace('_', '-');
        for (RegistryItemType type : values()) {
            if (type.wireName.equals(normalised)) {
                return type;
            }
        }
        return null;
    }
}
