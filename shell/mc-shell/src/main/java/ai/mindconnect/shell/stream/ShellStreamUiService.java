package ai.mindconnect.shell.stream;

import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;

/** The address every page of the shell opens its live stream at. */
@UiEndpoint(name = "ShellStream", value = ShellStream.STREAM_URL)
public class ShellStreamUiService {

    private final ShellStream stream;

    public ShellStreamUiService(ShellStream stream) {
        this.stream = stream;
    }

    @UiGet(stream = true)
    public UiResponse stream(@UiValue ShellViewer viewer) {
        return UiResponse.stream(ShellStream.CHANNEL_ID, "Live updates", null, page -> stream.attach(page, viewer));
    }
}
