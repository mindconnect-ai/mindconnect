package ai.mindconnect.jdbc;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class SqlConditionTest {

    @Test
    void a_column_in_values_is_one_array_parameter_in_sorted_order() {
        SqlCondition in = SqlCondition.in("user_id", Set.of("bob", "ada"));

        assertThat(in.sql()).isEqualTo("user_id = ANY(?)");
        assertThat(in.parameters()).hasSize(1);
        assertThat((String[]) in.parameters().getFirst()).containsExactly("ada", "bob");
    }

    @Test
    void patterns_left_out_are_a_like_with_what_like_reads_as_a_wildcard_escaped() {
        SqlCondition notLike = SqlCondition.notLike("name", Set.of("bank_*", "help%desk", "a\\b"));

        assertThat(notLike.sql()).isEqualTo("NOT (name LIKE ANY(?))");
        assertThat((String[]) notLike.parameters().getFirst()).containsExactly("a\\\\b", "bank\\_%", "help\\%desk");
    }

    @Test
    void or_joins_the_conditions_and_their_parameters_in_order() {
        SqlCondition either = SqlCondition.or(List.of(SqlCondition.in("owner", Set.of("ada")),
                SqlCondition.in("name", Set.of("s9"))));

        assertThat(either.sql()).isEqualTo("(owner = ANY(?) OR name = ANY(?))");
        assertThat((String[]) either.parameters().get(0)).containsExactly("ada");
        assertThat((String[]) either.parameters().get(1)).containsExactly("s9");
        assertThat(SqlCondition.or(List.of())).isEqualTo(SqlCondition.FALSE);
        assertThat(SqlCondition.or(List.of(SqlCondition.TRUE))).isEqualTo(SqlCondition.TRUE);
    }

    @Test
    void and_keeps_both_parts_in_parentheses() {
        SqlCondition both = SqlCondition.TRUE.and(SqlCondition.notLike("name", Set.of("x*")));

        assertThat(both.sql()).isEqualTo("(TRUE AND NOT (name LIKE ANY(?)))");
        assertThat(both.parameters()).hasSize(1);
    }

    @Test
    void the_conditions_parameters_follow_those_of_the_statement_before_it() {
        Object[] all = SqlCondition.in("user_id", Set.of("ada")).parametersAfter("acme", "s1");

        assertThat(all).hasSize(3);
        assertThat(all[0]).isEqualTo("acme");
        assertThat(all[1]).isEqualTo("s1");
        assertThat((String[]) all[2]).containsExactly("ada");
    }
}
