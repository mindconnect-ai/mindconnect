package ai.mindconnect.agent.access.sql;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.jdbc.SqlCondition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AccessFilterSqlTest {

    @Test
    void each_filter_is_a_condition_on_the_columns_it_is_given() {
        assertThat(AccessFilterSql.of(AccessFilter.all(), "user_id", "id").sql()).isEqualTo("TRUE");
        assertThat(AccessFilterSql.of(AccessFilter.allImprecise(), "user_id", "id").sql()).isEqualTo("TRUE");
        assertThat(AccessFilterSql.of(AccessFilter.none(), "user_id", "id").sql()).isEqualTo("FALSE");

        SqlCondition owned = AccessFilterSql.of(AccessFilter.ownedBy(Set.of(UserId.of("bob"), UserId.of("ada"))),
                "user_id", "id");
        assertThat(owned.sql()).isEqualTo("user_id = ANY(?)");
        assertThat((String[]) owned.parameters().getFirst()).containsExactly("ada", "bob");

        SqlCondition either = AccessFilterSql.of(AccessFilter.anyOf(List.of(AccessFilter.ownedBy(UserId.of("ada")),
                AccessFilter.keys(Set.of("s9")))), "owner", "name");
        assertThat(either.sql()).isEqualTo("(owner = ANY(?) OR name = ANY(?))");
        assertThat((String[]) either.parameters().get(1)).containsExactly("s9");
    }

    @Test
    void keys_left_out_by_pattern_are_a_like_on_the_key_column() {
        SqlCondition except = AccessFilterSql.of(AccessFilter.except(AccessFilter.all(), Set.of("bank_*", "help%desk")),
                "NULL", "name");

        assertThat(except.sql()).isEqualTo("(TRUE AND NOT (name LIKE ANY(?)))");
        assertThat((String[]) except.parameters().getFirst()).containsExactly("bank\\_%", "help\\%desk");
    }
}
