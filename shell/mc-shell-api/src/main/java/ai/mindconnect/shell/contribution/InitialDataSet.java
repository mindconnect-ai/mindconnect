package ai.mindconnect.shell.contribution;

import ai.mindconnect.initialdata.InitialDataInstaller;

import java.util.Objects;

/** The entries a module bundles on the class path ({@code classpath*:initial-data/contacts/*.properties}) and how one of them is installed. */
public record InitialDataSet(String locationPattern, InitialDataInstaller installer) {

    public InitialDataSet {
        Objects.requireNonNull(locationPattern, "locationPattern");
        Objects.requireNonNull(installer, "installer");
    }
}
