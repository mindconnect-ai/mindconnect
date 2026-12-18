package ai.mindconnect.agent.tool.port.out;

/**
 * Base for a provider whose tool works on one service of the runtime: without the service the tool is
 * not offered, which is no error, since most runtimes go without.
 *
 * @param <S> the service the tool works on
 */
public abstract class ServiceToolProvider<S> implements ToolProvider {

    private final Class<S> serviceType;
    private final String installedBy;
    private S service;

    /** @param installedBy what installs the service, named when the tool is unavailable */
    protected ServiceToolProvider(Class<S> serviceType, String installedBy) {
        this.serviceType = serviceType;
        this.installedBy = installedBy;
    }

    @Override
    public void bind(ToolEnvironment env) {
        this.service = env.find(serviceType).orElse(null);
    }

    @Override
    public boolean isAvailable() {
        return service != null;
    }

    @Override
    public String unavailableBecause() {
        return "the runtime has no " + serviceType.getSimpleName() + "; " + installedBy + " installs it";
    }

    /** The service bound; {@code null} before {@link #bind} or without one. */
    protected S service() {
        return service;
    }
}
