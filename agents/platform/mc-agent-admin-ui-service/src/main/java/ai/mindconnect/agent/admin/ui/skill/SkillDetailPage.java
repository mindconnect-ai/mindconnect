package ai.mindconnect.agent.admin.ui.skill;

import ai.mindconnect.agent.admin.ui.common.AdminPage;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.ui.model.UiPage;

/** Read-only detail page for one skill. */
final class SkillDetailPage extends AdminPage {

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
