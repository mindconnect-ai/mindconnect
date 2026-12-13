package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.ui.model.UiNode;

/**
 * Shared by chat and admin UI: a building block bound to a domain model, configured by its with*()
 * setters and rendered per request.
 */
public interface UiComponent {

    String id();

    UiNode render();
}
