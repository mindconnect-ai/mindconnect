package ai.mindconnect.agent.host.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.plugin.setting.SettingSource;

/** Sign-in and the dev user as a host's settings say them. */
class SignInOffAccessTest {

    @Test
    void sign_in_is_off_and_the_dev_user_is_mc_user_unless_set() {
        SettingSource unset = key -> Optional.empty();

        assertThat(SignInOffAccess.signInRequired(unset)).isFalse();
        assertThat(SignInOffAccess.devUser(unset)).isEqualTo("mc_user");
    }

    @Test
    void the_settings_turn_sign_in_on_and_name_the_dev_user() {
        Map<String, String> set = Map.of("auth.enabled", "true", "auth.dev-user", "ada");
        SettingSource settings = key -> Optional.ofNullable(set.get(key));

        assertThat(SignInOffAccess.signInRequired(settings)).isTrue();
        assertThat(SignInOffAccess.devUser(settings)).isEqualTo("ada");
    }
}
