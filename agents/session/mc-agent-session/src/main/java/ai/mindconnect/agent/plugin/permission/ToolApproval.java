package ai.mindconnect.agent.plugin.permission;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.service.ToolPermission;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.ToolInvocation;
import ai.mindconnect.agent.session.port.out.ApprovalMemory;
import ai.mindconnect.plugin.BeforeOutcome;

/** The question a call that has to ask puts to the user, and what the answer lets through. */
final class ToolApproval {

    private final Supplier<ApprovalMemory> approvals;

    ToolApproval(Supplier<ApprovalMemory> approvals) {
        this.approvals = approvals;
    }

    /**
     * Asks the user, unless an approval is remembered and {@code rememberedCounts} lets it count; an answer
     * "allow for this session" is remembered only where it does — for {@link ToolPermission.Decision#ASK} the
     * same question comes again at the next call.
     */
    BeforeOutcome<ToolInvocation, ToolOutput> ask(ToolInvocation invocation, boolean rememberedCounts) {
        Session session = invocation.context().session();
        // Remembered by the tool, as rules name it: an approval holds under every name the tool is offered by.
        String tool = invocation.call().tool();
        if (rememberedCounts && approvals.get().approved(session.id(), tool)) {
            return BeforeOutcome.proceed(invocation);
        }
        if (invocation.answer().isEmpty()) {
            // What the person approves is what runs: the binding's fixed parameters over the model's.
            Map<String, Object> runsWith = new LinkedHashMap<>(invocation.call().arguments());
            invocation.context().agent().binding(invocation.call().toolName())
                    .ifPresent(binding -> runsWith.putAll(binding.fixedParameters()));
            return BeforeOutcome.stop(ToolOutput.interrupt(Interruption.TOOL_APPROVAL, Map.of("tool",
                    invocation.call().toolName(), Interruption.ARGUMENTS, runsWith,
                    Interruption.FOR_SESSION, rememberedCounts)));
        }
        InterruptionAnswer answer = invocation.answer().get();
        if (!answer.approved()) {
            return BeforeOutcome.stop(ToolOutput.failed(answer.refusal()));
        }
        if (rememberedCounts && answer.remember()) {
            approvals.get().remember(session.id(), tool);
        }
        return BeforeOutcome.proceed(invocation);
    }
}
