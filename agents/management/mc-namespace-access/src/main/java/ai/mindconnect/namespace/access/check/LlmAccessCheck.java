package ai.mindconnect.namespace.access.check;

import java.util.function.Supplier;

import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.llm.gateway.configtest.LlmConfigTestService;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.plugin.PluginRegistry;

/** The part of {@link AccessCheck} for the LLM configs, their prices and their test. */
final class LlmAccessCheck {

    private LlmAccessCheck() {
    }

    static void install(PluginRegistry registry, Supplier<AccessGuard> guard, Supplier<AccessGrantFollower> follower) {
        registry.decorate(LlmConfigRepository.class, configs -> new AccessCheckedLlmConfigRepository(configs, guard.get(),
                follower.get()));
        registry.decorate(LlmConfigTestService.class, tests -> new AccessCheckedLlmConfigTestService(tests,
                guard.get()));
        registry.decorate(LlmPriceRepository.class, prices -> new AccessCheckedLlmPriceRepository(prices, guard.get(),
                follower.get()));
    }
}
