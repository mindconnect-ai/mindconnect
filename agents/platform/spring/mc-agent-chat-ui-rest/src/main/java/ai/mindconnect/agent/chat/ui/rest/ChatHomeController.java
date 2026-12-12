package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.chat.ui.session.ChatSessionUiService;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Chat UI on Spring: forwards the chat's home with a trailing slash to the one without, since a UI endpoint takes
 * both for the same path.
 */
@Controller
public class ChatHomeController {

    @GetMapping(ChatSessionUiService.API + "/")
    public String homeWithSlash() {
        return "forward:" + ChatSessionUiService.API;
    }
}
