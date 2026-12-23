package ai.mindconnect.agent.api.service.connection;

import java.util.Map;

/**
 * A provider the installed tools ask an account for: {@code form} is the JSON schema of the values an account is
 * added with over the API, null where the provider is only connected by signing in ({@code signIn});
 * {@code multiple} says whether a user may hold several accounts, {@code testable} whether an account can be
 * tested.
 */
public record ConnectionProviderView(String provider, String title, String description, String icon,
                                     boolean multiple, boolean signIn, boolean testable, Map<String, Object> form) {
}
