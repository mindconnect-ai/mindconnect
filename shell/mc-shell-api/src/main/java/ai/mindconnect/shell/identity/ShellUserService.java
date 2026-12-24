package ai.mindconnect.shell.identity;

import ai.mindconnect.shell.contribution.ShellViewer;

import java.util.List;

/**
 * The people of an installation as the shell knows them: whoever signed in is recorded here, whichever application
 * they came for. A host that keeps its users elsewhere puts its own implementation in the place of the shell's.
 */
public interface ShellUserService {

    void recordSignIn(ShellViewer viewer, String email);

    List<ShellUser> users();
}
