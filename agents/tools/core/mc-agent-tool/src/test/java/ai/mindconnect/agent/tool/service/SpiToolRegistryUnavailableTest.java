package ai.mindconnect.agent.tool.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.MultiToolProvider;
import ai.mindconnect.agent.tool.port.out.ToolFactory;

/**
 * A tool on the class path that lacks a setting is skipped without a word at start; an agent that
 * names it hears once what to set, however often it asks.
 */
class SpiToolRegistryUnavailableTest {

    private final ByteArrayOutputStream log = new ByteArrayOutputStream();
    private PrintStream before;
    /**
     * The lines of the test's own thread: the warm-up of a registry another test class left behind may
     * still write to the same stream ({@code [thread] LEVEL logger - message}, as slf4j-simple writes it).
     */
    private String ownLines;

    @BeforeEach
    void listen() {
        ownLines = "[" + Thread.currentThread().getName() + "] ";
        before = System.err;
        System.setErr(new PrintStream(log, true, StandardCharsets.UTF_8));
    }

    @AfterEach
    void stopListening() {
        System.setErr(before);
    }

    @Test
    void an_unavailable_tool_is_skipped_quietly_and_said_once_where_an_agent_names_it() {
        try (SpiToolRegistry registry = new SpiToolRegistry(MapToolEnvironment.builder().build(), new ServicesClassLoader(
                ToolFactory.class.getName(), KeylessSearch.class.getName()))) {
            assertThat(lines("WARN")).isEmpty();
            assertThat(lines("ERROR")).isEmpty();

            assertThat(registry.resolve(ToolBinding.of("keyless_search"), Optional.empty())).isEmpty();
            assertThat(registry.resolve(ToolBinding.of("keyless_search"), Optional.empty())).isEmpty();

            assertThat(lines("WARN")).singleElement().asString()
                    .contains("keyless_search").contains("'searchKey' is not set");
            assertThat(lines("ERROR")).isEmpty();
            assertThat(ConfiguredToolRegistry.of(registry, "bash").unavailableBecause("keyless_search"))
                    .as("asked through a layer").contains("'searchKey' is not set");
        }
    }

    @Test
    void two_registries_of_one_runtime_say_it_once_and_another_runtime_says_it_again() {
        UnavailableToolWarning runtimes = new UnavailableToolWarning();
        MapToolEnvironment environment = MapToolEnvironment.builder()
                .service(UnavailableToolWarning.class, runtimes).build();
        try (SpiToolRegistry builtIn = keyless(environment); SpiToolRegistry toolRegistry = keyless(environment)) {
            builtIn.resolve(ToolBinding.of("keyless_search"), Optional.empty());
            toolRegistry.resolve(ToolBinding.of("keyless_search"), Optional.empty());

            assertThat(lines("WARN")).as("one runtime").hasSize(1);
        }
        MapToolEnvironment another = MapToolEnvironment.builder()
                .service(UnavailableToolWarning.class, new UnavailableToolWarning()).build();
        try (SpiToolRegistry registry = keyless(another)) {
            registry.resolve(ToolBinding.of("keyless_search"), Optional.empty());

            assertThat(lines("WARN")).as("another runtime").hasSize(2);
        }
    }

    private static SpiToolRegistry keyless(MapToolEnvironment environment) {
        return new SpiToolRegistry(environment, new ServicesClassLoader(ToolFactory.class.getName(),
                KeylessSearch.class.getName()));
    }

    @Test
    void a_tool_that_needs_a_user_is_made_for_none_without_an_error_and_a_provider_that_fails_one_is_an_error() {
        try (SpiToolRegistry registry = new SpiToolRegistry(MapToolEnvironment.builder().build(), new ServicesClassLoader(
                MultiToolProvider.class.getName(), UsersMail.class.getName()))) {
            assertThat(registry.resolve(ToolBinding.of("users_mail"), Optional.of(ToolCallScope.NONE))).isEmpty();
            assertThat(lines("ERROR")).isEmpty();

            assertThat(registry.resolve(ToolBinding.of("users_mail"),
                    Optional.of(ToolCallScope.detached(UserId.of("alice"))))).isEmpty();
            assertThat(lines("ERROR")).singleElement().asString().contains("users_mail");
        }
    }

    private List<String> lines(String level) {
        return log.toString(StandardCharsets.UTF_8).lines()
                .filter(line -> line.startsWith(ownLines) && line.contains(level)).toList();
    }

    /** A search that needs a key nobody set. */
    public static final class KeylessSearch implements ToolFactory {

        @Override
        public String name() {
            return "keyless_search";
        }

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public String unavailableBecause() {
            return "'searchKey' is not set";
        }

        @Override
        public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
            throw new AssertionError("an unavailable tool is never made");
        }
    }

    /** A mail tool that is made for a user only, and here for none at all. */
    public static final class UsersMail implements MultiToolProvider {

        @Override
        public java.util.Set<String> toolNames() {
            return java.util.Set.of("users_mail");
        }

        @Override
        public Optional<Tool> create(String toolName, ToolBinding binding, Optional<ToolCallScope> caller) {
            return Optional.empty();
        }
    }

    /** Serves one service file and no providers of the other kind. */
    private static final class ServicesClassLoader extends ClassLoader {

        private final String service;
        private final String provider;

        ServicesClassLoader(String service, String provider) {
            super(SpiToolRegistryUnavailableTest.class.getClassLoader());
            this.service = "META-INF/services/" + service;
            this.provider = provider;
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            String content = name.equals(service) ? provider
                    : name.equals("META-INF/services/" + MultiToolProvider.class.getName()) ? "" : null;
            if (content == null) {
                return super.getResources(name);
            }
            URL url = new URL("memory", null, 0, name, new URLStreamHandler() {
                @Override
                protected URLConnection openConnection(URL u) {
                    return new URLConnection(u) {
                        @Override
                        public void connect() {
                        }

                        @Override
                        public InputStream getInputStream() {
                            return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
                        }
                    };
                }
            });
            return Collections.enumeration(List.of(url));
        }
    }
}
