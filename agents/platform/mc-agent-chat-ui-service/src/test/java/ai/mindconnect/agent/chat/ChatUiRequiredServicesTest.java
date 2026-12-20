package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.chat.ui.ChatUi;
import ai.mindconnect.agent.chat.ui.ChatUiInput;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Chat UI start: a runtime that lacks services is refused once, with every one of them named. */
class ChatUiRequiredServicesTest {

    @Test
    void a_runtime_that_lacks_services_is_refused_with_all_of_them_in_one_message() {
        LocalManagementRuntime runtime = mock(LocalManagementRuntime.class);
        when(runtime.find(any())).thenReturn(Optional.empty());
        when(runtime.find(ToolRegistry.class)).thenReturn(Optional.of(mock(ToolRegistry.class)));

        assertThatThrownBy(() -> new ChatUi(new ChatUiInput(runtime, null, Set::of, List::of, null, null, null, null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The chat UI needs services no plugin provides: ObjectMapper, SessionAttachmentService,"
                        + " SessionManagement, AgentManagement");
    }
}
