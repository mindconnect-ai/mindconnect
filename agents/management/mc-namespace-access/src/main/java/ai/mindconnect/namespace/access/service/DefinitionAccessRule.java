package ai.mindconnect.namespace.access.service;

import java.util.Optional;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.out.AccessRule;

/**
 * What the namespace shares — agents, tools, MCP servers, stores, skills, LLM configs, workflows, the
 * namespace itself: every user of the namespace sees and uses it, its managers shape it. The exceptions: every user also writes into a
 * knowledge base, an MCP server that runs on the host is registered by the installation's admins alone,
 * and a store with an owner answers to that user alone, admins included, as a chat's upload store does.
 */
final class DefinitionAccessRule implements AccessRule {

    @Override
    public AccessVote vote(AccessPrincipal who, AccessAction action, AccessResource what) {
        return switch (what) {
            case AccessResource.Session ignored -> AccessVote.ABSTAIN;
            case AccessResource.VectorStore store -> store(who, action, store);
            case AccessResource.McpServer server when action == AccessAction.MANAGE && server.runsOnHost() ->
                    who.inGroup(AccessPrincipal.INSTALLATION_ADMIN) ? AccessVote.ALLOW : AccessVote.ABSTAIN;
            case AccessResource.Agent agent when who.is(agent.owner()) -> AccessVote.ALLOW;
            case AccessResource.Namespace namespace when !who.namespace().value().equals(namespace.id()) ->
                    AccessVote.ABSTAIN;
            default -> shared(who, action);
        };
    }

    /**
     * Agents: every one to read and use, every one to a manager, else none but the principal's own — agents
     * name their owner, the filter does not see it. Sessions are not this rule's; the other kinds it cannot
     * say.
     */
    @Override
    public Optional<AccessFilter> narrow(AccessPrincipal who, AccessAction action, Class<? extends AccessResource> type) {
        if (type == AccessResource.Session.class) {
            return Optional.of(AccessFilter.none());
        }
        if (type != AccessResource.Agent.class) {
            return Optional.empty();
        }
        boolean every = shared(who, action) == AccessVote.ALLOW;
        return Optional.of(every ? AccessFilter.all()
                : who.userIfAny().map(AccessFilter::ownedBy).orElseGet(AccessFilter::none));
    }

    private static AccessVote store(AccessPrincipal who, AccessAction action, AccessResource.VectorStore store) {
        if (store.owner() != null) {
            return who.is(store.owner()) ? AccessVote.ALLOW : AccessVote.DENY;
        }
        // A chat's store without an owner answers to its chat, which only the caller can tell.
        if (store.scope() == AccessResource.VectorStore.Scope.SESSION) {
            return AccessVote.ABSTAIN;
        }
        // A knowledge base takes what every user's agent adds to it; creating and deleting it is the managers'.
        return action == AccessAction.WRITE ? AccessVote.ALLOW : shared(who, action);
    }

    private static AccessVote shared(AccessPrincipal who, AccessAction action) {
        return switch (action) {
            case READ, USE -> AccessVote.ALLOW;
            case WRITE, DELETE, MANAGE -> who.managesNamespace() ? AccessVote.ALLOW : AccessVote.ABSTAIN;
        };
    }
}
