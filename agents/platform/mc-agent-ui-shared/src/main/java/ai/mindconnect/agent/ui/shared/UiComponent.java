package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.ui.model.UiNode;

/**
 * A UI building block bound to a domain model, built per request and
 * configured by its {@code with*()} setters before {@link #render()}.
 */
public interface UiComponent {

    /** Must match the id on the root node of {@link #render()}: patches target it. */
    String id();

    UiNode render();
}
