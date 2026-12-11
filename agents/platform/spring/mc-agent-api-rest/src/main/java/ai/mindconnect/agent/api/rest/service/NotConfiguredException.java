package ai.mindconnect.agent.api.rest.service;

/**
 * A service capability this host application does not have configured.
 * A runtime signal rather than a hard bean dependency, so every host boots
 * with the same controller set.
 */
public class NotConfiguredException extends IllegalStateException {
    public NotConfiguredException(String capability) {
        super(capability + " is not configured in this application");
    }
}
