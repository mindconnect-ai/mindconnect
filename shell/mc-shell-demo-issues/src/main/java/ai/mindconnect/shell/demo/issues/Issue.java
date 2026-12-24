package ai.mindconnect.shell.demo.issues;

import ai.mindconnect.shell.contribution.ShellSubject;

import java.util.Optional;

/** An issue, and the subject of another module it is about, if it is about one. */
public record Issue(String id, String title, Optional<ShellSubject> about) {
}
