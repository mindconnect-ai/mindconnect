package ai.mindconnect.shell.demo.crm;

import ai.mindconnect.initialdata.InitialData;
import ai.mindconnect.initialdata.InitialDataInstaller;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/** Installs a bundled contact, a properties file named after its id. */
final class ContactInitialDataInstaller implements InitialDataInstaller {

    private final ContactRepository contacts;

    ContactInitialDataInstaller(ContactRepository contacts) {
        this.contacts = contacts;
    }

    @Override
    public boolean exists(String id) {
        return contacts.find(id).isPresent();
    }

    @Override
    public void install(String id, InitialData entry) throws IOException {
        Properties bundled = new Properties();
        try (InputStream in = entry.open()) {
            bundled.load(in);
        }
        contacts.save(new Contact(id, bundled.getProperty("name"), bundled.getProperty("company"),
                bundled.getProperty("email")));
    }
}
