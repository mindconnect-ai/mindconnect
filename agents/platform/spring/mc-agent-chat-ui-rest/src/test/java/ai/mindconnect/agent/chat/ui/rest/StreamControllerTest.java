package ai.mindconnect.agent.chat.ui.rest;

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
import ai.mindconnect.agent.chat.service.ActiveStreams;
import ai.mindconnect.agent.chat.service.SessionOwnership;
import ai.mindconnect.agent.chat.service.SessionStreams;
import ai.mindconnect.agent.chat.service.TurnWatch;

/** A page that cannot be brought to what is under way is let go of: nothing else would notice it is gone. */
class StreamControllerTest {

    private static final UserId ADA = UserId.of("ada");

    @Test
    void a_page_whose_attaching_fails_is_not_kept_on_the_stream() {
        SessionOwnership ownership = mock(SessionOwnership.class);
        when(ownership.ownedByChannel("chat", ADA)).thenReturn(Optional.of(mock(ManagedSession.class)));
        TurnWatch watch = mock(TurnWatch.class);
        doThrow(new IllegalStateException("The store hiccups")).when(watch).pageAttached(any());
        SessionStreams streams = new SessionStreams();
        streams.watchWith(channel -> watch);
        StreamController controller = new StreamController(mock(ActiveStreams.class), streams, ownership);

        assertThatThrownBy(() -> controller.resume("chat", 0, null, ADA)).hasMessage("The store hiccups");

        assertThat(streams.bus("chat").subscriberCount()).isZero();
    }
}
