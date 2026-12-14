package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.chat.ui.dictation.DictationUiService;
import ai.mindconnect.agent.chat.ui.file.ChatFileUiService;
import ai.mindconnect.agent.chat.ui.session.ChatSessionUiService;
import ai.mindconnect.agent.chat.ui.session.ChatSettingsUiService;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamBinding;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamUiService;
import ai.mindconnect.agent.chat.ui.tool.ChatToolUiService;
import ai.mindconnect.agent.chat.ui.tool.SubAgentUiService;
import ai.mindconnect.agent.chat.ui.tool.ToolConnectionUiService;
import ai.mindconnect.agent.chat.ui.turn.RunningTurnUiService;
import ai.mindconnect.agent.chat.ui.turn.TurnUiService;
import ai.mindconnect.agent.chat.ui.directory.ChatDirectoryUiService;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.endpoint.spring.UiEndpointRouterFunction;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The chat's UI services act for the caller the security layer established, and for nobody without one. */
class ChatCallerTest {

    private static final List<Class<?>> UI_SERVICES = List.of(ChatSessionUiService.class, ChatSettingsUiService.class,
            ChatDirectoryUiService.class, ChatToolUiService.class, SubAgentUiService.class, ToolConnectionUiService.class,
            ChatFileUiService.class, TurnUiService.class, RunningTurnUiService.class, DictationUiService.class,
            ChatStreamUiService.class);

    private static final List<Class<? extends java.lang.annotation.Annotation>> ENDPOINT_VERBS = List.of(
            ai.mindconnect.ui.endpoint.UiGet.class, ai.mindconnect.ui.endpoint.UiPost.class,
            ai.mindconnect.ui.endpoint.UiPut.class, ai.mindconnect.ui.endpoint.UiDelete.class);

    @Test
    void every_caller_parameter_of_an_endpoint_of_a_ui_service_is_the_requests_caller() {
        List<String> wrong = new ArrayList<>();
        for (Class<?> service : UI_SERVICES) {
            for (Method method : service.getDeclaredMethods()) {
                if (!java.lang.reflect.Modifier.isPublic(method.getModifiers())) continue;
                // Only a method with a verb is reachable by a request; the others are called by the host's own code.
                if (ENDPOINT_VERBS.stream().noneMatch(method::isAnnotationPresent)) continue;
                for (Parameter parameter : method.getParameters()) {
                    if (parameter.getType().equals(UserId.class) && !parameter.isAnnotationPresent(UiValue.class)) {
                        wrong.add(service.getSimpleName() + "." + method.getName());
                    }
                }
            }
        }
        assertThat(wrong).isEmpty();
    }

    @Test
    void a_request_without_a_caller_is_answered_with_401() throws Exception {
        ScopeSupplier nobody = () -> Scope.of(Namespace.DEFAULT);
        var router = new UiRouter().add(ChatStreamBinding.bind(new ChatStreamUiService(null, null, null)));
        MockMvc mvc = MockMvcBuilders.routerFunctions(UiEndpointRouterFunction.of(router,
                List.of(new ChatUiEndpointConfig().chatCallerOfTheRequest(nobody)))).build();

        mvc.perform(get("/chat/streams")).andExpect(status().isUnauthorized());
    }
}
