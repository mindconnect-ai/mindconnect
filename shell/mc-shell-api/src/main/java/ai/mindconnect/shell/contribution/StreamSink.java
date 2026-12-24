package ai.mindconnect.shell.contribution;

import ai.mindconnect.ui.model.UiPatch;

/** One open page as a stream source sees it: it can change the page or hand its scripts an event, not end the stream. */
public interface StreamSink {

    void patch(UiPatch patch);

    void event(String name, Object data);
}
