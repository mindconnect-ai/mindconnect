package ai.mindconnect.agent.admin.setup;

import ai.mindconnect.agent.api.service.connection.UserSetup;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import ai.mindconnect.user.port.in.NotificationService;

/** Admin UI setup: registers UserSetupInterceptor in front of the requests this app handles. */
@Configuration(proxyBeanMethods = false)
public class UserSetupConfig implements WebMvcConfigurer {

    private final UserSetup setup;

    public UserSetupConfig(UserSetup setup) {
        this.setup = setup;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new UserSetupInterceptor(setup));
    }
}
