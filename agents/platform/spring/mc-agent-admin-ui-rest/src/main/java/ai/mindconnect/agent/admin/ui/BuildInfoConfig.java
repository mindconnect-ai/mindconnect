package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.admin.ui.shell.BuildInfo;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.info.GitProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Optional;

/** Reads what this build is from the jar's build-info and git.properties; an IDE run has neither. */
@Configuration(proxyBeanMethods = false)
public class BuildInfoConfig {

    @Bean
    BuildInfo buildInfo(Optional<BuildProperties> build, Optional<GitProperties> git) {
        return new BuildInfo(build.map(BuildProperties::getVersion).orElse(null),
                build.map(BuildProperties::getTime).orElse(null),
                git.map(GitProperties::getShortCommitId).orElse(null),
                git.map(GitProperties::getBranch).orElse(null));
    }
}
