package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.api.rest.auth.CurrentUserResolver;
import ai.mindconnect.agent.api.rest.auth.CurrentUserWebConfig;
import ai.mindconnect.agent.api.rest.auth.CurrentUsers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The chat's controllers act for the caller the security layer established, and for nobody without one. */
class ChatCallerTest {

    private static final List<Class<?>> CONTROLLERS = List.of(ChatUiController.class, ChatVoiceUiController.class,
            StreamController.class, ToolResultDownloadController.class, ChatFilesUiController.class);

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
    void a_request_without_a_caller_is_answered_with_401() throws Exception {
        var beans = new StaticListableBeanFactory();
        CurrentUsers nobody = new CurrentUsers(beans.getBeanProvider(CurrentUserResolver.class), true, "dev");
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new StreamController(null, null, null))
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
