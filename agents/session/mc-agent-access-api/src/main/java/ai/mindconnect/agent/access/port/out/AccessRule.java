package ai.mindconnect.agent.access.port.out;

import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.domain.AccessPrincipal;

/**
 * One line of who may do what, contributed by a plugin. The default policy asks the rules in their order
 * ({@code Ordered}: the lower first; the installation's own stand last) and the first that does not
 * abstain decides; where none decides, the answer is no. A rule decides from what it is given — the
 * principal's groups, the resource's owner — and looks nothing up, but for the namespace's own record
 * where that is what it stands for, as the grants of the namespace's definitions.
 *
 * <p>A rule {@linkplain #concerns() concerns} some kinds of resource, by default every kind; on the others
 * it abstains and is not asked, neither for a decision nor for a list's filter. A rule about one kind is
 * written with {@link #on}.
 */
@FunctionalInterface
public interface AccessRule {

    /** Every kind of resource there is. */
    @SuppressWarnings("unchecked")
    Set<Class<? extends AccessResource>> EVERY_KIND = Set.of((Class<? extends AccessResource>[])
            AccessResource.class.getPermittedSubclasses());

    AccessVote vote(AccessPrincipal who, AccessAction action, AccessResource what);

    /**
     * The kinds of resource the rule has a say on, by default every kind. On another kind it abstains, and
     * the policy does not ask it: a rule about tools leaves the lists of sessions filtered in the store.
     */
    default Set<Class<? extends AccessResource>> concerns() {
        return EVERY_KIND;
    }

    /** Whether the rule has a say on resources of {@code type}. */
    default boolean concerns(Class<? extends AccessResource> type) {
        return concerns().contains(type);
    }

    /**
     * A rule on resources of {@code type} alone: {@code vote} decides on them, every other kind it does not
     * concern. It narrows no list of its kind — that list is checked one by one — and none of another.
     */
    static <T extends AccessResource> AccessRule on(Class<T> type, TypedVote<T> vote) {
        return new AccessRule() {
            @Override
            public AccessVote vote(AccessPrincipal who, AccessAction action, AccessResource what) {
                return type.isInstance(what) ? vote.vote(who, action, type.cast(what)) : AccessVote.ABSTAIN;
            }

            @Override
            public Set<Class<? extends AccessResource>> concerns() {
                return Set.of(type);
            }
        };
    }

    /** A vote on a resource of one kind, for {@link #on}. */
    @FunctionalInterface
    interface TypedVote<T extends AccessResource> {
        AccessVote vote(AccessPrincipal who, AccessAction action, T what);
    }

    /**
     * Which resources of {@code type} this rule lets {@code who} {@code action}, as a filter a store can
     * query by: at least every one it votes {@link AccessVote#ALLOW} for — more costs speed, never access,
     * since each one is still checked. Empty, as by default, where the rule cannot say: then the store loads
     * them all and the check of each decides. A rule that only refuses or abstains for {@code who} says
     * {@link AccessFilter#none()}.
     */
    default Optional<AccessFilter> narrow(AccessPrincipal who, AccessAction action, Class<? extends AccessResource> type) {
        return Optional.empty();
    }

    /**
     * The keys of resources of {@code type} this rule refuses {@code who} {@code action}, as names or
     * patterns where {@code *} stands for any run of characters: a store leaves them out of its lists
     * whatever the other rules let through, so a rule that says any stands before every rule that could
     * allow one of them. Empty, as by default, where it refuses none or cannot say.
     */
    default Set<String> refuses(AccessPrincipal who, AccessAction action, Class<? extends AccessResource> type) {
        return Set.of();
    }
}
