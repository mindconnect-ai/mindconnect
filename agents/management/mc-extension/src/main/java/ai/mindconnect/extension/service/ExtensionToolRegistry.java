package ai.mindconnect.extension.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.service.AliasTool;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.port.out.ConnectionTester;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.domain.ToolVariable;
import ai.mindconnect.extension.port.in.ExtensionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * A {@link ToolRegistry} that leaves out the tools of extensions switched
 * off in the namespace at hand. Wraps the bean the tools feature registers —
 * the operator's tool settings already laid over the classpath's offer — so
 * it is the outermost layer: a namespace that turned an extension off has
 * said something about the whole extension, and no tool setting and no
 * agent definition brings one of its tools back.
 *
 * <p>Which tools belong to which extension is what the manifests declare
 * under {@code contributes.tools.names} — patterns like {@code acme_*}. A
 * tool no manifest claims is nobody's to hide.
 *
 * <p>The decision is the namespace's, so it is asked per call through the
 * service, whose stores are routed by the current scope — once per call,
 * whatever the number of names. Off a bound scope — a warm-up, a start-up
 * routine — there is no namespace to have decided, and nothing is hidden.
 */
public final class ExtensionToolRegistry implements ToolRegistry {

    private static final Logger log = LoggerFactory.getLogger(ExtensionToolRegistry.class);

    private final ToolRegistry delegate;
    private final ExtensionService extensionService;

    public ExtensionToolRegistry(ToolRegistry delegate, ExtensionService extensionService) {
        this.delegate = delegate;
        this.extensionService = extensionService;
    }

    @Override
    public Optional<Tool> resolve(ToolBinding binding, Optional<ToolCallScope> caller) {
        if (ExtensionService.hidden(hiddenPatterns(), AliasTool.registryName(binding))) {
            return Optional.empty();
        }
        return delegate.resolve(binding, caller);
    }

    @Override
    public Set<String> knownToolNames() {
        Set<String> patterns = hiddenPatterns();
        return delegate.knownToolNames().stream()
                .filter(name -> !ExtensionService.hidden(patterns, name))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    @Override
    public Map<String, Set<String>> toolNamesByGroup() {
        Set<String> patterns = hiddenPatterns();
        Map<String, Set<String>> byGroup = new TreeMap<>();
        delegate.toolNamesByGroup().forEach((group, names) -> {
            Set<String> kept = names.stream().filter(name -> !ExtensionService.hidden(patterns, name))
                    .collect(Collectors.toCollection(TreeSet::new));
            if (!kept.isEmpty()) byGroup.put(group, kept);
        });
        return byGroup;
    }

    /** The patterns of the extensions that are off here — one pass over the stores per call. */
    private Set<String> hiddenPatterns() {
        try {
            return extensionService.hiddenToolPatterns();
        } catch (IllegalStateException noScope) {
            // No namespace bound to this thread: nobody has decided anything here.
            log.debug("No scope while resolving tools — extension decisions not applied");
            return Set.of();
        }
    }

    @Override
    public Map<String, Object> overridesSchema(String toolName) {
        return delegate.overridesSchema(toolName);
    }

    @Override
    public String subgroupOf(String toolName) {
        return delegate.subgroupOf(toolName);
    }

    @Override
    public List<ToolVariable> declaredVariables() {
        return delegate.declaredVariables();
    }

    @Override
    public List<ConnectionSpec> connectionSpecs() {
        return delegate.connectionSpecs();
    }

    @Override
    public Optional<ConnectionSpec> connectionSpecOf(String toolName) {
        return delegate.connectionSpecOf(toolName);
    }

    @Override
    public Optional<ConnectionTester> connectionTesterOf(String provider) {
        return delegate.connectionTesterOf(provider);
    }

    @Override
    public void releaseSession(SessionId sessionId) {
        delegate.releaseSession(sessionId);
    }

    @Override
    public ToolRegistry source() {
        return delegate.source();
    }
}
