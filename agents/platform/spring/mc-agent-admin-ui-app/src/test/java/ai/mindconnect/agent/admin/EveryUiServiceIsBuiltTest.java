package ai.mindconnect.agent.admin;

import org.springframework.test.util.ReflectionTestUtils;
import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.admin.ui.agent.AgentUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigFormUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigTestUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmPriceUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorStoreTemplateUiService;
import ai.mindconnect.agent.chat.ui.ChatUi;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.endpoint.UiEndpointBinding;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.ServiceLoader;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Admin UI on the real configuration with file persistence: every @UiEndpoint service is built and bound. */
@SpringBootTest(properties = {
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=false"
})
class EveryUiServiceIsBuiltTest {

    @DynamicPropertySource
    static void tempDataDir(DynamicPropertyRegistry registry) {
        try {
            var dir = Files.createTempDirectory("mc-ui-services-test");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The app shell's own screens are on the classpath too; the shell builds them, where it is switched on. */
    private static final String APP_SHELL = "ai.mindconnect.shell";

    @Autowired
    ApplicationContext context;

    @Test
    @SuppressWarnings("rawtypes")
    void every_endpoint_service_is_built_once() {
        List<String> missing = new ArrayList<>();
        int bound = 0;
        for (UiEndpointBinding binding : ServiceLoader.load(UiEndpointBinding.class)) {
            if (binding.type().getPackageName().startsWith(APP_SHELL)) continue;
            bound++;
            if (endpointsOf(binding.type()).size() != 1) {
                missing.add(binding.type().getName() + ": " + endpointsOf(binding.type()).size() + " built");
            }
        }
        assertThat(bound).isGreaterThanOrEqualTo(45);
        assertThat(missing).as("UI services that could not be built").isEmpty();
    }

    /** The LLM configs reach the admin screens as they reach the REST doors: only those the caller may read. */
    @Test
    void the_llm_screens_get_the_llm_configs_the_doors_get() {
        Object doors = ReflectionTestUtils.getField(endpointOf(LlmConfigUiService.class), "llmConfigService");

        assertThat(doors.getClass().getSimpleName()).isEqualTo("ReadCheckedLlmConfigService");
        assertThat(doors).isNotSameAs(context.getBean(PluginRegistry.class).get(LlmConfigService.class));
        for (Class<?> screen : List.of(LlmConfigUiService.class, LlmConfigFormUiService.class,
                LlmConfigTestUiService.class, LlmPriceUiService.class, AgentUiService.class,
                VectorStoreTemplateUiService.class)) {
            assertThat(endpointOf(screen)).as(screen.getSimpleName())
                    .extracting("llmConfigService").isSameAs(doors);
        }
    }

    /**
     * No UI service of the admin or the chat — nor any UI part it holds — got the registry's unfiltered LLM
     * configs or workflows, which the runtime resolves through; the read-checked doors are made over them.
     */
    @Test
    @SuppressWarnings("rawtypes")
    void no_ui_service_holds_the_registrys_unfiltered_llm_configs_or_workflows() {
        PluginRegistry registry = context.getBean(PluginRegistry.class);
        List<Object> unfiltered = List.of(registry.get(LlmConfigService.class),
                registry.get(WorkflowDataRepository.class));

        List<String> holding = new ArrayList<>();
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        int chat = 0;
        for (UiEndpointBinding binding : ServiceLoader.load(UiEndpointBinding.class)) {
            if (binding.type().getPackageName().startsWith(APP_SHELL)) continue;
            chat += binding.type().getPackageName().startsWith("ai.mindconnect.agent.chat.ui") ? 1 : 0;
            collectHolders(endpointOf(binding.type()), binding.type().getSimpleName(), unfiltered, seen, holding);
        }
        assertThat(chat).as("the chat's UI services are among them").isPositive();
        assertThat(holding).as("UI services holding the registry's unfiltered service").isEmpty();
    }

    /** The @UiEndpoint objects of one class the admin and the chat UI built. */
    private List<Object> endpointsOf(Class<?> type) {
        List<Object> found = new ArrayList<>();
        context.getBean(AdminUi.class).endpoints().stream().filter(type::isInstance).forEach(found::add);
        context.getBean(ChatUi.class).endpoints().stream().filter(type::isInstance).forEach(found::add);
        return found;
    }

    private Object endpointOf(Class<?> type) {
        List<Object> found = endpointsOf(type);
        assertThat(found).as(type.getName()).hasSize(1);
        return found.get(0);
    }

    private static void collectHolders(Object part, String path, List<Object> unfiltered, Set<Object> seen,
                                       List<String> holding) {
        if (!seen.add(part)) {
            return;
        }
        for (Class<?> type = part.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) {
                    continue;
                }
                Object value = read(field, part);
                if (value == null) {
                    continue;
                }
                String at = path + "." + field.getName();
                if (unfiltered.stream().anyMatch(service -> service == value)) {
                    holding.add(at);
                } else if (uiPart(value)) {
                    collectHolders(value, at, unfiltered, seen, holding);
                }
            }
        }
    }

    /** The parts the UI modules make themselves; a service of the runtime may hold what it resolves through. */
    private static boolean uiPart(Object value) {
        String name = value.getClass().getName();
        return name.startsWith("ai.mindconnect.agent.admin.ui.") || name.startsWith("ai.mindconnect.agent.chat.ui.")
                || name.startsWith("ai.mindconnect.agent.ui.shared.")
                || name.startsWith("ai.mindconnect.mcp.gateway.admin.ui.")
                || name.startsWith("ai.mindconnect.agent.registry.admin.ui.");
    }

    private static Object read(Field field, Object owner) {
        try {
            field.setAccessible(true);
            return field.get(owner);
        } catch (ReflectiveOperationException | RuntimeException inaccessible) {
            return null;
        }
    }
}
