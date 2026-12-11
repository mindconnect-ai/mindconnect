package ai.mindconnect.adminui.ui.component;

import ai.mindconnect.agent.session.directory.UserPath;
import java.nio.file.Path;
import ai.mindconnect.adminui.ui.controller.SkillUiController;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillSource;
import ai.mindconnect.chatui.ui.UiComponent;
import ai.mindconnect.ui.ext.markdown.UiMarkdown;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiDetail;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;

/**
 * One skill, read-only: what the model is told about it, and the
 * instructions it gets when it loads it. Edit and Delete only for a stored
 * skill — one read off disk is edited in its file.
 *
 * <p>Instructions render as Markdown in their own card: a detail field would
 * flatten them into one run-on paragraph.
 */
public final class SkillDetailComponent implements UiComponent {

    private final Skill skill;

    public SkillDetailComponent(Skill skill) {
        this.skill = skill;
    }

    @Override
    public String id() {
        return "skill-detail-" + skill.id().value();
    }

    @Override
    public UiNode render() {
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
                .field(UiField.text("source", "Source", sourceLabel(skill)));
        location(skill).ifPresent(where -> detail.field(UiField.text("directory", "Location", where)));
        detail.field(UiField.text("tools", "Tools it expects",
                skill.tools().isEmpty() ? "—" : String.join(", ", skill.tools())));
        if (skill.source() == SkillSource.MANAGED) {
            detail.action(UiAction.primary("edit", "Edit").icon("edit")
                            .onClick(trigger(on(SkillUiController.class).editForm(skill.id().value()))))
                    .action(UiAction.danger("delete", "Delete").icon("delete")
                            .confirm("Delete skill '" + skill.name() + "'?")
                            .onClick(trigger(on(SkillUiController.class).delete(skill.id().value(), null))));
        }
        return detail.link(UiLink.of("back", "/admin/skills", "← Back to Skills"));
    }

    private UiNode instructions() {
        return UiStack.of(id() + "-instructions")
                .child(UiMarkdown.of(id() + "-instructions-md",
                        "### Instructions\n_What the agent receives when it loads this skill._\n\n"
                                + skill.instructions()));
    }

    /**
     * Where a skill read off disk lies, as its owner knows the place ({@code ~/…}), never as a path of the
     * server; empty for a stored skill. Only what is shown: the skill keeps its directory as it is.
     */
    static java.util.Optional<String> location(Skill skill) {
        return java.util.Optional.ofNullable(skill.directory()).map(directory -> UserPath.shown(Path.of(directory)));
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
