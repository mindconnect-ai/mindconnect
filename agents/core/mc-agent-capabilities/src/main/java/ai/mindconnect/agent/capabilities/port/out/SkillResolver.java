package ai.mindconnect.agent.capabilities.port.out;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.capabilities.domain.SkillDefinition;

/**
 * Where skills come from: a list in code, a directory of {@code SKILL.md}
 * files, a store. Asked anew whenever the skills are listed or one is
 * loaded, so a skill written while the program runs is there from the next
 * model call on.
 */
@FunctionalInterface
public interface SkillResolver {

    /** Every skill there is, in the order they should be listed. */
    List<SkillDefinition> all();

    /** The skill of this name; empty when there is none. */
    default Optional<SkillDefinition> resolve(String name) {
        return all().stream().filter(skill -> skill.name().equals(name)).findFirst();
    }

    /** A fixed set of skills, kept in memory. */
    static SkillResolver of(SkillDefinition... skillDefinition) {
        List<SkillDefinition> fixed = List.of(skillDefinition);
        return () -> fixed;
    }

    /**
     * Several resolvers as one. Two skills of the same name are one skill, and
     * the resolver named first wins: put the more specific source first — a
     * project's own skill over the one an installation keeps.
     */
    static SkillResolver firstOf(List<SkillResolver> skillResolver) {
        List<SkillResolver> fixed = List.copyOf(skillResolver);
        return () -> {
            Map<String, SkillDefinition> byName = new LinkedHashMap<>();
            fixed.forEach(each -> each.all().forEach(skill -> byName.putIfAbsent(skill.name(), skill)));
            return new ArrayList<>(byName.values());
        };
    }
}
