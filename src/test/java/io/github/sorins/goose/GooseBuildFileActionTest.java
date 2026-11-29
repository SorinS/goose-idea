package io.github.sorins.goose;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Build 'file.goose' beside Run and Debug: on programs, not on other Goose files. */
public class GooseBuildFileActionTest extends BasePlatformTestCase {
    private Path dir;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        dir = Files.createTempDirectory("goose-build");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            // Deleted, and the VFS told: later tests share the project.
            FileUtil.delete(dir);
            LocalFileSystem.getInstance().refreshNioFiles(java.util.List.of(dir), false, true, null);
        } finally {
            super.tearDown();
        }
    }

    private AnActionEvent update(AnAction action, String name, String text) throws Exception {
        Path path = Files.writeString(dir.resolve(name), text);
        VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path);
        assertNotNull(file);
        AnActionEvent event = AnActionEvent.createEvent(SimpleDataContext.builder()
                .add(CommonDataKeys.PROJECT, getProject()).add(CommonDataKeys.VIRTUAL_FILE, file).build(),
                action.getTemplatePresentation().clone(), ActionPlaces.PROJECT_VIEW_POPUP, ActionUiKind.POPUP, null);
        ActionUtil.updateAction(action, event);
        return event;
    }

    public void testItSitsWithRunAndDebug() {
        DefaultActionGroup inner = (DefaultActionGroup) ActionManager.getInstance().getAction("RunContextGroupInner");
        AnAction build = ActionManager.getInstance().getAction("Goose.BuildFile");
        assertNotNull(build);
        java.util.List<String> ids = Arrays.stream(inner.getChildActionsOrStubs())
                .map(a -> ActionManager.getInstance().getId(a)).toList();
        assertTrue(ids.toString(), ids.contains("Goose.BuildFile"));
    }

    public void testItShowsOnProgramsOnly() throws Exception {
        AnAction build = ActionManager.getInstance().getAction("Goose.BuildFile");
        AnActionEvent program = update(build, "prog.goose", "import std;\n\nfn main() {\n    print(1);\n}\n");
        assertTrue(program.getPresentation().isEnabledAndVisible());
        assertEquals("Build 'prog.goose'", program.getPresentation().getText());
        AnActionEvent library = update(build, "lib.goose", "fn helper() -> i64 { 1 }\n");
        assertFalse(library.getPresentation().isEnabledAndVisible());
    }
}
