package ai.mindconnect.shell.demo.crm;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The contacts of the demo, kept in memory. */
public final class ContactRepository {

    private final Map<String, Contact> contacts = Collections.synchronizedMap(new LinkedHashMap<>());

    public void save(Contact contact) {
        contacts.put(contact.id(), contact);
    }

    public Optional<Contact> find(String id) {
        return Optional.ofNullable(contacts.get(id));
    }

    public List<Contact> all() {
        synchronized (contacts) {
            return List.copyOf(contacts.values());
        }
    }
}
