package ai.mindconnect.extension.service;

import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.service.ForwardingToolRegistry;
import ai.mindconnect.extension.domain.NamePattern;
import ai.mindconnect.extension.port.in.ExtensionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;
import java.util.function.Predicate;

/**
 * A {@link ToolRegistry} that leaves out the tools of extensions switched
 * off in the namespace at hand. It is the outermost layer: a namespace that
 * turned an extension off has said something about the whole extension, and
 * no tool setting and no agent definition brings one of its tools back.
 *
 * <p>A tool no manifest claims is nobody's to hide. Off a bound scope there is
 * no namespace to have decided, and nothing is hidden.
 */
public final class ExtensionToolRegistry extends ForwardingToolRegistry {

    private static final Logger log = LoggerFactory.getLogger(ExtensionToolRegistry.class);

    private final ExtensionService extensionService;

    public ExtensionToolRegistry(ToolRegistry delegate, ExtensionService extensionService) {
        super(delegate);
        this.extensionService = extensionService;
    }

    /** The tools of the extensions that are off here: one pass over the stores per call. */
    @Override
    protected Predicate<String> hidden() {
        Set<String> patterns = hiddenPatterns();
        return name -> NamePattern.matchesAny(patterns, name);
    }

    private Set<String> hiddenPatterns() {
        try {
            return extensionService.hiddenToolPatterns();
        } catch (IllegalStateException noScope) {
            // No namespace bound to this thread: nobody has decided anything here.
            log.debug("No scope while resolving tools — extension decisions not applied");
            return Set.of();
        }
    }
}
