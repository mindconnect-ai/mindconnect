package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.llm.gateway.configtest.LlmConfigTestService;
import ai.mindconnect.llm.gateway.plugin.LlmGatewayPlugin;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.plugin.LlmConfigPlugin;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.model.domain.FinishReason;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.Plugin;

/**
 * Testing an LLM config on a built runtime with the access plugin: a config granted to Anna alone is tested by her,
 * by Carol, who manages the namespace, and by the system; Ben, another user, and nobody may not test it.
 */
class LlmConfigTestAccessTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol@acme.example");
    private static final UserId ANNA = UserId.of("anna@acme.example");
    private static final UserId BEN = UserId.of("ben@acme.example");
    private static final Scope AS_CAROL = Scope.of(ACME, CAROL);
    private static final Scope AS_ANNA = Scope.of(ACME, ANNA);
    private static final Scope AS_BEN = Scope.of(ACME, BEN);
    private static final Scope AS_SYSTEM = Scope.system(ACME);
    private static final Scope AS_NOBODY = Scope.of(ACME);

    @TempDir
    Path data;

    private LocalManagementRuntime runtime;
    private LlmConfigTestService tests;
    private LlmConfig granted;

    @BeforeEach
    void setUp() throws Exception {
        LlmModelBundle models = () -> Map.of(new LlmModelProviderId(StandardLlmModelProvider.ANTHROPIC.id()),
                (endpoint, request, handler, cancellation, listener) -> {
                    handler.accept(new LlmChatStreamChunk.TextDelta("answered"));
                    handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
                });
        runtime = new ManagementRuntimeBuilder().modelGateway(new ScriptedModel().alwaysAnswer("ok"))
                .dataDirectory(data).without(SessionTitleGeneratorPlugin.class)
                .plugin(Plugin.of("models", registry -> registry.provide(LlmModelBundle.class, () -> models)),
                        new LlmConfigPlugin(), new LlmGatewayPlugin())
                .build();
        NamespaceService namespaces = runtime.namespaceService();
        namespaces.create(ACME.value(), "Acme", CAROL);
        for (UserId user : new UserId[] {ANNA, BEN}) {
            namespaces.invite(ACME, CAROL, namespaces.actor(user).address().orElseThrow(), NamespaceRole.USER);
        }
        granted = as(AS_SYSTEM, () -> runtime.get(LlmConfigService.class).save(
                LlmConfig.of("granted", StandardLlmModelProvider.ANTHROPIC, "claude-opus-5").withApiKey("key")));
        runtime.in(AS_CAROL).accessManagement().setGrants(AccessResource.LlmConfig.of("granted"),
                Set.of(AccessGrant.user(namespaces.actor(ANNA).email())), AccessAction.USE);
        tests = runtime.get(LlmConfigTestService.class);
    }

    @AfterEach
    void tearDown() {
        runtime.close();
    }

    @Test
    void the_granted_user_the_namespace_manager_and_the_system_test_the_config() throws Exception {
        for (Scope scope : new Scope[] {AS_ANNA, AS_CAROL, AS_SYSTEM}) {
            LlmConfigTestService.Result result = as(scope, () -> tests.test(granted, "Hi?"));
            assertThat(result.ok()).as(scope.toString()).isTrue();
            assertThat(result.text()).isEqualTo("answered");
        }
    }

    @Test
    void another_user_and_nobody_may_not_test_it_in_any_way() {
        for (Scope scope : new Scope[] {AS_BEN, AS_NOBODY}) {
            assertThatThrownBy(() -> as(scope, () -> tests.test(granted, "Hi?")))
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> as(scope, () -> tests.testSpeech(granted, "Hi")))
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> as(scope, () -> tests.testTranscription(granted, new byte[1], "a.webm", null)))
                    .isInstanceOf(AccessDeniedException.class);
        }
    }

    private <T> T as(Scope scope, Callable<T> body) throws Exception {
        return runtime.scopeSupplier().callIn(scope, body);
    }
}
