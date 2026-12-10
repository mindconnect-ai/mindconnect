package ai.mindconnect.agent.session.adapter.file;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.port.out.SessionMessageRepository;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnMessageConverter;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.filerepo.FileRepo;
import ai.mindconnect.filerepo.RecordLog;

/**
 * Sessions' messages under {@code {base}/{namespace}/sessions/{sessionId}/messages/},
 * one file per message named by its place, id and turn —
 * {@code 0000000012_<messageId>@<turnId>.json}, a message without a turn
 * without the last part — beside the session's own file. A turn's messages are
 * found by their names; files named before the turn was part of the name are
 * renamed the first time the session's messages are opened. The record log keeps a removed place from being given again, also
 * after a restart, and writes one session's messages one at a time.
 *
 * <p>A message lies in its file in {@link TurnMessageConverter}'s JSON, the
 * form the REST history answers with: what is stored is what is shown.
 */
public final class FileSessionMessageRepository implements SessionMessageRepository {

    private static final String SESSIONS = "sessions";
    private static final String MESSAGES = "messages";

    /** One message as its file holds it. */
    record Entry(long sequence, Instant storedAt, Map<String, Object> message) { }

    private final RecordLog<SessionId, Entry> log;
    private final TurnMessageConverter converter = new TurnMessageConverter();
    private final Clock clock;

    public FileSessionMessageRepository(Path base, ObjectMapper json, ScopeSupplier scope, Clock clock) {
        this.clock = clock;
        this.log = RecordLog.of(Entry.class)
                .dir((SessionId id) -> SESSIONS + "/" + id.value() + "/" + MESSAGES)
                .key(Entry::sequence)
                .id(entry -> (String) entry.message().get("id"))
                .group(entry -> Optional.ofNullable((String) entry.message().get("turnId")))
                // The partition of the namespace the current call works in.
                .build(() -> FileRepo.open(base, scope.namespace().value()), json);
    }

    @Override
    public List<StoredMessage> findBySession(SessionId session) {
        return log.findAll(session).stream().map(this::stored).toList();
    }

    @Override
    public List<StoredMessage> findByTurn(SessionId session, TurnId turn) {
        return log.findAll(session, turn.value()).stream().map(this::stored).toList();
    }

    /** Each message is its own write: a crash in between keeps those before it. */
    @Override
    public List<StoredMessage> append(SessionId session, List<TurnMessage> messages) {
        List<StoredMessage> stored = new ArrayList<>();
        for (TurnMessage each : messages) {
            Entry entry = log.append(session,
                    place -> new Entry(place, clock.instant(), converter.toJson(each)));
            stored.add(stored(entry));
        }
        return stored;
    }

    @Override
    public void restore(SessionId session, List<StoredMessage> messages) {
        for (StoredMessage message : messages) {
            log.save(session, new Entry(message.sequence(), message.storedAt(), converter.toJson(message.message())));
        }
    }

    @Override
    public Optional<StoredMessage> update(SessionId session, String messageId, UnaryOperator<TurnMessage> change) {
        return log.update(session, messageId, entry -> new Entry(entry.sequence(), entry.storedAt(),
                        converter.toJson(change.apply(converter.fromJson(entry.message())))))
                .map(this::stored);
    }

    @Override
    public int deleteRange(SessionId session, long from, long to) {
        return log.deleteKeyRange(session, from, to);
    }

    @Override
    public void deleteBySession(SessionId session) {
        // The session is gone: its directory of messages goes with it, also the place it remembered.
        log.deleteDirectory(session);
    }

    private StoredMessage stored(Entry entry) {
        return new StoredMessage(converter.fromJson(entry.message()), entry.sequence(), entry.storedAt());
    }
}
