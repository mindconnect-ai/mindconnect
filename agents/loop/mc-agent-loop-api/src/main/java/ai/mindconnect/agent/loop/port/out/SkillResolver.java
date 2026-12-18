package ai.mindconnect.agent.loop.port.out;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.SkillDefinition;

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

    /** The skill of this name, whatever its case — a model types it; empty when there is none. */
    default Optional<SkillDefinition> resolve(String name) {
        return all().stream().filter(skill -> skill.name().equalsIgnoreCase(name)).findFirst();
    }

    /** A fixed set of skills, kept in memory. */
    static SkillResolver of(SkillDefinition... skillDefinitions) {
        List<SkillDefinition> fixed = List.of(skillDefinitions);
        return () -> fixed;
    }

    /**
     * Several resolvers as one. Two skills of the same name, whatever its case, are one skill, and
     * the resolver named first wins: put the more specific source first — a
     * project's own skill over the one an installation keeps.
     */
    static SkillResolver combined(SkillResolver... resolvers) {
        return combined(List.of(resolvers));
    }

    /** As {@link #combined(SkillResolver...)}, for resolvers gathered at run time. */
    static SkillResolver combined(List<SkillResolver> resolvers) {
        List<SkillResolver> fixed = List.copyOf(resolvers);
        return () -> {
            Map<String, SkillDefinition> byName = new LinkedHashMap<>();
            fixed.forEach(each -> each.all().forEach(
                    skill -> byName.putIfAbsent(skill.name().toLowerCase(Locale.ROOT), skill)));
            return new ArrayList<>(byName.values());
        };
    }
}
