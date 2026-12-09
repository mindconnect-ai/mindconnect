package ai.mindconnect.agent.session.port.in;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.session.domain.Session;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

public class SessionHandle implements AutoCloseable{

    private SessionService sessionService;
    private TurnService turnService;
    private Session session;
    private final List<Subscription> subscriptions = new CopyOnWriteArrayList<>();

    public SessionHandle(SessionService sessionService, TurnService turnService, Session session) {
        this.sessionService = sessionService;
        this.turnService = turnService;
        this.session = session;
    }

    public String ask(String question, Function<Interruption, InterruptionAnswer> answerer) {
        return this.turnService.ask(this.session.id(), question, answerer);
    }

    public <T> T ask(String question, Class<T> responseType, Function<Interruption, InterruptionAnswer> answerer) {
        return this.turnService.ask(this.session.id(), question, responseType, answerer);
    }

    public void listen(SessionListener sessionListener) {
        this.subscriptions.add(this.sessionService.listen(this.session.id(), sessionListener));
    }

    @Override
    public void close() throws Exception {
        this.subscriptions.forEach(Subscription::close);
        this.subscriptions.clear();
    }

    public SessionId getSessionId() {
        return session.id();
    }

    public Session getSession() {
        return session;
    }
}
