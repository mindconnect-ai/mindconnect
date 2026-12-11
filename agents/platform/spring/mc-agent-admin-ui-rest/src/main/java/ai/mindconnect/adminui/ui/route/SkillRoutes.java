package ai.mindconnect.adminui.ui.route;

import ai.mindconnect.ui.model.UiTrigger;

import static ai.mindconnect.adminui.ui.route.RoutePath.segment;

/** The paths of the skill screens: the controller maps them, the screens' actions call them. */
public final class SkillRoutes {

    public static final String API = "/admin/api/skills";
    public static final String SEARCH = "/search";
    public static final String NEW = "/new";
    public static final String SKILL = "/{id}";
    public static final String EDIT = SKILL + "/edit";
    public static final String MARKDOWN = SKILL + "/markdown";

    private SkillRoutes() {
    }

    public static UiTrigger list() {
        return UiTrigger.api("GET", API);
    }

    /** The search of the list, with the form {@code formId} as the body. */
    public static UiTrigger search(String formId) {
        return UiTrigger.api("POST", API + SEARCH, formId);
    }

    /** Saves a new skill from the form {@code formId}. */
    public static UiTrigger create(String formId) {
        return UiTrigger.api("POST", API, formId);
    }

    public static UiTrigger detail(String skillId) {
        return UiTrigger.api("GET", skill(skillId));
    }

    public static UiTrigger editForm(String skillId) {
        return UiTrigger.api("GET", skill(skillId) + "/edit");
    }

    /** Saves the skill from the form {@code formId}. */
    public static UiTrigger update(String skillId, String formId) {
        return UiTrigger.api("PUT", skill(skillId), formId);
    }

    public static UiTrigger delete(String skillId) {
        return UiTrigger.api("DELETE", skill(skillId));
    }

    private static String skill(String skillId) {
        return API + "/" + segment(skillId);
    }
}
