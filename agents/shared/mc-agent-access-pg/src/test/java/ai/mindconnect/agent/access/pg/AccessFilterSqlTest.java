package ai.mindconnect.agent.access.pg;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessFilter;

class AccessFilterSqlTest {

    @Test
    void each_filter_is_a_condition_on_the_columns_it_is_given() {
        assertThat(AccessFilterSql.of(AccessFilter.all(), "user_id", "id").condition()).isEqualTo("TRUE");
        assertThat(AccessFilterSql.of(AccessFilter.allImprecise(), "user_id", "id").condition()).isEqualTo("TRUE");
        assertThat(AccessFilterSql.of(AccessFilter.none(), "user_id", "id").condition()).isEqualTo("FALSE");

        AccessFilterSql owned = AccessFilterSql.of(AccessFilter.ownedBy(Set.of(UserId.of("bob"), UserId.of("ada"))),
                "user_id", "id");
        assertThat(owned.condition()).isEqualTo("user_id = ANY(?)");
        assertThat(owned.parameters()).hasSize(1);
        assertThat((String[]) owned.parameters().getFirst()).containsExactly("ada", "bob");

        AccessFilterSql either = AccessFilterSql.of(AccessFilter.anyOf(List.of(AccessFilter.ownedBy(UserId.of("ada")),
                AccessFilter.keys(Set.of("s9")))), "owner", "name");
        assertThat(either.condition()).isEqualTo("(owner = ANY(?) OR name = ANY(?))");
        assertThat(either.parameters()).hasSize(2);
        assertThat((String[]) either.parameters().get(1)).containsExactly("s9");
    }

    @Test
    void the_conditions_parameters_follow_those_of_the_query_before_it() {
        AccessFilterSql owned = AccessFilterSql.of(AccessFilter.ownedBy(UserId.of("ada")), "user_id", "id");

        Object[] all = owned.appendedTo("acme", "s1");

        assertThat(all).hasSize(3);
        assertThat(all[0]).isEqualTo("acme");
        assertThat(all[1]).isEqualTo("s1");
        assertThat((String[]) all[2]).containsExactly("ada");
    }

    @Test
    void keys_left_out_by_pattern_are_a_like_with_what_like_reads_as_a_wildcard_escaped() {
        AccessFilterSql except = AccessFilterSql.of(AccessFilter.except(AccessFilter.all(), Set.of("bank_*", "help%desk")),
                "NULL", "name");

        assertThat(except.condition()).isEqualTo("(TRUE AND NOT (name LIKE ANY(?)))");
        assertThat((String[]) except.parameters().getFirst()).containsExactly("bank\\_%", "help\\%desk");
    }
}
