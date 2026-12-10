package ai.mindconnect.agent.session.adapter.pg;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessFilterSupplier;
import ai.mindconnect.agent.access.sql.AccessFilterSql;
import ai.mindconnect.jdbc.SqlCondition;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSteering;
import ai.mindconnect.agent.session.domain.StoredSteering;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.jdbc.DocumentTable;
import ai.mindconnect.jdbc.Sql;

/**
 * {@link SessionRepository} on Postgres: one row of {@code mc_session} per
 * session, keyed by {@code (namespace, id)}. The session is the document;
 * beside it stand the columns a listing filters and sorts by — user, parent,
 * time of creation. Every statement matches the namespace of the current
 * call, and every list the sessions the current scope may read, in the query.
 */
public final class PgSessionRepository implements SessionRepository {

    private final DocumentTable<Session> sessions;
    /** A row of its own per session, so a turn that takes its steering messages locks that row and not the session's. */
    private final DocumentTable<StoredSteering> steering;
    private final ScopeSupplier scope;
    private final AccessFilterSupplier access;

    public PgSessionRepository(Sql sql, ScopeSupplier scope, AccessFilterSupplier access) {
        this.scope = scope;
        this.access = access;
        this.sessions = DocumentTable.of(Session.class)
                .table("mc_session")
                .partitionKey("namespace", "TEXT", session -> scope.namespace().value())
                .id("id", "TEXT", session -> session.id().value())
                .column("user_id", "TEXT", session -> session.userId() == null ? null : session.userId().value())
                .column("parent_id", "TEXT", session -> session.parentId().map(SessionId::value).orElse(null))
                .column("created_at", "TIMESTAMPTZ", Session::createdAt)
                .index("namespace", "user_id", "created_at")
                .index("namespace", "parent_id")
                .build(sql);
        this.steering = DocumentTable.of(StoredSteering.class)
                .table("mc_session_steering")
                .partitionKey("namespace", "TEXT", stored -> scope.namespace().value())
                .id("session_id", "TEXT", stored -> stored.sessionId().value())
                .build(sql);
    }

    /** Creates the tables and their indexes where they are missing. */
    public PgSessionRepository initSchema() {
        sessions.createSchema();
        steering.createSchema();
        return this;
    }

    @Override
    public Session insert(Session session) {
        if (!sessions.insert(session)) {
            throw new IllegalStateException("Session " + session.id().value() + " exists already");
        }
        return session;
    }

    @Override
    public Optional<Session> findById(SessionId id) {
        return sessions.findById(scope.namespace().value(), id.value());
    }

    /** Reads the row {@code FOR UPDATE} and writes the change in the same transaction. */
    @Override
    public Optional<Session> update(SessionId id, UnaryOperator<Session> change) {
        return sessions.update(scope.namespace().value(), id.value(), change);
    }

    @Override
    public List<Session> findByUser(UserId user) {
        SqlCondition readable = readable();
        return sessions.find("WHERE namespace = ? AND user_id = ? AND parent_id IS NULL AND " + readable.sql()
                + " ORDER BY created_at DESC, id", readable.parametersAfter(scope.namespace().value(), user.value()));
    }

    @Override
    public List<Session> findByParent(SessionId parent) {
        SqlCondition readable = readable();
        return sessions.find("WHERE namespace = ? AND parent_id = ? AND " + readable.sql()
                + " ORDER BY created_at, id", readable.parametersAfter(scope.namespace().value(), parent.value()));
    }

    @Override
    public List<Session> findAll() {
        SqlCondition readable = readable();
        return sessions.find("WHERE namespace = ? AND " + readable.sql() + " ORDER BY created_at, id",
                readable.parametersAfter(scope.namespace().value()));
    }

    /** The sessions the current scope may read, as a condition on the owner and the id. */
    private SqlCondition readable() {
        return AccessFilterSql.of(access.filterFor(AccessAction.READ, AccessResource.Session.class), "user_id", "id");
    }

    @Override
    public boolean deleteById(SessionId id) {
        // What waited for the session goes with it.
        steering.deleteById(scope.namespace().value(), id.value());
        return sessions.deleteById(scope.namespace().value(), id.value());
    }

    @Override
    public SessionSteering getSteering(SessionId id) {
        return steering.findById(scope.namespace().value(), id.value()).map(StoredSteering::steering)
                .orElseGet(() -> SessionSteering.none(id));
    }

    /** An existing row is read {@code FOR UPDATE} and written in the same transaction; a missing one is inserted. */
    @Override
    public SessionSteering updateSteering(SessionId id, UnaryOperator<SessionSteering> change) {
        return steering.compute(scope.namespace().value(), id.value(), kept -> StoredSteering.of(change.apply(
                kept.map(StoredSteering::steering).orElseGet(() -> SessionSteering.none(id))))).steering();
    }
}
