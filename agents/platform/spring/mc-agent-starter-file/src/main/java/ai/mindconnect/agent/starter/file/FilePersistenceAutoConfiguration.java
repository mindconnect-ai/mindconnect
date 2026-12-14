package ai.mindconnect.agent.starter.file;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Import;

import ai.mindconnect.agent.starter.session.export.RuntimeExports;
import ai.mindconnect.agent.starter.session.setting.ConditionalOnPersistence;
import ai.mindconnect.plugin.setting.Persistence;

/**
 * File persistence for the agent runtime, the default
 * ({@code mindconnect.persistence.kind=file}, or nothing at all): everything under
 * {@code mindconnect.data.base-dir} (default {@code data}), one directory
 * per namespace. The stores on files choose themselves in the runtime; this starter brings them onto
 * the class path and hands the runtime's users to the application, so they are there before the
 * security configuration asks whether there are users.
 *
 * <p>It declares no scope, so a host without a per-request scope works in
 * {@code mindconnect.namespace}, which its start-up threads can work with too.
 */
@AutoConfiguration
@ConditionalOnPersistence(Persistence.FILE)
@Import(RuntimeExports.Users.class)
public class FilePersistenceAutoConfiguration {
}
