package ai.mindconnect.agent.plugin.llm;

import java.util.List;

import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.llm.management.domain.LlmUsage;

/**
 * A session's usage as the LLM prices look at it: one {@link LlmUsage} per model configuration,
 * model and day. Lives here so the session API stays free of prices and every place that prices a
 * session maps it alike; the config name is the one the calls were routed by, possibly an alias.
 */
public final class SessionUsageMapper {

    private SessionUsageMapper() {
    }

    public static List<LlmUsage> llmUsages(SessionUsage usage) {
        return usage.byModel().stream()
                .map(entry -> new LlmUsage(entry.llmConfigName(), entry.modelName(), entry.day(),
                        entry.usage().inputTokens(), entry.usage().cachedInputTokens(), entry.usage().outputTokens()))
                .toList();
    }
}
