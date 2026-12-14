package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.agent.admin.ui.shell.BuildInfo;
import ai.mindconnect.agent.starter.namespace.HostNamespaceResolver;
import ai.mindconnect.initialdata.InitialData;
import okhttp3.OkHttpClient;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Admin UI: what only the host knows about itself: how it is branded and which namespace an address stands for,
 * which build it is, whether users sign in, whether the agent registry is installed, the HTTP client it calls model
 * providers with and how it finds the initial data bundled in its jars.
 */
public record AdminHost(BrandingProperties branding, HostNamespaceResolver hostNamespaceResolver, BuildInfo buildInfo,
                        SignIn signIn, AgentRegistry agentRegistry, OkHttpClient httpClient,
                        Function<String, List<InitialData>> initialDataResolver) {

    public enum SignIn { REQUIRED, NONE }

    public enum AgentRegistry { INSTALLED, ABSENT }

    public AdminHost {
        Objects.requireNonNull(branding, "branding");
        Objects.requireNonNull(hostNamespaceResolver, "hostNamespaceResolver");
        Objects.requireNonNull(buildInfo, "buildInfo");
        Objects.requireNonNull(signIn, "signIn");
        Objects.requireNonNull(agentRegistry, "agentRegistry");
        Objects.requireNonNull(httpClient, "httpClient");
        Objects.requireNonNull(initialDataResolver, "initialDataResolver");
    }

    public boolean signInRequired() {
        return signIn == SignIn.REQUIRED;
    }

    public boolean agentRegistryInstalled() {
        return agentRegistry == AgentRegistry.INSTALLED;
    }
}
