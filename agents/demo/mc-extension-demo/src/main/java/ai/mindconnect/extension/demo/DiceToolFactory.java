package ai.mindconnect.extension.demo;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolProvider;

import java.util.Optional;
import java.util.Random;
import java.util.Set;

/**
 * Registered in {@code META-INF/services/ai.mindconnect.agent.tool.port.out.ToolProvider}
 * and named in the manifest under {@code contributes.tools.providers} — the
 * classpath finds it, the manifest answers for it.
 */
public final class DiceToolFactory implements ToolProvider {

    /** The extension's store, handed over by the runtime at bind time; absent on a host without the demo feature. */
    private DiceRollRepository diceRollRepository;

    @Override
    public void bind(ToolEnvironment env) {
        diceRollRepository = env.find(DiceRollRepository.class).orElse(null);
    }

    @Override
    public Set<String> toolNames() { return Set.of("demo_dice"); }

    @Override
    public String group() {
        return "demo";
    }

    @Override
    public Optional<Tool> create(ToolRequest request) {
        DiceRollRepository store = diceRollRepository;
        return Optional.of(new DiceTool(new Random(), store == null ? roll -> { } : store::append));
    }
}
