package io.github.sorins.goose.profile;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.ExecutionResult;
import com.intellij.execution.configurations.RunProfile;
import com.intellij.execution.configurations.RunProfileState;
import com.intellij.execution.configurations.RunnerSettings;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.execution.runners.GenericProgramRunner;
import com.intellij.execution.runners.RunContentBuilder;
import com.intellij.execution.ui.RunContentDescriptor;
import io.github.sorins.goose.run.GooseRunConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Runs a Goose run configuration's program run (not Check, Build or Generate C) under Profile. */
public final class GooseProfileRunner extends GenericProgramRunner<RunnerSettings> {
    @Override
    public @NotNull String getRunnerId() { return "GooseProfileRunner"; }

    @Override
    public boolean canRun(@NotNull String executorId, @NotNull RunProfile profile) {
        return GooseProfileExecutor.ID.equals(executorId) && profile instanceof GooseRunConfiguration c
                && c.isDebuggable();
    }

    @Override
    protected @Nullable RunContentDescriptor doExecute(@NotNull RunProfileState state, @NotNull ExecutionEnvironment env)
            throws ExecutionException {
        ExecutionResult result = state.execute(env.getExecutor(), this);
        if (result == null) return null;
        return new RunContentBuilder(result, env).showRunContent(env.getContentToReuse());
    }
}
