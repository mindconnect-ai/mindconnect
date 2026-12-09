package ai.mindconnect.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * A variable for one thing has a singular name (see {@link PluralNameRule}); the ones of today that
 * cannot change without changing an API are listed in {@code archunit_store/plural-names.txt}, and
 * the list only shrinks.
 */
class PluralNameTest {

    @Test
    void a_variable_for_one_thing_has_a_singular_name_and_the_frozen_list_only_shrinks() {
        PluralNameRule rule = new PluralNameRule(RepositoryRoot.find(), Set.of("conversation"));
        assertEquals(List.of(), rule.violations(Path.of("archunit_store/plural-names.txt")),
                "plural names for one thing");
    }
}
