package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ui.common.ChatRuntime;
import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.chat.ui.component.ChatMessageField;
import ai.mindconnect.agent.chat.ui.component.InterruptionListComponent;
import ai.mindconnect.agent.chat.ui.component.WaitingMessagesComponent;
import ai.mindconnect.agent.chat.ui.stream.ChatSessionTreeWatcher;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamBusRegistry;
import ai.mindconnect.agent.chat.ui.turn.ChatConversationLoader;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiSection;

import java.util.List;

/** Chat UI: one chat's conversation with its open questions, waiting messages and connection badge. */
public final class ChatConversationContentLoader {

    public record ChatConversationContent(UiSection content, List<UiPage.ActiveStream> activeStreams) {
    }

    private final ChatRuntime runtime;
    private final ChatConversationLoader conversationLoader;
    private final ChatStreamBusRegistry streamBusRegistry;
    private final ChatSetup setup;

    public ChatConversationContentLoader(ChatRuntime runtime, ChatConversationLoader conversationLoader,
                                         ChatStreamBusRegistry streamBusRegistry, ChatSetup setup) {
        this.runtime = runtime;
        this.conversationLoader = conversationLoader;
        this.streamBusRegistry = streamBusRegistry;
        this.setup = setup;
    }

    public ChatConversationContent load(ManagedSession session, ManagedAgent agent) {
        SessionId chatId = session.id();
        ManagedSessionHandle chat = runtime.management().openExistingSession(chatId)
                .orElseThrow(() -> new IllegalStateException("There is no chat " + chatId.value()));
        List<Interruption> open = streamBusRegistry.watch(SessionOwnership.channelOf(chatId))
                .map(ChatSessionTreeWatcher::drawOpen).orElseGet(chat::getOpenInterruptions);
        var conversation = conversationLoader.load(chat, session, agent);
        conversation.composer().withMessageField(new ChatMessageField(setup.commandCatalog().offeredFor(chat)));
        var connectionBadge = setup.connectionChipComponent().badge(session.userId(), agent.definition().tools()
                .stream().map(ToolBinding::toolName).toList()).orElse(null);
        UiSection content = conversation.renderContent(InterruptionListComponent.render(chatId,
                        conversationLoader.interruptionCards(chatId, open)),
                WaitingMessagesComponent.render(chatId, chat.getWaitingMessages()), connectionBadge);
        return new ChatConversationContent(content, conversation.activeStreams());
    }
}
