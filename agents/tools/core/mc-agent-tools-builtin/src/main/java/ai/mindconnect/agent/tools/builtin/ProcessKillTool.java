package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.SessionId;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Ends a process {@code bash} started in the background — the whole tree,
 * so a dev server's port is free again. Only this session's processes:
 * one started elsewhere is not the model's to kill.
 */
public class ProcessKillTool implements Tool {
    public static final String NAME = "process_kill";


    /** What a call without a pid is answered: listing is {@code process_list}'s, not this tool's. */
    static final String NO_PID = "Error: process_kill needs the pid of the process to end. "
            + "To see what is running, call process_list.";

    private final SessionId sessionId;

    public ProcessKillTool(SessionId sessionId) {
        this.sessionId = sessionId;
    }

    /** Ends a running process. */
    @Override
    public boolean needsApproval() {
        return true;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(NAME, "Ends a process that bash started with background=true, with everything it spawned — "
                + "a dev server, a watcher. `pid` is the process to end, as bash or process_list reported "
                + "it. To see what is running, call process_list instead.", Map.of(
                "type", "object",
                "properties", Map.of(
                        "pid", Map.of("type", "integer",
                                "description", "The pid of the background process to end, as bash or process_list reported it.")
                ),
                "required", new String[]{"pid"}
        ));
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        return ToolOutput.ok(execute(call.arguments()));
    }

    public String execute(Map<String, Object> arguments) {
        Object raw = arguments.get("pid");
        if (raw == null || raw.toString().isBlank()) {
            return NO_PID;
        }
        List<BackgroundProcesses.Entry> running = BackgroundProcesses.list(sessionId);
        long pid;
        try {
            pid = raw instanceof Number n ? n.longValue() : Long.parseLong(raw.toString().trim());
        } catch (NumberFormatException e) {
            return "Error: pid must be a number, got " + raw;
        }
        var entry = BackgroundProcesses.find(sessionId, pid);
        if (entry.isEmpty()) {
            return "Error: pid " + pid + " is not a background process of this session."
                    + (running.isEmpty() ? " There are none." : " This session has:\n"
                    + running.stream().map(BackgroundProcesses.Entry::describe).collect(Collectors.joining("\n")));
        }
        boolean wasAlive = entry.get().alive();
        BackgroundProcesses.kill(sessionId, pid);
        return (wasAlive ? "Killed pid " + pid : "Pid " + pid + " had already exited; removed") + ": "
                + entry.get().command() + "\nLog: " + entry.get().log();
    }
}
