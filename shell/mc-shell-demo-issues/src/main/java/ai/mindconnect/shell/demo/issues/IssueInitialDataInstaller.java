package ai.mindconnect.shell.demo.issues;

import ai.mindconnect.initialdata.InitialData;
import ai.mindconnect.initialdata.InitialDataInstaller;
import ai.mindconnect.shell.contribution.ShellSubject;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import java.util.Properties;

/** Installs a bundled issue, a properties file named after its id. */
final class IssueInitialDataInstaller implements InitialDataInstaller {

    private final IssueRepository issues;

    IssueInitialDataInstaller(IssueRepository issues) {
        this.issues = issues;
    }

    @Override
    public boolean exists(String id) {
        return issues.find(id).isPresent();
    }

    @Override
    public void install(String id, InitialData entry) throws IOException {
        Properties bundled = new Properties();
        try (InputStream in = entry.open()) {
            bundled.load(in);
        }
        Optional<ShellSubject> about = Optional.ofNullable(bundled.getProperty("subjectType"))
                .map(type -> new ShellSubject(type, bundled.getProperty("subjectId")));
        issues.save(new Issue(id, bundled.getProperty("title"), about));
    }
}
