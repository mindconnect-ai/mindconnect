package ai.mindconnect.agent.starter.namespace;

import ai.mindconnect.namespace.port.out.NamespacePurge;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * A deleted namespace is cleared from the vector stores: its rows in indexes of a
 * database of their own are removed, its indexes forgotten. The application's
 * database and the namespace's directory are cleared by the namespace purge
 * itself. The stores know no namespaces of the installation, so the purge is
 * contributed here, beside the MCP gateway's.
 */
@AutoConfiguration
public class VectorStorePurgeAutoConfiguration {

    /** Asks for the stores when a namespace goes, so a host without them still starts. */
    @Bean
    NamespacePurge vectorStorePurge(ObjectProvider<VectorStoreService> stores) {
        return namespace -> stores.ifAvailable(service -> service.purge(namespace));
    }
}
