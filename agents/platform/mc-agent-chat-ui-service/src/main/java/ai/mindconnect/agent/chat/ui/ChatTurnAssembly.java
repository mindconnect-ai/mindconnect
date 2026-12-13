package ai.mindconnect.agent.chat.ui;

import ai.mindconnect.agent.chat.ui.common.ChatRuntime;
import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamBusRegistry;
import ai.mindconnect.agent.chat.ui.stream.RunningTurnStreamRegistry;
import ai.mindconnect.agent.chat.ui.turn.ChatConversationLoader;
import ai.mindconnect.agent.chat.ui.turn.ChatStreamPublisher;
import ai.mindconnect.agent.chat.ui.turn.ChatTurnControl;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Chat UI: the parts around turns and streams, each built once — the streams, the conversation, the drawing and the turn control. */
record ChatTurnAssembly(ChatStreamBusRegistry streamBusRegistry, RunningTurnStreamRegistry runningTurnStreamRegistry,
                        ChatConversationLoader conversationLoader, ChatStreamPublisher streamPublisher,
                        ChatTurnControl turnControl) {

    static ChatTurnAssembly of(ChatUiInput input, ChatRuntime chatRuntime, ObjectMapper objectMapper, ChatSetup setup) {
        ChatStreamBusRegistry streamBusRegistry = new ChatStreamBusRegistry();
        RunningTurnStreamRegistry runningTurnStreamRegistry = new RunningTurnStreamRegistry();
        ChatConversationLoader conversationLoader = new ChatConversationLoader(chatRuntime, objectMapper,
                runningTurnStreamRegistry, streamBusRegistry, input.sessionFileService(), setup);
        ChatStreamPublisher streamPublisher = new ChatStreamPublisher(chatRuntime, runningTurnStreamRegistry,
                streamBusRegistry, input.sessionTurnService(), conversationLoader, objectMapper);
        ChatTurnControl turnControl = new ChatTurnControl(chatRuntime.sessionManagement(), input.sessionTurnService(),
                streamBusRegistry, conversationLoader, streamPublisher);
        return new ChatTurnAssembly(streamBusRegistry, runningTurnStreamRegistry, conversationLoader, streamPublisher,
                turnControl);
    }
}
