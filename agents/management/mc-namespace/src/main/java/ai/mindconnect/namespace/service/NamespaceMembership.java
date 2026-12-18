package ai.mindconnect.namespace.service;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.domain.Actor;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.domain.NamespaceRole;

import java.util.Objects;

/** Who is listed in a namespace: inviting, promoting, demoting, removing and leaving. */
final class NamespaceMembership {

    private final NamespaceRecords records;

    NamespaceMembership(NamespaceRecords records) {
        this.records = records;
    }

    NamespaceDefinition invite(Namespace id, UserId inviter, Email entry, NamespaceRole role) {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(role, "role");
        return records.changeAsAdmin(id, inviter, "invite into", ns -> ns.with(entry, role));
    }

    NamespaceDefinition promote(Namespace id, UserId actor, Email entry) {
        Objects.requireNonNull(entry, "entry");
        return records.changeAsAdmin(id, actor, "promote in", ns -> ns.withAdmin(entry));
    }

    NamespaceDefinition demote(Namespace id, UserId actor, Email entry) {
        Objects.requireNonNull(entry, "entry");
        return records.changeAsAdmin(id, actor, "demote in", ns -> ns.demote(entry));
    }

    NamespaceDefinition removeMember(Namespace id, UserId actor, Email entry) {
        Objects.requireNonNull(entry, "entry");
        synchronized (records.lockFor(id)) {
            NamespaceDefinition ns = records.memberOnly(id, actor, "change");
            Actor who = records.actor(actor);
            if (!ns.isAdmin(who) && !who.matches(entry)) {
                throw new IllegalArgumentException("Only an admin of '" + id.value() + "' removes other members");
            }
            return saveIfChanged(ns, ns.without(entry));
        }
    }

    NamespaceDefinition leave(Namespace id, UserId actor) {
        synchronized (records.lockFor(id)) {
            NamespaceDefinition ns = records.memberOnly(id, actor, "leave");
            Email mine = ns.entryOf(records.actor(actor)).orElseThrow(
                    () -> new IllegalArgumentException("'" + actor.value() + "' is not a member of '" + id + "'"));
            return saveIfChanged(ns, ns.without(mine));
        }
    }

    private NamespaceDefinition saveIfChanged(NamespaceDefinition ns, NamespaceDefinition updated) {
        if (updated != ns) records.repository().save(updated);
        return updated;
    }
}
