package ai.mindconnect.agent.access.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;

class AccessFilterTest {

    private static final UserId ADA = UserId.of("ada");
    private static final UserId BOB = UserId.of("bob");

    @Test
    void each_filter_lets_through_what_it_says() {
        assertThat(AccessFilter.all().matches(null, "s1")).isTrue();
        assertThat(AccessFilter.none().matches(ADA, "s1")).isFalse();
        assertThat(AccessFilter.ownedBy(ADA).matches(ADA, "s1")).isTrue();
        assertThat(AccessFilter.ownedBy(ADA).matches(BOB, "s1")).isFalse();
        assertThat(AccessFilter.ownedBy(ADA).matches(null, "s1")).as("nobody's").isFalse();
        assertThat(AccessFilter.keys(Set.of("s1")).matches(BOB, "s1")).isTrue();
        assertThat(AccessFilter.keys(Set.of("s1")).matches(ADA, "s2")).isFalse();
    }

    @Test
    void any_of_gathers_owners_and_keys_drops_none_and_every_one_wins() {
        assertThat(AccessFilter.anyOf(List.of(AccessFilter.ownedBy(ADA), AccessFilter.none(), AccessFilter.ownedBy(BOB))))
                .isEqualTo(new AccessFilter.OwnedBy(Set.of(ADA, BOB)));
        AccessFilter both = AccessFilter.anyOf(List.of(AccessFilter.ownedBy(ADA), AccessFilter.keys(Set.of("s9"))));
        assertThat(both).isEqualTo(new AccessFilter.AnyOf(List.of(AccessFilter.ownedBy(ADA), AccessFilter.keys(Set.of("s9")))));
        assertThat(both.matches(BOB, "s9")).isTrue();
        assertThat(both.matches(BOB, "s1")).isFalse();
        assertThat(AccessFilter.anyOf(List.of(both, AccessFilter.ownedBy(BOB)))).as("flattened")
                .isEqualTo(new AccessFilter.AnyOf(List.of(new AccessFilter.OwnedBy(Set.of(ADA, BOB)),
                        AccessFilter.keys(Set.of("s9")))));
        assertThat(AccessFilter.anyOf(List.of())).isEqualTo(AccessFilter.none());
        assertThat(AccessFilter.anyOf(List.of(AccessFilter.ownedBy(ADA), AccessFilter.allImprecise())))
                .isEqualTo(AccessFilter.allImprecise());
        assertThat(AccessFilter.anyOf(List.of(AccessFilter.allImprecise(), AccessFilter.all())))
                .as("one that knows wins over one that does not").isEqualTo(AccessFilter.all());
    }

    @Test
    void no_owners_and_no_keys_are_none() {
        assertThat(AccessFilter.ownedBy(Set.of())).isEqualTo(AccessFilter.none());
        assertThat(AccessFilter.keys(Set.of())).isEqualTo(AccessFilter.none());
    }
}
