package ai.mindconnect.agent.plugin.permission;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.service.ToolPermission;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.ToolInvocation;
import ai.mindconnect.agent.session.port.out.ApprovalMemory;
import ai.mindconnect.plugin.hook.BeforeOutcome;

/** The question a call that has to ask puts to the user, and what its approval lets through. */
final class ToolApproval {

    private final Supplier<ApprovalMemory> approvals;

    ToolApproval(Supplier<ApprovalMemory> approvals) {
        this.approvals = approvals;
    }

    /**
     * Lets a call through that was approved, and one whose tool is remembered as approved where
     * {@code rememberedCounts}; asks the user about every other. An approval "for this session" is remembered
     * only where it counts — for {@link ToolPermission.Decision#ASK} the same question comes again at the next call.
     */
    BeforeOutcome<ToolInvocation, ToolOutput> ask(ToolInvocation invocation, boolean rememberedCounts) {
        Session session = invocation.context().session();
        // Remembered by the tool, as rules name it: an approval holds under every name the tool is offered by.
        String tool = invocation.call().tool();
        if (invocation.answer().isPresent()) {
            if (rememberedCounts && invocation.answer().get().remember().isPresent()) {
                approvals.get().remember(session.id(), tool);
            }
            return BeforeOutcome.proceed(invocation);
        }
        if (rememberedCounts && approvals.get().approved(session.id(), tool)) {
            return BeforeOutcome.proceed(invocation);
        }
        // What the person approves is what runs: the binding's fixed parameters over the model's.
        Map<String, Object> runsWith = new LinkedHashMap<>(invocation.call().arguments());
        invocation.context().agent().binding(invocation.call().toolName())
                .ifPresent(binding -> runsWith.putAll(binding.fixedParameters()));
        return BeforeOutcome.stop(ToolOutput.interrupt(Interruption.TOOL_APPROVAL, Map.of("tool",
                invocation.call().toolName(), Interruption.ARGUMENTS, runsWith,
                Interruption.FOR_SESSION, rememberedCounts)));
    }
}
