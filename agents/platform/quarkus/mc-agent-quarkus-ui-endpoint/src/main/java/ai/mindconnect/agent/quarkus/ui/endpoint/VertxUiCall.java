package ai.mindconnect.agent.quarkus.ui.endpoint;

/** The rest of one call to a route: the interceptors still to come, the endpoint and the writing of its answer. */
@FunctionalInterface
public interface VertxUiCall {

    void proceed() throws Exception;
}
