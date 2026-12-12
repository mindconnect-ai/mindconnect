package ai.mindconnect.agent.admin.ui.skill;

import ai.mindconnect.agent.admin.ui.route.SkillRoutes;
import ai.mindconnect.agent.session.directory.UserPath;
import java.nio.file.Path;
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
 * Skills screen: one skill, read-only, with what the model is told and its instructions as
 * Markdown.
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
        return UiPage.of(SkillListPage.NAVIGATE + "/" + skill.id().value(), content());
    }

    private UiNode content() {
        return UiStack.of(id() + "-page")
                .child(fields())
                .child(instructions());
    }

    private UiDetail fields() {
        UiDetail detail = UiDetail.of(id(), skill.name())
                .field(UiField.text("name", "Name", skill.name()))
                .field(UiField.text("description", "Description", skill.description()))
                .field(UiField.text("group", "Group", skill.group()))
                .field(UiField.bool("enabled", "Enabled", skill.enabled()))
                .field(UiField.text("source", "Source", sourceLabel(skill)));
        location(skill).ifPresent(where -> detail.field(UiField.text("directory", "Location", where)));
        detail.field(UiField.text("tools", "Tools it expects",
                skill.tools().isEmpty() ? "—" : String.join(", ", skill.tools())));
        if (skill.source() == SkillSource.MANAGED) {
            detail.action(UiAction.primary("edit", "Edit").icon("edit")
                            .onClick(SkillRoutes.editForm(skill.id().value())))
                    .action(UiAction.danger("delete", "Delete").icon("delete")
                            .confirm("Delete skill '" + skill.name() + "'?")
                            .onClick(SkillRoutes.delete(skill.id().value())));
        }
        return detail.link(UiLink.of("back", SkillListPage.NAVIGATE, "← Back to Skills"));
    }

    private UiNode instructions() {
        return UiStack.of(id() + "-instructions")
                .child(UiMarkdown.of(id() + "-instructions-md",
                        "### Instructions\n_What the agent receives when it loads this skill._\n\n"
                                + skill.instructions()));
    }

    static java.util.Optional<String> location(Skill skill) {
        return java.util.Optional.ofNullable(skill.directory()).map(directory -> UserPath.shown(Path.of(directory)));
    }

    static String sourceLabel(Skill skill) {
        return switch (skill.source()) {
            case MANAGED -> "this installation";
            case USER -> "the user's skills directory (read-only here — edit the file)";
            case PROJECT -> "a project's .mindconnect/skills (read-only here — edit the file)";
        };
    }
}
