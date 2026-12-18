package ai.mindconnect.agent.management.skill.domain;

import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.TestOnly;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import ai.mindconnect.agent.loop.domain.FrontMatter;
import ai.mindconnect.agent.loop.domain.SkillDefinition;

/**
 * A stored skill: a {@link SkillDefinition} plus what the admin UI keeps (id,
 * group, enabled, source, times, version).
 *
 * @param description  when to reach for it, in one line; this is what the
 *                     model decides on, so it says WHEN, not what
 * @param group        a rubric for the list and a filter for a tool, like a
 *                     tool's group, never a permission
 * @param tools        the tools the instructions expect — named to the model
 *                     when the skill is loaded, never granted: a skill cannot
 *                     widen what its agent may do
 * @param directory    the skill's own directory, for one read off disk, so
 *                     the model can open files beside the {@code SKILL.md};
 *                     {@code null} for a stored skill
 * @param version      the stored version this was read with, for optimistic
 *                     locking
 */
public record Skill(
        SkillId id,
        String name,
        String description,
        String group,
        String instructions,
        List<String> tools,
        boolean enabled,
        SkillSource source,
        String directory,
        Instant createdAt,
        Instant updatedAt,
        Long version
) {

    /** What a name may look like: the model types it, so it stays plain. */
    public static final Pattern NAME = SkillDefinition.NAME;

    /** Past this the instructions are a manual, not a skill, and are cut on load. */
    public static final int MAX_INSTRUCTION_CHARS = SkillDefinition.MAX_INSTRUCTION_CHARS;

    /** The group of a skill nobody filed. */
    public static final String GENERAL = "general";

    public Skill {
        name = normalisedName(name);
        description = description == null ? "" : description.strip();
        group = normalisedGroup(group);
        instructions = instructions == null ? "" : instructions.strip();
        tools = tools == null ? List.of() : List.copyOf(tools);
        source = source == null ? SkillSource.MANAGED : source;
    }

    /**
     * Trimmed and folded to lower case — the name is machine-readable, and
     * {@code Weekly-Report} typed into the admin form has to reach the same
     * skill as the {@code weekly-report} a model types.
     */
    private static String normalisedName(String value) {
        return value == null ? null : value.strip().toLowerCase(Locale.ROOT);
    }

    /** Lower case, {@link #GENERAL} when blank — a rubric is typed by people and models alike. */
    private static String normalisedGroup(String value) {
        return value == null || value.isBlank() ? GENERAL : value.strip().toLowerCase(Locale.ROOT);
    }

    /** A new skill, as created in the admin UI, in the general group. */
    public static Skill create(String name, String description, String instructions, List<String> tools) {
        return create(name, null, description, instructions, tools);
    }

    /** A new skill in {@code group}. */
    public static Skill create(String name, String group, String description, String instructions, List<String> tools) {
        Instant now = Instant.now();
        return new Skill(SkillId.random(), name, description, group, instructions, tools, true,
                SkillSource.MANAGED, null, now, now, null);
    }

    /** Whether {@link #name} is one a model can name and a file system can hold. */
    public boolean hasValidName() {
        return name != null && NAME.matcher(name).matches();
    }

    /**
     * Refuses a skill whose name no model could type ({@link DomainException} INVALID), or that another of the
     * {@code stored} skills has whatever its case (NAME_TAKEN): the runtime finds skills by name ignoring case,
     * so a second one would never be reached. Every stored skill counts, and the refusal names none of them.
     * Returns it unchanged otherwise.
     *
     * @param stored every skill of the store it is saved into, as the store holds them
     */
    public Skill validatedAmong(List<Skill> stored) {
        if (name == null || name.isEmpty()) {
            throw DomainException.invalid("A skill needs a name");
        }
        if (!hasValidName()) {
            throw DomainException.invalid("'" + name + "' cannot be used as a name here: use lower-case "
                    + "letters, digits and dashes, starting with a letter or digit, at most 64 characters.");
        }
        if (stored.stream().anyMatch(other -> other.name().equalsIgnoreCase(name) && !other.id().equals(id))) {
            throw DomainException.nameTaken("Skill", name);
        }
        return this;
    }

    /** This skill as read with, or to be saved against, {@code version}. */
    public Skill withVersion(Long version) {
        return new Skill(id, name, description, group, instructions, tools, enabled, source, directory,
                createdAt, updatedAt, version);
    }

    public Skill withGroup(String group) {
        return new Skill(id, name, description, group, instructions, tools, enabled, source, directory,
                createdAt, updatedAt, version);
    }

    /** The same skill marked as coming from {@code source}, out of {@code directory}. */
    public Skill from(SkillSource source, String directory) {
        return new Skill(id, name, description, group, instructions, tools, enabled, source, directory,
                createdAt, updatedAt, version);
    }

    /** Everything the admin form can change, with {@code updatedAt} moved on. */
    public Skill withFields(String name, String description, String instructions,
                            List<String> tools, boolean enabled) {
        return new Skill(id, name, description, group, instructions, tools, enabled, source, directory,
                createdAt, Instant.now(), version);
    }

    /** The skill as an agent loads it, in a session or in a bare loop. */
    public SkillDefinition definition() {
        return new SkillDefinition(name, description, instructions, tools, directory, null);
    }

    /** The line the system prompt carries for this skill. */
    @TestOnly
    public String promptLine() {
        return "- " + name + (description.isBlank() ? "" : ": " + description);
    }

    /**
     * The instructions as the {@code skill} tool hands them over, cut at
     * {@link #MAX_INSTRUCTION_CHARS} — cut rather than refused, because the
     * opening of a long skill is still worth more than an error.
     */
    @TestOnly
    public String loadedInstructions() {
        if (instructions.length() <= MAX_INSTRUCTION_CHARS) return instructions;
        return instructions.substring(0, MAX_INSTRUCTION_CHARS)
                + "\n\n[…] These instructions are longer than " + MAX_INSTRUCTION_CHARS
                + " characters and were cut here.";
    }

    /**
     * The skill as a {@code SKILL.md}: front matter, then the instructions.
     * What {@link #fromMarkdown} reads back, and what the admin UI offers for
     * download so a skill can be moved into a repository.
     */
    public String toMarkdown() {
        StringBuilder out = new StringBuilder("---\n");
        out.append("name: ").append(name).append('\n');
        if (!GENERAL.equals(group)) out.append("group: ").append(group).append('\n');
        if (!description.isBlank()) out.append("description: ").append(description).append('\n');
        if (!tools.isEmpty()) out.append("tools: ").append(String.join(", ", tools)).append('\n');
        return out.append("---\n\n").append(instructions).append('\n').toString();
    }

    /**
     * One {@code SKILL.md}. {@code fallbackName} is the name of the
     * directory (or file) it was found in, used when the front matter names
     * none. {@code null} when there are no instructions to hand over — an
     * empty file is not a skill — or when the name is one no model could
     * type, which the caller reports: a skill nobody can name is a file the
     * author expected to work.
     */
    public static Skill fromMarkdown(String fallbackName, String content,
                                     SkillSource source, String directory) {
        return SkillDefinition.fromMarkdown(fallbackName, content, directory)
                .map(skill -> of(skill, FrontMatter.parse(content).get("group", null), source))
                .orElse(null);
    }

    /**
     * A skill read where it lies, as the admin UI lists it beside the stored
     * ones: identified by its own name, since a random id would be a different
     * one after every restart and the admin UI links to it by id.
     */
    public static Skill of(SkillDefinition skill, String group, SkillSource source) {
        return new Skill(SkillId.of(skill.name()), skill.name(), skill.description(), group, skill.instructions(),
                skill.tools(), true, source, skill.directory(), null, null, null);
    }
}
