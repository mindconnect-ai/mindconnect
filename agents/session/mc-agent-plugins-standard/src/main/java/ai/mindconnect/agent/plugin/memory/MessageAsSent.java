package ai.mindconnect.agent.plugin.memory;

import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Session;

/**
 * How a plugin hands a stored message to the model, when that is not as
 * it was said, so that {@link MemoryInspection} shows what the model reads
 * without a model call being made. Applied in their order ({@code Ordered}, else as
 * installed), as the plugins' model-call hooks change the request.
 */
@FunctionalInterface
public interface MessageAsSent {

    /** The message as the model reads it; the message itself when this plugin adds nothing to it. */
    TurnMessage of(TurnMessage message, Session session);
}
