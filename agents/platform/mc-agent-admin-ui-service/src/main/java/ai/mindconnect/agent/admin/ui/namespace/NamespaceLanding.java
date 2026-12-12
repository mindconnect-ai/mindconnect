package ai.mindconnect.agent.admin.ui.namespace;

import ai.mindconnect.agent.scope.Namespace;

import java.util.Objects;

/**
 * Where a switch, a namespace of one's own, a leave or a delete lands the user: in a namespace to enter — the web
 * layer makes it the browser session's and renders the whole shell again there — or on what the screen shows
 * instead, a page or a patch.
 *
 * @param entered the namespace to enter; null when {@code shown} is the answer
 * @param shown   what the screen shows; null when a namespace is entered
 */
public record NamespaceLanding(Namespace entered, Object shown) {

    /** The user works in {@code namespace} from now on; their remembered choice is already made. */
    public static NamespaceLanding enter(Namespace namespace) {
        return new NamespaceLanding(Objects.requireNonNull(namespace, "namespace"), null);
    }

    /** The user stays where they are and sees {@code shown}. */
    public static NamespaceLanding show(Object shown) {
        return new NamespaceLanding(null, Objects.requireNonNull(shown, "shown"));
    }
}
