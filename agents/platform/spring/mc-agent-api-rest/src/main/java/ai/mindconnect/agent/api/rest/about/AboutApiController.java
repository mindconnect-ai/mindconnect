package ai.mindconnect.agent.api.rest.about;

import java.util.Optional;

import ai.mindconnect.agent.api.service.about.AboutView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.info.GitProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** External REST API for what the running server is, for a signed-in caller's About dialog. */
@Tag(name = "About", description = "The build the server runs, with its changelog.")
@RestController
public class AboutApiController {

    private final AboutView about;

    public AboutApiController(Optional<BuildProperties> build, Optional<GitProperties> git) {
        this.about = AboutView.of(BuildInfoFactory.of(build, git));
    }

    @Operation(summary = "The build the server runs",
            description = "{version, builtAt, commit, branch, changelog}: `changelog` is the section of that "
                    + "version as Markdown. A field is absent where the build does not carry it. The version "
                    + "alone, without sign-in, is at /api/version.")
    @GetMapping("/api/about")
    public AboutView getAbout() {
        return about;
    }
}
