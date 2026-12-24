package ai.mindconnect.shell.demo.crm;

import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiDetail;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiTable;
import ai.mindconnect.ui.model.UiTrigger;

import java.util.Map;

/** The contact screens: the list and one contact. They carry no frame; the shell puts it around them. */
@UiEndpoint(name = "Contact", value = ContactUiService.LIST)
public class ContactUiService {

    public static final String LIST = "/crm/contacts";

    private final ContactRepository contacts;

    public ContactUiService(ContactRepository contacts) {
        this.contacts = contacts;
    }

    @UiGet
    public UiPage list() {
        UiTable table = UiTable.of("contacts", "Contacts")
                .column(UiTable.Column.text("name", "Name"))
                .column(UiTable.Column.text("company", "Company"))
                .column(UiTable.Column.text("email", "E-mail"))
                .rowAction(UiAction.link("open", "Open").onClick(UiTrigger.go(LIST + "/{id}")));
        for (Contact contact : contacts.all()) {
            table.row(Map.of("id", contact.id(), "name", contact.name(), "company", contact.company(),
                    "email", contact.email()));
        }
        return UiPage.of(LIST, table);
    }

    @UiGet("/{id}")
    public UiResponse contact(String id) {
        return UiResponse.page(contacts.find(id).map(contact -> UiPage.of(LIST + "/" + contact.id(),
                UiDetail.of("contact", contact.name())
                        .field(UiField.text("company", "Company", contact.company()))
                        .field(UiField.text("email", "E-mail", contact.email())))));
    }
}
