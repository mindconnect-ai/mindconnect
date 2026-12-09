package ai.mindconnect.arch;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.core.importer.Location;

/**
 * The demos are held to no rule of this area: a demo shows how things fit together, nobody builds on
 * it, and Spring is fine there. Leaves their classes out of every ArchUnit rule, and names their
 * directory for the POM rules; the modules page and the BOM still list them.
 */
final class DoNotIncludeDemos implements ImportOption {

    /** Where the demo modules of this area lie, relative to the repository root. */
    static final String DIRECTORY = "agents/demo";

    @Override
    public boolean includes(Location location) {
        return !location.contains("/" + DIRECTORY + "/");
    }
}
