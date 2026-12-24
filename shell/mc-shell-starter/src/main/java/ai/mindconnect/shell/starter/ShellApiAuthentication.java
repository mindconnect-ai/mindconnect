package ai.mindconnect.shell.starter;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;

/**
 * How a request to a REST API proves who sends it. The shell's own way is a personal API token; a host whose
 * applications take more than that, access tokens of the provider for one, puts its own bean here.
 */
@FunctionalInterface
public interface ShellApiAuthentication {

    void apply(HttpSecurity http) throws Exception;
}
