package ai.mindconnect.agent.admin;

import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.chat.ui.ChatUi;
import ai.mindconnect.ui.endpoint.UiFilter;
import ai.mindconnect.ui.endpoint.UiRoute;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.ui.endpoint.spring.UiEndpointFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every route of the admin app's UI router, with the endpoint filters around it by bean name in the order they
 * run, is the list in {@code ui-router-routes.txt}: no screen got lost or gained a route, and every screen keeps
 * its layout, its toast and its namespace switch. The filters of a route are not part of the router's API, so they
 * are read from its entries. The admin layout and the chat's toast are the UIs' own filters, which were the beans
 * {@code adminLayout} and {@code chatRefusalAsToast}; they keep those names here.
 */
@SpringBootTest(properties = {
        // The admin's own frame and sign-in, which the app shell replaces where it is on.
        "shell.enabled=false",
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=false"
})
class UiRouterRoutesTest {

    @DynamicPropertySource
    static void tempDataDir(DynamicPropertyRegistry registry) {
        try {
            var dir = Files.createTempDirectory("mc-ui-routes-test");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Autowired
    ApplicationContext context;

    @Test
    void the_router_answers_the_listed_routes_with_the_listed_filters() throws Exception {
        List<String> expected = new ArrayList<>(listed());
        List<String> actual = new ArrayList<>(routesWithFilters());
        expected.sort(null);
        actual.sort(null);

        assertThat(actual).hasSize(298).containsExactlyElementsOf(expected);
    }

    private List<String> routesWithFilters() throws ReflectiveOperationException {
        UiRouter router = context.getBean(UiRouter.class);
        Map<String, UiFilter> filters = new LinkedHashMap<>();
        context.getBeansOfType(UiEndpointFilter.class).forEach((name, filter) -> filters.put(name, filter.filter()));
        filters.put("adminLayout", context.getBean(AdminUi.class).adminLayout());
        filters.put("chatRefusalAsToast", context.getBean(ChatUi.class).refusalAsToast());
        Field handlers = UiRouter.class.getDeclaredField("handlers");
        handlers.setAccessible(true);
        List<String> lines = new ArrayList<>();
        for (Object entry : ((Map<?, ?>) handlers.get(router)).values()) {
            UiRoute route = (UiRoute) component(entry, "route");
            List<String> names = new ArrayList<>();
            for (Object filter : (List<?>) component(entry, "filters")) {
                names.add(filters.entrySet().stream().filter(named -> named.getValue() == filter)
                        .map(Map.Entry::getKey).findFirst().orElse("?"));
            }
            lines.add(route.method() + " " + route.path() + " " + names);
        }
        return lines;
    }

    private static Object component(Object entry, String name) throws ReflectiveOperationException {
        for (RecordComponent component : entry.getClass().getRecordComponents()) {
            if (component.getName().equals(name)) {
                Method accessor = component.getAccessor();
                accessor.setAccessible(true);
                return accessor.invoke(entry);
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static List<String> listed() throws IOException {
        try (InputStream in = UiRouterRoutesTest.class.getResourceAsStream("/ui-router-routes.txt")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().filter(line -> !line.isBlank())
                    .toList();
        }
    }
}
