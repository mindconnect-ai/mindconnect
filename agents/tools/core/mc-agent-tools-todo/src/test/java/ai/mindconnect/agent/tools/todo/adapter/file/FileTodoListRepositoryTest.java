package ai.mindconnect.agent.tools.todo.adapter.file;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tools.todo.TodoList;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** The todo list shares the session's folder; deleting it last takes the folder along. */
class FileTodoListRepositoryTest {

    @TempDir
    Path directory;

    @Test
    void theLastFileOutOfTheSessionsFolderTakesTheFolder() throws Exception {
        var todos = new FileTodoListRepository(directory,
                new ObjectMapper().registerModule(new JavaTimeModule()), ScopeSupplier.withHome(new Namespace("test")));
        Path sessions = directory.resolve("test").resolve("sessions");
        todos.save(TodoList.empty(SessionId.of("s1")));
        todos.save(TodoList.empty(SessionId.of("s2")));
        Files.writeString(sessions.resolve("s2").resolve("runtime-session.json"), "{}");

        todos.deleteBySession(SessionId.of("s1"));
        todos.deleteBySession(SessionId.of("s2"));

        assertThat(sessions.resolve("s1")).doesNotExist();
        assertThat(sessions.resolve("s2")).isDirectory();
    }
}
