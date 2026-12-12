package ai.mindconnect.agent.admin.ui.component;

/** Opens the component's package-private helpers to the tests of the UI services. */
public final class UserMemoryComponentAccess {

    private UserMemoryComponentAccess() {}

    public static String hardBreaks(String text) {
        return UserMemoryComponent.hardBreaks(text);
    }
}
