package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.agent.management.port.in.ManagementRuntime;

import java.util.Collection;
import java.util.List;

/** UI start: the services a UI cannot be built without, asked of the runtime once, every missing one named in one message. */
public final class RequiredServiceCheck {

    private RequiredServiceCheck() {
    }

    public static void requireAll(String uiName, ManagementRuntime runtime, Collection<Class<?>> requiredServices) {
        List<String> missingServices = requiredServices.stream()
                .filter(service -> runtime.find(service).isEmpty())
                .map(Class::getSimpleName)
                .toList();
        if (!missingServices.isEmpty()) {
            throw new IllegalStateException(uiName + " needs services no plugin provides: "
                    + String.join(", ", missingServices));
        }
    }
}
