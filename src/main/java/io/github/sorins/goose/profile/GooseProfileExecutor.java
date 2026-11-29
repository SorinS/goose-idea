package io.github.sorins.goose.profile;

import com.intellij.execution.Executor;
import com.intellij.execution.ExecutorRegistry;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.util.IconLoader;
import com.intellij.openapi.wm.ToolWindowId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;

/**
 * Profile: runs a Goose program under goose-pprof, which builds it with its
 * sampler and writes a CPU profile beside the source. It shows beside Run and
 * Debug, for Goose run configurations alone ({@link GooseProfileRunner}).
 */
public final class GooseProfileExecutor extends Executor {
    public static final String ID = "GooseProfile";

    public static Executor getInstance() {
        return ExecutorRegistry.getInstance().getExecutorById(ID);
    }

    @Override
    public @NotNull String getToolWindowId() { return ToolWindowId.RUN; }

    @Override
    public @NotNull Icon getToolWindowIcon() { return AllIcons.Actions.Profile; }

    @Override
    public @NotNull Icon getIcon() { return AllIcons.Actions.Profile; }

    @Override
    public @Nullable Icon getDisabledIcon() { return IconLoader.getDisabledIcon(getIcon()); }

    @Override
    public String getDescription() { return "Profile the Goose program's CPU time with goose-pprof"; }

    @Override
    public @NotNull String getActionName() { return "Profile"; }

    @Override
    public @NotNull String getId() { return ID; }

    @Override
    public @NotNull String getStartActionText() { return "Profile"; }

    @Override
    public @Nullable String getContextActionId() { return "GooseProfileContext"; }

    @Override
    public @Nullable String getHelpId() { return null; }
}
