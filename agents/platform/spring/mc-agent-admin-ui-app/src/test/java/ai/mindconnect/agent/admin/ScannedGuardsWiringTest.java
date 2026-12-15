package ai.mindconnect.agent.admin;

import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.admin.ui.rest.web.AdminWebConfig;
import ai.mindconnect.agent.admin.ui.rest.web.NamespaceAccessInterceptor;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import ai.mindconnect.agent.admin.ui.rest.web.NamespaceOnboardingFilter;
import ai.mindconnect.agent.security.UserRecordingFilter;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.mcp.gateway.service.LocalMcpRegistryAdmin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.admin.ui.shell.NotificationUiService;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.NotificationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.security.SecurityProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.util.List;
import java.io.UncheckedIOException;
import java.nio.file.Files;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The real app, started: the pieces the admin UI's own packages contribute on
 * top of beans from auto-configurations are there. Each of them used to carry
 * a {@code @ConditionalOnBean} on a component-scanned class, which is
 * evaluated before any auto-configuration has run — so the namespace guard
 * and the bell's panel were silently missing from every
 * installation while the beans they waited for existed.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=false",
        // On all interfaces, a process listening on 127.0.0.1 with the same port would get the requests.
        "server.address=127.0.0.1"
})
class ScannedGuardsWiringTest {

    @DynamicPropertySource
    static void tempDataDir(DynamicPropertyRegistry registry) {
        try {
            var dir = Files.createTempDirectory("mc-guards-test");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Autowired
    ApplicationContext context;

    @Autowired
    TestRestTemplate http;

    @Test
    void the_services_the_scanned_pieces_depend_on_exist() {
        LocalManagementRuntime runtime = context.getBean(LocalManagementRuntime.class);
        assertThat(runtime.find(NamespaceService.class)).isPresent();
        assertThat(runtime.find(NotificationService.class)).isPresent();
    }

    @Test
    void the_namespace_guard_is_installed() {
        List<HandlerInterceptor> installed = new java.util.ArrayList<>();
        context.getBean(AdminWebConfig.class).addInterceptors(new InterceptorRegistry() {
            @Override
            public InterceptorRegistration addInterceptor(HandlerInterceptor interceptor) {
                installed.add(interceptor);
                return super.addInterceptor(interceptor);
            }
        });

        assertThat(installed).hasAtLeastOneElementOfType(NamespaceAccessInterceptor.class);
    }

    /**
     * Every store whose writes a namespace's managers own is, as the app asks the runtime for it, the one the
     * access plugin checks: nothing in the app wraps them again, so nothing else may hand out an unchecked one.
     */
    @Test
    void every_store_the_screens_write_is_the_access_checked_one() {
        LocalManagementRuntime runtime = context.getBean(LocalManagementRuntime.class);
        for (Class<?> type : List.of(AgentManagement.class, SessionManagement.class, SkillRepository.class,
                LlmConfigRepository.class, LlmPriceRepository.class, WorkflowDataRepository.class,
                VectorStoreService.class)) {
            assertThat(runtime.get(type).getClass().getPackageName()).as(type.getSimpleName())
                    .isEqualTo("ai.mindconnect.namespace.access.check");
        }
        // The LLM services write through the checked repositories the registry hands them.
        PluginRegistry registry = context.getBean(PluginRegistry.class);
        assertThat(registry.get(LlmConfigRepository.class)).isSameAs(runtime.get(LlmConfigRepository.class));
        assertThat(context.getBeansOfType(McpRegistryAdmin.class).values())
                .allSatisfy(bean -> assertThat(bean).isInstanceOf(LocalMcpRegistryAdmin.class));
    }

    @Test
    void the_onboarding_runs_after_the_user_is_recorded_and_before_the_scope_is_bound() {
        List<List<Class<?>>> chains = context.getBean(FilterChainProxy.class).getFilterChains().stream()
                .map(chain -> chain.getFilters().stream().<Class<?>>map(Object::getClass).toList())
                .filter(filters -> filters.contains(NamespaceOnboardingFilter.class)).toList();

        assertThat(chains).isNotEmpty().allSatisfy(filters -> assertThat(filters.indexOf(UserRecordingFilter.class))
                .isNotNegative().isLessThan(filters.indexOf(NamespaceOnboardingFilter.class)));
        assertThat(context.getBean("scopeBindingFilter", FilterRegistrationBean.class).getOrder())
                .as("the scope is bound behind the whole security chain")
                .isGreaterThan(context.getBean(SecurityProperties.class).getFilter().getOrder());
    }

    @Test
    void the_seeding_binds_to_the_scope_as_the_runtime_starts_after_the_migrations() {
        assertThat(context.getBean("namespaceSeedingOnFirstUse")).isInstanceOf(Plugin.class);
        assertThat(context.getBean(PluginRegistry.class).settings()).isNotEmpty();
    }

    @Test
    void the_bell_opens_its_panel() {
        assertThat(context.getBean(AdminUi.class).endpoints()).filteredOn(NotificationUiService.class::isInstance)
                .hasSize(1);
        var response = http.getForEntity("/admin/notifications", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("Notifications");
    }
}
