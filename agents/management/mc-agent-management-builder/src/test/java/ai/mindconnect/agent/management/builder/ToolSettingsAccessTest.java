package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.agent.tool.port.in.ToolSettingsService;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.service.UserToolCatalogue;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.schema.Schema;

/**
 * What a namespace decided about its tools, on a built runtime: Anna, a user of acme, reads it and may not change
 * it; Carol, who manages acme, and the system change it; nobody may do neither. What a manager decides reaches
 * the tools Anna is offered and binds, read below the service for whoever the work runs for.
 */
class ToolSettingsAccessTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol@acme.example");
    private static final UserId ANNA = UserId.of("anna@acme.example");
    private static final Scope AS_CAROL = Scope.of(ACME, CAROL);
    private static final Scope AS_ANNA = Scope.of(ACME, ANNA);
    private static final Scope AS_SYSTEM = Scope.system(ACME);
    private static final Scope AS_NOBODY = Scope.of(ACME);
    private static final ToolSettings USERS_MAY_ADD = ToolSettings.none().withUsersMayAdd(true);

    @TempDir
    Path data;

    private LocalManagementRuntime runtime;
    private ToolSettingsService toolSettings;

    @BeforeEach
    void setUp() {
        runtime = new ManagementRuntimeBuilder().modelGateway(new ScriptedModel().alwaysAnswer("ok"))
                .dataDirectory(data).without(SessionTitleGeneratorPlugin.class)
                .tool(Tool.of("order_status", "The status of an order.", Schema.object(), arguments -> "shipped"))
                .build();
        NamespaceService namespaces = runtime.namespaceService();
        namespaces.create(ACME.value(), "Acme", CAROL);
        namespaces.invite(ACME, CAROL, namespaces.actor(ANNA).address().orElseThrow(), NamespaceRole.USER);
        toolSettings = runtime.get(ToolSettingsService.class);
    }

    @AfterEach
    void tearDown() {
        runtime.close();
    }

    @Test
    void a_user_reads_the_settings_and_may_not_change_them() throws Exception {
        as(AS_CAROL, () -> update("order_status", USERS_MAY_ADD));

        assertThat(as(AS_ANNA, () -> toolSettings.getToolSettings("order_status"))).isEqualTo(USERS_MAY_ADD);
        assertThat(as(AS_ANNA, toolSettings::getAllToolSettings)).containsEntry("order_status", USERS_MAY_ADD);
        assertThatThrownBy(() -> as(AS_ANNA, () -> update("order_status", ToolSettings.none())))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(as(AS_SYSTEM, () -> toolSettings.getToolSettings("order_status"))).isEqualTo(USERS_MAY_ADD);
    }

    @Test
    void the_manager_and_the_system_change_the_settings() throws Exception {
        as(AS_CAROL, () -> update("order_status", USERS_MAY_ADD));
        assertThat(as(AS_CAROL, () -> toolSettings.getToolSettings("order_status"))).isEqualTo(USERS_MAY_ADD);

        as(AS_SYSTEM, () -> update("order_status", ToolSettings.none()));

        assertThat(as(AS_CAROL, toolSettings::getAllToolSettings)).doesNotContainKey("order_status");
        assertThat(as(AS_SYSTEM, () -> toolSettings.getToolSettings("order_status"))).isEqualTo(ToolSettings.none());
    }

    @Test
    void nobody_neither_reads_nor_changes_the_settings() throws Exception {
        as(AS_CAROL, () -> update("order_status", USERS_MAY_ADD));

        for (Callable<?> call : java.util.List.<Callable<?>>of(() -> toolSettings.getToolSettings("order_status"),
                toolSettings::getAllToolSettings, () -> update("order_status", ToolSettings.none()))) {
            assertThatThrownBy(() -> as(AS_NOBODY, call)).isInstanceOf(AccessDeniedException.class);
        }
        assertThat(as(AS_CAROL, () -> toolSettings.getToolSettings("order_status"))).isEqualTo(USERS_MAY_ADD);
    }

    @Test
    void what_the_manager_decides_reaches_the_tools_a_user_is_offered_and_binds() throws Exception {
        UserToolCatalogue catalogue = runtime.get(UserToolCatalogue.class);
        ToolRegistry tools = runtime.get(ToolRegistry.class);
        assertThat(as(AS_ANNA, () -> catalogue.contains("order_status"))).isFalse();

        as(AS_CAROL, () -> update("order_status", USERS_MAY_ADD));
        assertThat(as(AS_ANNA, () -> catalogue.contains("order_status"))).isTrue();
        assertThat(as(AS_ANNA, () -> tools.resolve(ToolRequest.of(ToolBinding.of("order_status"))))).isPresent();

        as(AS_CAROL, () -> update("order_status", new ToolSettings(false, null, null, true)));
        assertThat(as(AS_ANNA, () -> tools.resolve(ToolRequest.of(ToolBinding.of("order_status"))))).isEmpty();
    }

    private Void update(String toolName, ToolSettings settings) {
        toolSettings.updateToolSettings(toolName, settings);
        return null;
    }

    private <T> T as(Scope scope, Callable<T> body) throws Exception {
        return runtime.scopeSupplier().callIn(scope, body);
    }
}
