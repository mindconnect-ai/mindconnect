package ai.mindconnect.agent.starter.file;

import ai.mindconnect.credentials.adapter.file.FileCredentialsPlugin;
import ai.mindconnect.credentials.jackson.CredentialsJsonPlugin;
import ai.mindconnect.credentials.plugin.CredentialsPlugin;
import ai.mindconnect.agent.starter.session.export.RuntimeExports;
import org.springframework.context.annotation.Import;
import ai.mindconnect.user.adapter.file.FileUserPlugin;
import ai.mindconnect.user.plugin.UserPlugin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;

/**
 * File persistence for the agent runtime, the default
 * ({@code mindconnect.persistence=file}, or nothing at all): everything under
 * {@code mindconnect.data.base-dir} (default {@code data}), one directory
 * per namespace. This starter adds what is installation-wide: the users with
 * their API tokens and the credentials users attached.
 *
 * <p>It declares no scope, so a host without a per-request scope works in
 * {@code mindconnect.namespace}, which its start-up threads can work with too.
 */
@AutoConfiguration
@ConditionalOnExpression("'${mindconnect.persistence.kind:${mindconnect.persistence:file}}' == 'file'")
@Import(RuntimeExports.Users.class)
public class FilePersistenceAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(FilePersistenceAutoConfiguration.class);

    /**
     * The users, their API tokens, tools, notices and preferences, installed into the
     * runtime: the runtime asks a user's zone and own variables, so it holds the stores.
     * Installation-wide, not per namespace: a user is the same person in every namespace.
     */
    @Bean
    @ConditionalOnMissingBean(UserPlugin.class)
    UserPlugin userPlugin() {
        return new UserPlugin();
    }

    /** The users on files, under {@code mindconnect.data.base-dir}. */
    @Bean
    FileUserPlugin fileUserPlugin() {
        return new FileUserPlugin();
    }

    /**
     * The accounts users attached and the OAuth apps they connect through, installed into the runtime.
     * Installation-wide like the users, and encrypted like their variables.
     */
    @Bean
    @ConditionalOnMissingBean(CredentialsPlugin.class)
    CredentialsPlugin credentialsPlugin() {
        return new CredentialsPlugin();
    }

    /** The credentials on files, under {@code mindconnect.data.base-dir}. */
    @Bean
    FileCredentialsPlugin fileCredentialsPlugin() {
        return new FileCredentialsPlugin();
    }

    /** How stored credentials stand in JSON, for every mapper of the runtime: the stores read connections with it. */
    @Bean
    @ConditionalOnMissingBean(CredentialsJsonPlugin.class)
    CredentialsJsonPlugin credentialsJsonPlugin() {
        return new CredentialsJsonPlugin();
    }
}
