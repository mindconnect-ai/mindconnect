package ai.mindconnect.namespace.access.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.out.AccessRule;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;

/**
 * The grants a namespace's managers set on its definitions ({@link AccessGrant}): a definition no grant
 * covers is the default rules' to answer, as for every member; one a grant covers is for the groups and
 * people the grant names — they may use and read it, the default rules answer the rest — and refused to
 * everybody else, in lists too. The namespace's managers, the installation's admins and the system are
 * left to the default rules, and so is a store that belongs to a user, as a chat's upload store does.
 *
 * <p>The namespace's record is read once per principal: for every tool of one offer, for every check of one
 * binding a scoped filter keeps its principal for.
 */
public final class GrantAccessRule implements AccessRule {

    private final Supplier<Optional<NamespaceService>> namespaceService;
    private final ThreadLocal<Read> last = new ThreadLocal<>();

    public GrantAccessRule(Supplier<Optional<NamespaceService>> namespaceService) {
        this.namespaceService = namespaceService;
    }

    @Override
    public Set<Class<? extends AccessResource>> concerns() {
        return Set.of(AccessResource.Agent.class, AccessResource.Tool.class, AccessResource.McpServer.class,
                AccessResource.VectorStore.class, AccessResource.Skill.class);
    }

    @Override
    public AccessVote vote(AccessPrincipal who, AccessAction action, AccessResource what) {
        if (leftToDefaults(who) || what.ownerIfAny().isPresent() || chatStore(what)) {
            return AccessVote.ABSTAIN;
        }
        Optional<AccessGrant.Kind> kind = AccessGrant.Kind.of(what.getClass());
        Optional<Read> read = read(who);
        if (kind.isEmpty() || read.isEmpty()) {
            return AccessVote.ABSTAIN;
        }
        List<AccessGrant> grants = read.get().definition().grantsOn(kind.get(), AccessGrant.nameOf(what));
        if (grants.isEmpty()) {
            return AccessVote.ABSTAIN;
        }
        List<AccessGrant> theirs = grants.stream().filter(grant -> read.get().names(grant)).toList();
        if (theirs.isEmpty()) {
            return AccessVote.DENY;
        }
        return theirs.stream().anyMatch(grant -> lets(grant, action)) ? AccessVote.ALLOW : AccessVote.ABSTAIN;
    }

    /**
     * The definitions of {@code type} a grant covers and none names {@code who} in: by name or pattern, left
     * out of the lists whatever the default rules would let through.
     */
    @Override
    public Set<String> refuses(AccessPrincipal who, AccessAction action, Class<? extends AccessResource> type) {
        Optional<AccessGrant.Kind> kind = AccessGrant.Kind.of(type);
        Optional<Read> read = leftToDefaults(who) ? Optional.empty() : read(who);
        if (kind.isEmpty() || read.isEmpty()) {
            return Set.of();
        }
        Set<String> granted = new LinkedHashSet<>();
        Set<String> covered = new LinkedHashSet<>();
        for (AccessGrant grant : read.get().definition().grants()) {
            if (grant.kind() == kind.get()) {
                covered.add(grant.name());
                if (read.get().names(grant)) granted.add(grant.name());
            }
        }
        covered.removeAll(granted);
        // A pattern refused may cover a name granted on its own: such a name stays to be checked one by one.
        return covered.stream().filter(pattern -> granted.stream().noneMatch(name ->
                AccessFilter.Except.named(pattern, name)))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static boolean leftToDefaults(AccessPrincipal who) {
        return who.isSystem() || who.managesNamespace();
    }

    private static boolean chatStore(AccessResource what) {
        return what instanceof AccessResource.VectorStore store && store.scope() == AccessResource.VectorStore.Scope.SESSION;
    }

    /** A grant to use lets its principals read too. */
    private static boolean lets(AccessGrant grant, AccessAction action) {
        return grant.action() == action || (grant.action() == AccessAction.USE && action == AccessAction.READ);
    }

    /** The principal's namespace record and what the principal is there, read once for the same principal. */
    private Optional<Read> read(AccessPrincipal who) {
        Read kept = last.get();
        if (kept != null && kept.who() == who) {
            return Optional.of(kept);
        }
        Optional<NamespaceService> service = namespaceService.get();
        Optional<Read> read = service.flatMap(found -> found.findNamespace(who.namespace())
                .map(definition -> new Read(who, definition, who.userIfAny()
                        .map(user -> found.actor(user).address().map(AccessGrant::user).orElse(null)).orElse(null))));
        read.ifPresentOrElse(last::set, last::remove);
        return read;
    }

    /** @param entry the principal as a grant names one person, {@code user:<email>}; null without an address */
    private record Read(AccessPrincipal who, NamespaceDefinition definition, String entry) {

        boolean names(AccessGrant grant) {
            return (entry != null && grant.grantees().contains(entry))
                    || grant.grantees().stream().anyMatch(who::inGroup);
        }
    }
}
