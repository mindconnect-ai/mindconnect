package ai.mindconnect.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Optional dependencies only in builder modules, starters and apps, and for build-time tools
 * (see {@link OptionalDependencyRule}): the places that take an adapter with foreign jars when the
 * program adds it, or that are the end of the line.
 */
class OptionalDependencyTest {

    /** No module of this area is an exception. */
    private static final Map<String, String> EXCEPTION = Map.of();

    @Test
    void optional_dependencies_only_in_a_builder_starter_or_app_and_the_exceptions_only_shrink() {
        OptionalDependencyRule rule = new OptionalDependencyRule(RepositoryRoot.find(), Set.of("conversation"));
        assertEquals(List.of(), rule.violations(EXCEPTION), "optional dependencies outside a builder, starter or app");
    }
}
