package ai.mindconnect.extension.demo;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;

import java.util.Optional;
import java.util.Random;

/**
 * Registered in {@code META-INF/services/ai.mindconnect.agent.tool.port.out.ToolFactory}
 * and named in the manifest under {@code contributes.tools.providers} — the
 * classpath finds it, the manifest answers for it.
 */
public final class DiceToolFactory implements ToolFactory {

    /** The extension's store, handed over by the runtime at bind time; absent on a host without the demo feature. */
    private DiceRollRepository diceRollRepository;

    @Override
    public void bind(ToolEnvironment env) {
        diceRollRepository = env.get(DiceRollRepository.class).orElse(null);
    }

    @Override
    public String name() {
        return "demo_dice";
    }

    @Override
    public String group() {
        return "demo";
    }

    @Override
    public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        DiceRollRepository store = diceRollRepository;
        return new DiceTool(new Random(), store == null ? roll -> { } : store::append);
    }
}
