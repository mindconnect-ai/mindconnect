package ai.mindconnect.agent.tools.todo.plugin;

import ai.mindconnect.agent.tools.todo.adapter.memory.InMemoryTodoListRepository;
import ai.mindconnect.agent.tools.todo.TodoItem;
import ai.mindconnect.agent.tools.todo.TodoList;
import ai.mindconnect.agent.tools.todo.TodoListRepository;
import ai.mindconnect.agent.tools.todo.TodoListService;
import ai.mindconnect.agent.tools.todo.TodoPromptVariable;
import ai.mindconnect.agent.tools.todo.TodoReadTool;
import ai.mindconnect.agent.tools.todo.TodoStatus;
import ai.mindconnect.agent.tools.todo.TodoWriteTool;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.PromptVariableProvider;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.scope.ScopeSupplier;
import java.util.function.Supplier;

import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * A session's todo list in the runtime: among the values its agent's
 * instructions may refer to ({@link TodoPromptVariable}), and as a hint
 * after every tool result while items are open — informational, so a
 * strong model ignores it and a weaker one keeps moving. The lists are kept
 * where a store plugin says, in memory where none does, and go with their session.
 */
public final class TodoPlugin implements Plugin {

    @Override
    public String name() {
        return "todo";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provideDefault(TodoListRepository.class,
                () -> new InMemoryTodoListRepository(registry.get(ScopeSupplier.class)));
        registry.contribute(SessionCleanup.class,
                session -> registry.get(TodoListRepository.class).deleteBySession(session.id()));
        // On the store the runtime keeps todo lists in; made on first use, when the store is there.
        registry.provide(TodoListService.class, () -> new TodoListService(registry.get(TodoListRepository.class)));
        Supplier<TodoListService> service = registry.supplier(TodoListService.class);
        registry.contribute(PromptVariableProvider.class, (agent, session) ->
                TodoPromptVariable.of(service.get().load(session.id())));
        registry.after(SessionHook.TOOL_CALL, (invocation, output) -> {
            String tool = invocation.context().agent().toolNameOf(invocation.call().toolName());
            // Not after a failure, and not after the todo tools: their own result already shows the list.
            if (!(output instanceof ToolOutput.Completed done) || done.failed()
                    || TodoWriteTool.NAME.equals(tool) || TodoReadTool.NAME.equals(tool)) {
                return output;
            }
            TodoList list = service.get().load(invocation.context().session().id());
            return list.hasOpenItems()
                    ? ToolOutput.ok(done.text() + "\n\n" + hint(list)) : output;
        });
    }

    /** {@code _Open todos: 2 · Next: Find the tour dates_}: where the agent is in its plan. */
    static String hint(TodoList list) {
        long open = list.countByStatus(TodoStatus.PENDING) + list.countByStatus(TodoStatus.IN_PROGRESS);
        StringBuilder hint = new StringBuilder("_Open todos: ").append(open);
        nextOpen(list).ifPresent(next -> hint.append(" · Next: ").append(next.content()));
        return hint.append('_').toString();
    }

    /** The item in progress, else the first pending one. */
    private static java.util.Optional<TodoItem> nextOpen(TodoList list) {
        return list.items().stream().filter(item -> item.status() == TodoStatus.IN_PROGRESS).findFirst()
                .or(() -> list.items().stream().filter(item -> item.status() == TodoStatus.PENDING).findFirst());
    }
}
