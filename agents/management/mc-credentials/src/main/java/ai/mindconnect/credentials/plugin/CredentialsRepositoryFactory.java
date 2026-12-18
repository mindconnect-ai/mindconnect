package ai.mindconnect.credentials.plugin;

import ai.mindconnect.credentials.port.out.ConnectionRepository;
import ai.mindconnect.credentials.port.out.OAuthProviderRepository;

/**
 * The stores of the credentials in one place — on files, in a database, in memory — which a store
 * plugin provides and the {@link CredentialsPlugin} serves. Each is asked once, when first needed.
 */
public interface CredentialsRepositoryFactory {

    /** The accounts users attached. */
    ConnectionRepository connections();

    /** The OAuth apps the installation can connect through. */
    OAuthProviderRepository oAuthProviders();
}
