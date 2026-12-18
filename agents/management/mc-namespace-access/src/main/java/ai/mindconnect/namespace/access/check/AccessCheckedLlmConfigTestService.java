package ai.mindconnect.namespace.access.check;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.llm.gateway.configtest.LlmConfigTestService;
import ai.mindconnect.llm.management.domain.LlmConfig;

/**
 * Tests of an LLM config as whoever the current work runs for may run them: each needs {@link AccessAction#USE} on
 * the config, else {@link AccessDeniedException}, as a call through it would. The access plugin decorates the
 * registry's test service with it ({@link AccessCheck}).
 */
final class AccessCheckedLlmConfigTestService implements LlmConfigTestService {

    private final LlmConfigTestService llmConfigTestService;
    private final AccessGuard guard;

    AccessCheckedLlmConfigTestService(LlmConfigTestService llmConfigTestService, AccessGuard guard) {
        this.llmConfigTestService = llmConfigTestService;
        this.guard = guard;
    }

    @Override
    public Result test(LlmConfig config, String message) {
        requireUse(config);
        return llmConfigTestService.test(config, message);
    }

    @Override
    public Result testTranscription(LlmConfig config, byte[] audio, String filename, String contentType) {
        requireUse(config);
        return llmConfigTestService.testTranscription(config, audio, filename, contentType);
    }

    @Override
    public SpeechTest testSpeech(LlmConfig config, String text) {
        requireUse(config);
        return llmConfigTestService.testSpeech(config, text);
    }

    private void requireUse(LlmConfig config) {
        guard.require(AccessAction.USE, AccessResource.LlmConfig.of(config.name()));
    }
}
