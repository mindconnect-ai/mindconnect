package ai.mindconnect.agent.admin.ui.skill;

import ai.mindconnect.agent.admin.ui.route.SkillRoutes;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillSource;
import ai.mindconnect.ui.ext.markdown.UiMarkdown;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiDetail;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;


/**
 * One skill, read-only: what the model is told about it, and the
 * instructions it gets when it loads it. Edit and Delete only for a stored
 * skill — one read off disk is edited in its file.
 *
 * <p>Instructions render as Markdown in their own card: a detail field would
 * flatten them into one run-on paragraph.
 */
final class SkillDetailPage {

    private final Skill skill;

    public SkillDetailPage(Skill skill) {
        this.skill = skill;
    }

    private String id() {
        return "skill-detail-" + skill.id().value();
    }

    public UiPage render() {
        return UiPage.of("/admin/skills/" + skill.id().value(), content());
    }

    private UiNode content() {
        return UiStack.of(id() + "-page")
                .child(fields())
                .child(instructions());
    }

    /** What the model is told about the skill, and what can be done with it. */
    private UiDetail fields() {
        UiDetail detail = UiDetail.of(id(), skill.name())
                .field(UiField.text("name", "Name", skill.name()))
                .field(UiField.text("description", "Description", skill.description()))
                .field(UiField.text("group", "Group", skill.group()))
                .field(UiField.bool("enabled", "Enabled", skill.enabled()))
                .field(UiField.text("source", "Source", sourceLabel(skill)))
                .field(UiField.text("tools", "Tools it expects",
                        skill.tools().isEmpty() ? "—" : String.join(", ", skill.tools())));
        if (skill.directory() != null) {
            detail.field(UiField.text("directory", "Directory", skill.directory()));
        }
        if (skill.source() == SkillSource.MANAGED) {
            detail.action(UiAction.primary("edit", "Edit").icon("edit")
                            .onClick(SkillRoutes.editForm(skill.id().value())))
                    .action(UiAction.danger("delete", "Delete").icon("delete")
                            .confirm("Delete skill '" + skill.name() + "'?")
                            .onClick(SkillRoutes.delete(skill.id().value())));
        }
        return detail.link(UiLink.of("back", "/admin/skills", "← Back to Skills"));
    }

    private UiNode instructions() {
        return UiStack.of(id() + "-instructions")
                .child(UiMarkdown.of(id() + "-instructions-md",
                        "### Instructions\n_What the agent receives when it loads this skill._\n\n"
                                + skill.instructions()));
    }

    /** Where the skill comes from, and for a file one, what that means for editing. */
    static String sourceLabel(Skill skill) {
        return switch (skill.source()) {
            case MANAGED -> "this installation";
            case USER -> "the user's skills directory (read-only here — edit the file)";
            case PROJECT -> "a project's .mindconnect/skills (read-only here — edit the file)";
        };
    }
}
