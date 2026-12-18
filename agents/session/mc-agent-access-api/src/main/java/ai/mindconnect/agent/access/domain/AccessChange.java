package ai.mindconnect.agent.access.domain;

/**
 * A change to who may do what, as an {@code AccessAuditListener} is told it: who changed a namespace's
 * groups, the grants on one of its definitions or the definition itself, and to what.
 *
 * @param who    who made the change
 * @param what   the namespace whose group changed, or the definition that or whose grants did
 * @param change what changed, as an audit trail writes it down, such as {@code group support = [anna@acme.example]}
 */
public record AccessChange(AccessPrincipal who, AccessResource what, String change) {

    public static AccessChange of(AccessPrincipal who, AccessResource what, String change) {
        return new AccessChange(who, what, change);
    }
}
