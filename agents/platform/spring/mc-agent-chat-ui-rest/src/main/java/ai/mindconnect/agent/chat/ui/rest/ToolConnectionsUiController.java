package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.chat.ui.ChatConnections;
import ai.mindconnect.agent.chat.ui.component.ConnectionChips;
import ai.mindconnect.ui.model.UiPatch;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The check a tool picker asks for once it is open: the caller's accounts
 * behind the named groups, each tried out, as chips that replace the ones the
 * picker opened with. Serves the chat's Tools dialog and an agent's "Choose
 * tools" alike, since the chips are the same.
 */
@RestController
public class ToolConnectionsUiController {

    private final ConnectionChips chips;

    public ToolConnectionsUiController(ToolRegistry toolRegistry, ObjectProvider<ChatConnections> connections) {
        this.chips = new ConnectionChips(toolRegistry, connections.getIfAvailable(() -> ChatConnections.NONE));
    }

    @GetMapping(ConnectionChips.CHECK_URL)
    public ResponseEntity<UiPatch> check(@RequestParam(name = "group", required = false) List<String> groups,
                                         @CurrentUser UserId user) {
        return ResponseEntity.ok(chips.checked(user, groups == null ? List.of() : groups));
    }
}
