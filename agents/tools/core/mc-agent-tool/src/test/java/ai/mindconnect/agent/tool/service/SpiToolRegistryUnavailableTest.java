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

    @BeforeEach
    void listen() {
        before = System.err;
        System.setErr(new PrintStream(log, true, StandardCharsets.UTF_8));
    }

    @AfterEach
    void stopListening() {
        System.setErr(before);
    }

    @Test
    void an_unavailable_tool_is_skipped_quietly_and_said_once_where_an_agent_names_it() {
        SpiToolRegistry registry = new SpiToolRegistry(MapToolEnvironment.builder().build(), new ServicesClassLoader(
                ToolFactory.class.getName(), KeylessSearch.class.getName()));
        assertThat(lines("WARN")).isEmpty();
        assertThat(lines("ERROR")).isEmpty();

        assertThat(registry.resolve(ToolBinding.of("keyless_search"), Optional.empty())).isEmpty();
        assertThat(registry.resolve(ToolBinding.of("keyless_search"), Optional.empty())).isEmpty();

        assertThat(lines("WARN")).singleElement().asString()
                .contains("keyless_search").contains("'searchKey' is not set");
        assertThat(lines("ERROR")).isEmpty();
    }

    private List<String> lines(String level) {
        return log.toString(StandardCharsets.UTF_8).lines().filter(line -> line.contains(level)).toList();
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
