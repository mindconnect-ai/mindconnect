package ai.mindconnect.agent.admin.ui.skill;

import ai.mindconnect.agent.admin.ui.route.SkillRoutes;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;


/**
 * Create/edit form for a stored skill ({@code null} for new). The description
 * is the one line the model sees before loading the skill, so its hint asks
 * for WHEN to use it.
 */
final class SkillFormPage {

    private final Skill skill;

    public SkillFormPage(Skill skill) {
        this.skill = skill;
    }

    private String id() {
        return skill == null ? "skill-new" : "skill-" + skill.id().value();
    }

    public UiPage render() {
        return UiPage.of(skill == null ? "/admin/skills/new" : "/admin/skills/" + skill.id().value() + "/edit", content());
    }

    private UiNode content() {
        boolean isNew = skill == null;

        var header = UiList.of(id() + "-header",
                        isNew ? "New Skill" : "Edit Skill: " + skill.name())
                .icon("graduation-cap");

        var form = UiForm.of(id(), null)
                .field(UiField.text("name", "Name", isNew ? null : skill.name())
                        .asEditable().asRequired()
                        .placeholder("weekly-report")
                        .hint("What the model names in the skill tool: lower-case letters, "
                                + "digits and dashes"))
                // The save is refused if the skill was saved since this version.
                .field(UiField.hidden("version",
                        isNew || skill.version() == null ? "0" : skill.version().toString()))
                .field(UiField.text("group", "Group", isNew ? null : skill.group())
                        .asEditable()
                        .placeholder(Skill.GENERAL)
                        .hint("Whose skill it is — \"office\" for the mail assistant's rules. A rubric "
                                + "for this list and a filter for the skills tools, never a permission"))
                .field(UiField.text("description", "Description", isNew ? null : skill.description())
                        .asEditable().asRequired()
                        .placeholder("Use when writing the weekly status report for a customer")
                        .hint("The one line the model decides on — say WHEN to reach for this "
                                + "skill. It is in the prompt from the first token; the "
                                + "instructions below are not"))
                .field(UiField.textarea("instructions", "Instructions",
                                isNew ? null : skill.instructions())
                        .asEditable().asRequired()
                        .hint("Markdown, handed over whole when the model loads the skill. "
                                + "Write it as long as the work needs — it costs nothing until "
                                + "it is used"))
                .field(UiField.text("tools", "Tools it expects",
                                isNew ? null : String.join(", ", skill.tools()))
                        .asEditable()
                        .placeholder("file_read, vector_search")
                        .hint("Named to the model when the skill is loaded. This grants nothing: "
                                + "the agent's own tools still decide what it may call"))
                .field(UiField.bool("enabled", "Enabled", isNew || skill.enabled())
                        .asEditable()
                        .hint("A skill switched off is offered to no agent, and stays here"))
                .action(UiAction.primary("save", "Save").icon("save")
                        .onClick(isNew
                                ? SkillRoutes.create(id())
                                : SkillRoutes.update(id(), skill.id().value())))
                .action(UiAction.secondary("cancel", "Cancel").icon("cancel")
                        .onClick(isNew
                                ? SkillRoutes.list()
                                : SkillRoutes.detail(skill.id().value())))
                .link(UiLink.of("back", "/admin/skills", "← Back to Skills"));

        return UiStack.of(id() + "-page").child(header).child(form);
    }
}
