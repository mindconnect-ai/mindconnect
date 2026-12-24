package ai.mindconnect.shell.starter;

import ai.mindconnect.shell.contribution.ShellViewer;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Tells a script whom its token stands for, so it can check the token before it relies on it. */
@RestController
class ShellViewerController {

    static final String PATH = "/api/shell/viewer";

    @GetMapping(PATH)
    ShellViewer viewer(Authentication caller) {
        return ShellViewerResolver.viewerOf(caller).orElseThrow();
    }
}
