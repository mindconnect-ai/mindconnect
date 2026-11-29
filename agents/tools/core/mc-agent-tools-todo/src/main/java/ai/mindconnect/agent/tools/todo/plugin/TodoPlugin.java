package ai.mindconnect.agent.tools.todo.plugin;

import ai.mindconnect.agent.tools.todo.adapter.memory.InMemoryTodoListRepository;
import ai.mindconnect.agent.tools.todo.TodoContinuationAdvisor;
import ai.mindconnect.agent.tools.todo.TodoList;
import ai.mindconnect.agent.tools.todo.TodoListRepository;
import ai.mindconnect.agent.tools.todo.TodoListService;
import ai.mindconnect.agent.tools.todo.TodoPromptVariable;
import ai.mindconnect.agent.tools.todo.TodoReadTool;
import ai.mindconnect.agent.tools.todo.TodoWriteTool;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.session.api.domain.SessionHook;
import ai.mindconnect.agent.session.api.port.out.PromptVariableProvider;
import ai.mindconnect.agent.session.api.port.out.SessionCleanup;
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
            String tool = invocation.call().toolName();
            // Not after a failure, and not after the todo tools: their own result already shows the list.
            if (!(output instanceof ToolOutput.Completed done) || done.failed()
                    || TodoWriteTool.NAME.equals(tool) || TodoReadTool.NAME.equals(tool)) {
                return output;
            }
            TodoList list = service.get().load(invocation.context().session().id());
            return list.hasOpenItems()
                    ? ToolOutput.ok(done.text() + "\n\n" + TodoContinuationAdvisor.hint(list)) : output;
        });
    }
}
