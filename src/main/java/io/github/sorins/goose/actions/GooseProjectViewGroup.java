package io.github.sorins.goose.actions;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.project.DumbAware;
import io.github.sorins.goose.GooseFiles;
import org.jetbrains.annotations.NotNull;

/** The Project view's Goose submenu, shown on .goose files only. */
public final class GooseProjectViewGroup extends DefaultActionGroup implements DumbAware {
    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void update(@NotNull AnActionEvent e) {
        e.getPresentation().setEnabledAndVisible(GooseFiles.isGooseFile(e.getData(CommonDataKeys.VIRTUAL_FILE)));
    }
}
