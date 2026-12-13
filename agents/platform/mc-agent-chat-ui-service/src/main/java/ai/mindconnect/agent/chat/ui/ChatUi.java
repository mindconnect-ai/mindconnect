package ai.mindconnect.agent.chat.ui;

import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.chat.ui.common.ChatRuntime;
import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.chat.ui.common.ChatToolCatalog;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamBusRegistry;
import ai.mindconnect.agent.chat.ui.turn.ChatStreamPublisher;
import ai.mindconnect.agent.management.directory.WorkingDirBrowser;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.ConnectionChipComponent;
import ai.mindconnect.agent.ui.shared.UiServiceFactory;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.ui.endpoint.UiEndpointBinding;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

/**
 * Chat UI of one host: builds the chat's parts once from what the host hands in and the runtime provides, starts
 * drawing the chats pages listen to, hands out the chat's UI services and stops its streams when closed.
 */
public final class ChatUi implements AutoCloseable {

    private static final String CHAT_UI = ChatUi.class.getPackageName();

    private final UiServiceFactory factory;

    public ChatUi(ChatUiInput input) {
        ManagementRuntime runtime = input.runtime();
        ChatRuntime chatRuntime = ChatRuntime.of(runtime);
        WorkingDirPolicy workingDirPolicy = runtime.find(WorkingDirPolicy.class).orElseGet(WorkingDirPolicy::unrestricted);
        ToolRegistry toolRegistry = runtime.get(ToolRegistry.class);
        Map<Class<?>, Object> values = new HashMap<>(input.hostServices());
        values.put(ChatRuntime.class, chatRuntime);
        values.put(SessionManagement.class, chatRuntime.sessionManagement());
        values.put(AgentManagement.class, chatRuntime.agentManagement());
        values.put(TurnService.class, chatRuntime.turnService());
        values.put(ObjectMapper.class, runtime.get(ObjectMapper.class));
        values.put(FileStore.class, runtime.get(FileStore.class));
        values.put(ToolRegistry.class, toolRegistry);
        values.put(WorkingDirBrowser.class,
                runtime.find(WorkingDirBrowser.class).orElseGet(() -> new WorkingDirBrowser(workingDirPolicy)));
        values.put(SessionDirectoryPolicy.class,
                runtime.find(SessionDirectoryPolicy.class).orElseGet(SessionDirectoryPolicy::unrestricted));
        runtime.find(AccessGuard.class).ifPresent(guard -> values.put(AccessGuard.class, guard));
        runtime.find(LlmTranscriptionGateway.class).ifPresent(speech -> values.put(LlmTranscriptionGateway.class, speech));
        values.put(ChatSetup.class, new ChatSetup(input.llmConfigService(), input.environment(), input.voicePath(),
                workingDirPolicy, input.chatHost(), new ConnectionChipComponent(toolRegistry, input.chatConnectionSource()),
                new ChatToolCatalog(toolRegistry, input.offeredPluginTools())));
        this.factory = UiServiceFactory.of(List.of(CHAT_UI), values);
        uiServiceTypes().forEach(factory::get);
        factory.get(ChatStreamPublisher.class).watchSessions();
    }

    public static List<Class<?>> uiServiceTypes() {
        return ServiceLoader.load(UiEndpointBinding.class, ChatUi.class.getClassLoader()).stream()
                .<Class<?>>map(binding -> binding.get().type())
                .filter(type -> type.getPackageName().startsWith(CHAT_UI + "."))
                .toList();
    }

    public <T> T get(Class<T> type) {
        return factory.get(type);
    }

    @Override
    public void close() {
        factory.get(ChatStreamBusRegistry.class).close();
    }
}
