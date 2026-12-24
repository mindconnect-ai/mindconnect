package ai.mindconnect.shell.mindconnect;

import ai.mindconnect.agent.admin.namespace.NamespaceOnboarding;
import ai.mindconnect.agent.admin.ui.rest.web.NamespaceOnboardingFilter;
import ai.mindconnect.agent.security.UserRecorder;
import ai.mindconnect.agent.security.UserRecordingFilter;
import ai.mindconnect.shell.starter.ShellSecurityCustomizer;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

/**
 * What mindconnect needs of the shell's security beyond signing people in: every sign-in recorded with the
 * provider's identity and the browser's time zone, nobody past the door without a namespace, its pages framed
 * by its own origin only, and the two addresses that are asked for without a session.
 */
final class MindconnectShellSecurity implements ShellSecurityCustomizer {

    private static final String VIRTUAL_ENVIRONMENT_KEYS = "/.well-known/mc-virtual-env/jwks.json";

    private final UserRecorder recorder;
    private final NamespaceOnboarding onboarding;

    MindconnectShellSecurity(UserRecorder recorder, NamespaceOnboarding onboarding) {
        this.recorder = recorder;
        this.onboarding = onboarding;
    }

    @Override
    public void browser(HttpSecurity http) throws Exception {
        http.cors(Customizer.withDefaults())
                .headers(headers -> headers.frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(VIRTUAL_ENVIRONMENT_KEYS, NamespaceOnboardingFilter.NO_ACCESS).permitAll())
                .addFilterBefore(new UserRecordingFilter(recorder), AuthorizationFilter.class)
                .addFilterAfter(new NamespaceOnboardingFilter(onboarding), UserRecordingFilter.class);
    }

    @Override
    public void api(HttpSecurity http) throws Exception {
        http.cors(Customizer.withDefaults())
                .headers(headers -> headers.frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin));
    }
}
