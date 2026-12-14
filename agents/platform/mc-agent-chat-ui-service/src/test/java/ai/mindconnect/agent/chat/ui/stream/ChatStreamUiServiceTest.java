package ai.mindconnect.agent.chat.ui.stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.endpoint.UiResponse;

/** A page that cannot be brought to what is under way is let go of: nothing else would notice it is gone. */
class ChatStreamUiServiceTest {

    private static final UserId ADA = UserId.of("ada");

    @Test
    void a_page_whose_attaching_fails_is_not_kept_on_the_stream() {
        SessionOwnership ownership = mock(SessionOwnership.class);
        when(ownership.findForWritingByChannel("chat", ADA)).thenReturn(Optional.of(mock(ManagedSession.class)));
        ChatSessionTreeWatcher watch = mock(ChatSessionTreeWatcher.class);
        doThrow(new IllegalStateException("The store hiccups")).when(watch).pageAttached(any());
        ChatStreamBusRegistry streams = new ChatStreamBusRegistry();
        streams.watchWith(channel -> watch);
        ChatStreamUiService service = new ChatStreamUiService(mock(RunningTurnStreamRegistry.class), streams, ownership);
        var stream = (UiResponse.Stream) service.resume("chat", 0, ADA);

        assertThatThrownBy(() -> stream.open().accept(new RecordingSink())).hasMessage("The store hiccups");

        assertThat(streams.bus("chat").subscriberCount()).isZero();
    }
}
