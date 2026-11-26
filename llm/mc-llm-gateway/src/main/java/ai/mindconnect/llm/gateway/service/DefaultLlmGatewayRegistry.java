package ai.mindconnect.llm.gateway.service;

import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.LlmProvider;
import ai.mindconnect.llm.provider.spi.port.out.LlmGateway;

import java.util.HashMap;
import java.util.Map;

public class DefaultLlmGatewayRegistry implements LlmGatewayRegistry {

    /** By provider id, so that a config read back from storage finds the gateway of the provider it names. */
    private final Map<String, LlmGateway> gateways;

    public DefaultLlmGatewayRegistry(Map<? extends LlmProvider, LlmGateway> gateways) {
        // Throttling outside Retrying, so one rate-limit permit covers a whole
        // call including its 429/529 retries.
        Map<String, LlmGateway> wrapped = new HashMap<>();
        gateways.forEach((provider, gateway) ->
                wrapped.put(provider.id(), new ThrottlingLlmGateway(new RetryingLlmGateway(gateway))));
        this.gateways = Map.copyOf(wrapped);
    }

    @Override
    public LlmGateway gatewayFor(LlmConfig config) {
        LlmGateway gateway = config.provider() == null ? null : gateways.get(config.provider().id());
        if (gateway == null) {
            throw new IllegalArgumentException(
                    "No LlmGateway registered for provider: " + (config.provider() == null ? null : config.provider().id())
                    + " (config: " + config.name() + ")");
        }
        return gateway;
    }
}
