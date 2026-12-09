package ai.mindconnect.agent.starter.scripted;

import java.util.List;
import java.util.Set;

import ai.mindconnect.llm.management.domain.AdditionalParamSpec;
import ai.mindconnect.llm.management.domain.LlmCapability;
import ai.mindconnect.llm.management.domain.LlmModelProvider;

/**
 * The provider a config names to run on {@link ScriptedChatModel}: {@code provider: scripted}. It
 * calls nothing, so it needs no endpoint and no key; the stand-ins below only satisfy a config that
 * names neither. Its context window is large, so a long test conversation is never compacted.
 */
public enum ScriptedModelProvider implements LlmModelProvider {
    SCRIPTED;

    @Override
    public String id() {
        return name();
    }

    @Override
    public String label() {
        return "Scripted (no real model)";
    }

    @Override
    public String defaultBaseUrl() {
        return "scripted:local";
    }

    @Override
    public Set<LlmCapability> defaultCapabilities() {
        return Set.of(LlmCapability.TOOL_CALLING);
    }

    @Override
    public List<AdditionalParamSpec> additionalParams() {
        return List.of();
    }

    @Override
    public Integer defaultContextWindowTokens() {
        return 1_000_000;
    }

    @Override
    public String defaultApiKey() {
        return "none";
    }
}
