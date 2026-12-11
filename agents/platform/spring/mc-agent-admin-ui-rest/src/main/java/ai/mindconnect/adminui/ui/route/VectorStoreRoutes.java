package ai.mindconnect.adminui.ui.route;

import ai.mindconnect.ui.model.UiTrigger;

import static ai.mindconnect.adminui.ui.route.RoutePath.query;
import static ai.mindconnect.adminui.ui.route.RoutePath.segment;

/**
 * The paths of the vector stores screen and its tabs — stores, templates, indexes, files: the controllers map them,
 * the screens call them. {@link RoutePath#ROW_ID} for the name or id of a table row.
 */
public final class VectorStoreRoutes {

    public static final String PAGE = "/admin/vector-stores";
    public static final String HEADER = "/header";
    public static final String STORES = "/stores";
    public static final String NEW_STORE = STORES + "/new";
    public static final String STORE = STORES + "/{name}";
    public static final String ENTRIES_TABLE = STORE + "/entries/table";
    public static final String SEARCH_ENTRIES = STORE + "/entries/search";
    public static final String CHUNKS_TABLE = STORE + "/chunks/table";
    public static final String SEARCH_CHUNKS = STORE + "/chunks/search";
    public static final String UPLOAD = STORE + "/upload";
    public static final String SEARCH = STORE + "/search";
    public static final String STORE_FILES = STORE + "/files";

    public static final String TEMPLATES = PAGE + "/templates";
    public static final String INDEXES = PAGE + "/indexes";
    /** A template or an index, under {@link #TEMPLATES} or {@link #INDEXES}. */
    public static final String NAMED = "/{name}";
    public static final String NEW = "/new";
    public static final String EDIT = NAMED + "/edit";
    public static final String KIND_FIELDS = "/kind-fields";

    public static final String FILES = PAGE + "/files";
    public static final String FILE = "/{id}";
    public static final String FILE_CONTENT = FILE + "/content";
    public static final String FILE_USAGE = FILE + "/usage";
    public static final String FILE_UPLOAD = "/upload";

    private VectorStoreRoutes() {
    }

    public static UiTrigger list() {
        return UiTrigger.api("GET", PAGE);
    }

    /** The screen's header with the action of the tab {@code tab}. */
    public static UiTrigger header(String tab) {
        return UiTrigger.api("GET", PAGE + HEADER + "?tab=" + query(tab));
    }

    public static UiTrigger newStore() {
        return UiTrigger.api("GET", PAGE + NEW_STORE);
    }

    /** Creates a store from the form {@code formId}. */
    public static UiTrigger createStore(String formId) {
        return UiTrigger.api("POST", PAGE + STORES, formId);
    }

    public static UiTrigger store(String name) {
        return UiTrigger.api("GET", storePath(name));
    }

    public static UiTrigger deleteStore(String name) {
        return UiTrigger.api("DELETE", storePath(name));
    }

    public static UiTrigger newTemplate() {
        return UiTrigger.api("GET", TEMPLATES + NEW);
    }

    public static UiTrigger editTemplate(String name) {
        return UiTrigger.api("GET", TEMPLATES + "/" + segment(name) + "/edit");
    }

    /** Saves the template from the form {@code formId}. */
    public static UiTrigger saveTemplate(String formId) {
        return UiTrigger.api("POST", TEMPLATES, formId);
    }

    public static UiTrigger deleteTemplate(String name) {
        return UiTrigger.api("DELETE", TEMPLATES + "/" + segment(name));
    }

    public static UiTrigger newIndex() {
        return UiTrigger.api("GET", INDEXES + NEW);
    }

    public static UiTrigger editIndex(String name) {
        return UiTrigger.api("GET", INDEXES + "/" + segment(name) + "/edit");
    }

    /** Saves the index from the form {@code formId}. */
    public static UiTrigger saveIndex(String formId) {
        return UiTrigger.api("POST", INDEXES, formId);
    }

    /** The fields of the kind and database chosen in the form {@code formId}. */
    public static UiTrigger indexKindFields(String formId) {
        return UiTrigger.api("POST", INDEXES + KIND_FIELDS, formId);
    }

    public static UiTrigger deleteIndex(String name) {
        return UiTrigger.api("DELETE", INDEXES + "/" + segment(name));
    }

    /** Where the file is used, as a dialog. */
    public static UiTrigger fileUsage(String id) {
        return UiTrigger.api("GET", file(id) + "/usage");
    }

    /** The file's bytes, in a tab of their own. */
    public static UiTrigger fileContent(String id) {
        return UiTrigger.openInTab(file(id) + "/content");
    }

    public static UiTrigger deleteFile(String id) {
        return UiTrigger.api("DELETE", file(id));
    }

    private static String storePath(String name) {
        return PAGE + STORES + "/" + segment(name);
    }

    private static String file(String id) {
        return FILES + "/" + segment(id);
    }
}
