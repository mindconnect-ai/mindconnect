package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiTrigger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.BASE;
import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.browseUrl;
import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.pickUrl;

/** Workflow admin UI: the dialog that picks a file or directory for a path parameter of the run form; directories navigate, files pick, and the current directory is pickable too. */
final class FileBrowserDialogComponent {

    private FileBrowserDialogComponent() {
    }

    static UiPatch render(String wf, String param, RunFileBrowser browser, String dir) throws IOException {
        Path current = browser.resolveDirectory(dir);
        String rel = browser.relativize(current);

        UiList list = UiList.of("browse-list", rel.isEmpty() ? "(base directory)" : rel);
        if (!current.equals(browser.base())) {
            String parent = browser.relativize(current.getParent());
            list.item(UiList.Item.of("up", "⬆️  ..")
                    .onClick(UiTrigger.api("GET", browseUrl(wf, param, parent))));
        }
        for (Path entry : browser.visibleEntriesDirectoriesFirst(current)) {
            String name = entry.getFileName().toString();
            String entryRel = browser.relativize(entry);
            boolean isDir = Files.isDirectory(entry);
            list.item(UiList.Item.of("e-" + name, (isDir ? "📁 " : "📄 ") + name)
                    .onClick(isDir
                            ? UiTrigger.api("GET", browseUrl(wf, param, entryRel))
                            : UiTrigger.api("GET", pickUrl(wf, param, entryRel))));
        }

        UiStack body = UiStack.of("browse-body").gap(8)
                .child(list)
                .child(UiAction.primary("pick-dir", "Use this directory").icon("check")
                        .dispatch("GET", pickUrl(wf, param, rel)))
                .child(UiAction.secondary("cancel-browse", "Cancel").icon("cancel")
                        .dispatch("POST", BASE + "/close-dialog"));
        return WorkflowDialogComponent.open("Choose — " + param, body);
    }
}
