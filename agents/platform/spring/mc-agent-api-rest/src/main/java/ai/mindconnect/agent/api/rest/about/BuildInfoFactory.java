package ai.mindconnect.agent.api.rest.about;

import java.util.Optional;

import ai.mindconnect.agent.api.service.about.BuildInfo;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.info.GitProperties;

/** Reads what Spring Boot knows of the build into a {@link BuildInfo}, for the API and the admin UI alike. */
public final class BuildInfoFactory {

    private BuildInfoFactory() {
    }

    public static BuildInfo of(Optional<BuildProperties> build, Optional<GitProperties> git) {
        return new BuildInfo(build.map(BuildProperties::getVersion).orElse(null),
                build.map(BuildProperties::getTime).orElse(null),
                git.map(GitProperties::getShortCommitId).orElse(null),
                git.map(GitProperties::getBranch).orElse(null));
    }
}
