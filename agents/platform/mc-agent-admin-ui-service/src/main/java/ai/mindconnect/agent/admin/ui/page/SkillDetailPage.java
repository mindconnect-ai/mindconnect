package ai.mindconnect.agent.admin.ui.page;

import ai.mindconnect.agent.admin.ui.AdminPage;
import ai.mindconnect.agent.admin.ui.component.SkillDetailComponent;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.ui.model.UiPage;

/** Read-only detail page for one skill. */
public final class SkillDetailPage extends AdminPage {

    private final Skill skill;

    public SkillDetailPage(Skill skill) {
        this.skill = skill;
    }

    @Override
    public UiPage render() {
        return UiPage.of("/admin/skills/" + skill.id().value(),
                new SkillDetailComponent(skill).render());
    }
}
