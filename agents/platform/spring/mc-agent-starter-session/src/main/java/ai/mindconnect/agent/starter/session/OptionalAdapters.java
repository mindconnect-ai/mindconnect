package ai.mindconnect.agent.starter.session.engine;

import ai.mindconnect.agent.loop.adapter.pebble.PebblePromptRenderer;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.plugin.jtokkit.JtokkitTokenizerPlugin;
import org.springframework.util.ClassUtils;

/**
 * The adapters with a foreign library this starter installs when the application has the library:
 * stored agents' instructions as Pebble templates ({@code mc-agent-loop-pebble}) and token counts by
 * JTokkit ({@code mc-agent-plugin-jtokkit}). Both are optional dependencies here; the bundle starter
 * brings them. The adapters' classes are touched only in the nested holders, after the check.
 */
final class OptionalAdapters {

    private static final String PEBBLE = "ai.mindconnect.agent.loop.adapter.pebble.PebblePromptRenderer";
    private static final String JTOKKIT = "ai.mindconnect.agent.plugin.jtokkit.JtokkitTokenizerPlugin";

    private OptionalAdapters() {
    }

    /** Gives {@code builder} every adapter whose library is on the class path. */
    static void addTo(ManagementRuntimeBuilder builder) {
        ClassLoader loader = OptionalAdapters.class.getClassLoader();
        if (ClassUtils.isPresent(PEBBLE, loader) && ClassUtils.isPresent("io.pebbletemplates.pebble.PebbleEngine", loader)) {
            Pebble.addTo(builder);
        }
        if (ClassUtils.isPresent(JTOKKIT, loader) && ClassUtils.isPresent("com.knuddels.jtokkit.Encodings", loader)) {
            Jtokkit.addTo(builder);
        }
    }

    private static final class Pebble {

        private Pebble() {
        }

        static void addTo(ManagementRuntimeBuilder builder) {
            builder.promptRenderer(new PebblePromptRenderer());
        }
    }

    private static final class Jtokkit {

        private Jtokkit() {
        }

        static void addTo(ManagementRuntimeBuilder builder) {
            builder.plugin(new JtokkitTokenizerPlugin());
        }
    }
}
