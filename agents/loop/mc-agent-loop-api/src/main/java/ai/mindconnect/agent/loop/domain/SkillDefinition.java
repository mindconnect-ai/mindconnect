package ai.mindconnect.agent.loop.domain;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A skill: a piece of know-how an agent loads when it needs it, instead of
 * carrying it in its instructions from the first token on. Only the name and
 * the description stand in the instructions, a line each, so the model can
 * tell whether a skill is worth having; the instructions arrive when it loads
 * the skill. Ten skills therefore cost ten lines until one is used.
 *
 * <p>The same value for a bare loop and for a session: where a skill is kept
 * — a list in code, a directory of {@code SKILL.md} files, a store — is the
 * business of a {@code SkillResolver}.
 *
 * @param name         how the model names it when it loads it — lower case,
 *                     digits and dashes
 * @param description  when to reach for it, in one line; this is what the
 *                     model decides on, so it says WHEN, not what
 * @param instructions the body, handed over whole on load
 * @param tools        the tools the instructions expect, if any — named,
 *                     never granted: a skill cannot widen what its agent may do
 * @param directory    the skill's own directory when it was read off disk, so
 *                     the model can open the files beside its {@code SKILL.md};
 *                     {@code null} otherwise
 * @param origin       where it was found, as a person says it ({@code this project},
 *                     {@code the user's home}), so whoever watches can tell without reading
 *                     paths; {@code null} where its source says nothing
 */
public record SkillDefinition(String name, String description, String instructions, List<String> tools,
                              String directory, String origin) {

    /** What a name may look like: the model types it, so it stays plain. */
    public static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9-]{0,63}");

    /** Past this the instructions are a manual, not a skill, and are cut on load. */
    public static final int MAX_INSTRUCTION_CHARS = 50_000;

    public SkillDefinition {
        description = description == null ? "" : description.strip();
        instructions = instructions == null ? "" : instructions.strip();
        tools = tools == null ? List.of() : List.copyOf(tools);
    }

    /** A skill written in code, with nothing on disk beside it. */
    public static SkillDefinition of(String name, String description, String instructions) {
        return new SkillDefinition(name, description, instructions, List.of(), null, null);
    }

    /**
     * One {@code SKILL.md}: front matter with {@code name}, {@code description}
     * and {@code tools} (or {@code allowed-tools}, as other tools write it),
     * the instructions as the body. {@code fallbackName} is
     * the name of the directory or file it was found in, used when the front
     * matter names none. Empty when there are no instructions — an empty file
     * is not a skill — or when the name is one no model could type.
     */
    public static Optional<SkillDefinition> fromMarkdown(String fallbackName, String content, String directory) {
        FrontMatter.Parsed parsed = FrontMatter.parse(content);
        String instructions = parsed.body().strip();
        String name = parsed.get("name", fallbackName);
        if (name == null || name.isBlank()) name = fallbackName;
        if (instructions.isEmpty() || name == null) return Optional.empty();
        String normalised = name.strip().toLowerCase(Locale.ROOT);
        if (!NAME.matcher(normalised).matches()) return Optional.empty();
        List<String> tools = parsed.list("tools") != null ? parsed.list("tools") : parsed.list("allowed-tools");
        return Optional.of(new SkillDefinition(normalised, parsed.get("description", ""), instructions,
                tools == null ? List.of() : tools, directory, null));
    }

    /** The same skill, found at {@code origin}. */
    public SkillDefinition withOrigin(String origin) {
        return new SkillDefinition(name, description, instructions, tools, directory, origin);
    }

    /** The line the instructions carry for this skill. */
    public String promptLine() {
        return "- " + name + (description.isBlank() ? "" : ": " + description);
    }

    /**
     * What the model is handed when it loads the skill: the instructions, cut
     * at {@link #MAX_INSTRUCTION_CHARS} — cut rather than refused, because the
     * opening of a long skill is still worth more than an error — then the
     * tools they expect and the directory their files are in.
     */
    public String loadedInstructions() {
        StringBuilder text = new StringBuilder(instructions.length() <= MAX_INSTRUCTION_CHARS ? instructions
                : instructions.substring(0, MAX_INSTRUCTION_CHARS) + "\n\n[…] These instructions are longer than "
                        + MAX_INSTRUCTION_CHARS + " characters and were cut here.");
        if (!tools.isEmpty()) {
            text.append("\n\nThis skill works with these tools: ").append(String.join(", ", tools)).append('.');
        }
        if (directory != null) {
            text.append("\n\nThe files this skill refers to are in ").append(directory).append('.');
        }
        return text.toString();
    }
}
