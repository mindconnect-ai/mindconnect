package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.api.rest.auth.CurrentUserWebConfig;
import ai.mindconnect.agent.api.service.auth.CurrentUsers;
import ai.mindconnect.agent.chat.ui.dictation.DictationUiService;
import ai.mindconnect.agent.chat.ui.file.ChatFileUiService;
import ai.mindconnect.agent.chat.ui.session.ChatSessionUiService;
import ai.mindconnect.agent.chat.ui.session.ChatSettingsUiService;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamUiService;
import ai.mindconnect.agent.chat.ui.tool.ChatToolUiService;
import ai.mindconnect.agent.chat.ui.tool.SubAgentUiService;
import ai.mindconnect.agent.chat.ui.tool.ToolConnectionUiService;
import ai.mindconnect.agent.chat.ui.turn.RunningTurnUiService;
import ai.mindconnect.agent.chat.ui.turn.TurnUiService;
import ai.mindconnect.agent.chat.ui.workingdir.WorkingDirUiService;
import ai.mindconnect.ui.endpoint.UiValue;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.Optional;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The chat's controllers act for the caller the security layer established, and for nobody without one. */
class ChatCallerTest {

    private static final List<Class<?>> CONTROLLERS = List.of(ChatCancelController.class, StreamController.class,
            ChatFileContentController.class);
    private static final List<Class<?>> UI_SERVICES = List.of(ChatSessionUiService.class, ChatSettingsUiService.class,
            WorkingDirUiService.class, ChatToolUiService.class, SubAgentUiService.class, ToolConnectionUiService.class,
            ChatFileUiService.class, TurnUiService.class, RunningTurnUiService.class, DictationUiService.class,
            ChatStreamUiService.class);

    @Test
    void every_caller_parameter_is_the_current_user() {
        List<String> wrong = new ArrayList<>();
        for (Class<?> controller : CONTROLLERS) {
            for (Method method : controller.getDeclaredMethods()) {
                if (!isHandler(method)) continue;
                for (Parameter parameter : method.getParameters()) {
                    boolean caller = parameter.getType().equals(UserId.class);
                    boolean principal = parameter.getType().getName().startsWith("org.springframework.security");
                    if (principal || caller && !parameter.isAnnotationPresent(CurrentUser.class)) {
                        wrong.add(controller.getSimpleName() + "." + method.getName());
                    }
                }
            }
        }
        assertThat(wrong).isEmpty();
    }

    @Test
    void every_caller_parameter_of_a_ui_service_is_the_requests_caller() {
        List<String> wrong = new ArrayList<>();
        for (Class<?> service : UI_SERVICES) {
            for (Method method : service.getDeclaredMethods()) {
                if (!java.lang.reflect.Modifier.isPublic(method.getModifiers())) continue;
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
        CurrentUsers nobody = new CurrentUsers(Optional::empty, true, "dev");
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new StreamController(null, null))
                .setCustomArgumentResolvers(new CurrentUserWebConfig.Resolver(nobody))
                .build();

        mvc.perform(get("/chat/api/streams")).andExpect(status().isUnauthorized());
    }

    private static boolean isHandler(Method method) {
        return Stream.of(method.getAnnotations())
                .anyMatch(annotation -> annotation.annotationType().isAnnotationPresent(RequestMapping.class)
                        || annotation.annotationType().equals(RequestMapping.class));
    }
}
