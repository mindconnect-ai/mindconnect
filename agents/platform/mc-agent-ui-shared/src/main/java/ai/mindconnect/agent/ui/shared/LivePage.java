package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.ui.model.UiPatch;

/**
 * One open page as a participant of its live stream reaches it: a patch for the page, or a value on a channel a script
 * reads. A participant that cannot tell the page what changed ends the page's stream: the browser connects again.
 */
public interface LivePage {

    void patch(UiPatch patch);

    void send(String channel, Object value);

    void end(RuntimeException failure);
}
