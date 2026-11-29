package io.github.sorins.goose.actions;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import io.github.sorins.goose.GooseCompiler;
import io.github.sorins.goose.GooseFiles;
import io.github.sorins.goose.lsp.GoosePackageRoots;
import io.github.sorins.goose.run.GooseRunLineMarkerContributor;
import io.github.sorins.goose.run.GooseRunner;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;

/**
 * Build 'file.goose', beside Run and Debug in the Project view's and the
 * editor's right-click menus: {@code goose build} of that file, the
 * executable next to the source. Shown on programs only: a Goose file with
 * {@code fn main} that is not a module of the project's package.
 */
public final class GooseBuildFileAction extends DumbAwareAction {
    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void update(@NotNull AnActionEvent e) {
        VirtualFile file = program(e);
        e.getPresentation().setEnabledAndVisible(file != null);
        if (file != null) e.getPresentation().setText("Build '" + file.getName() + "'", false);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        VirtualFile file = program(e);
        if (project != null && file != null) GooseRunner.run(project, file, GooseCompiler.Action.BUILD, false);
    }

    private static @Nullable VirtualFile program(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        VirtualFile file = e.getData(CommonDataKeys.VIRTUAL_FILE);
        if (project == null || !GooseFiles.isGooseFile(file) || !file.isInLocalFileSystem()) return null;
        if (GoosePackageRoots.getInstance(project).moduleOf(file) != null) return null;
        return GooseRunLineMarkerContributor.hasMain(text(file)) ? file : null;
    }

    /** The file as the editor has it (unsaved edits included), else as on disk. */
    private static @NotNull CharSequence text(@NotNull VirtualFile file) {
        Document document = FileDocumentManager.getInstance().getCachedDocument(file);
        if (document != null) return document.getImmutableCharSequence();
        try {
            return VfsUtilCore.loadText(file);
        } catch (IOException e) {
            return "";
        }
    }
}
