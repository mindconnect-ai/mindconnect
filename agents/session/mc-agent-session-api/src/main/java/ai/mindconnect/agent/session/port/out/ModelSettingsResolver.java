package ai.mindconnect.agent.session.port.out;

import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.session.domain.Session;

/**
 * The layers of model settings that lie below the request, the session and
 * the agent: a user's, a project's, the default of the installation. A
 * harness reads them from settings files, a server from its configuration.
 * Contributed; the resolvers' layers are laid over each other in their order
 * ({@code Ordered}, else as installed), the first strongest: one at
 * {@code Ordered.LAST} is the weakest, as the runtime's default model is.
 */
public interface ModelSettingsResolver {

    /** The layers for this session, strongest first; empty when there are none. */
    List<ModelSettings> layers(Session session);

    /**
     * The settings a call for this session runs with: {@code own} laid over every resolver's layers, so
     * a turn and the runtime's own work beside it (a title, a summary) end up on the same model.
     */
    static ModelSettings effective(ModelSettings own, Session session, List<ModelSettingsResolver> resolvers) {
        List<ModelSettings> layers = new ArrayList<>(List.of(own));
        resolvers.forEach(resolver -> layers.addAll(resolver.layers(session)));
        ModelSettings effective = ModelSettings.NONE;
        for (ModelSettings layer : layers.reversed()) {
            effective = layer.over(effective);
        }
        return effective;
    }
}
