package io.github.sorins.goose.debug;

import com.intellij.execution.CantRunException;
import com.intellij.execution.ExecutionException;
import com.intellij.execution.ExecutionResult;
import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.openapi.project.Project;
import com.intellij.platform.dap.DapBreakpointsDescription;
import com.intellij.platform.dap.DebugAdapterDescriptor;
import com.intellij.platform.dap.connection.CommandLineDebugAdapterHandle;
import com.intellij.platform.dap.connection.DebugAdapterHandle;
import io.github.sorins.goose.run.GooseRunConfiguration;
import io.github.sorins.goose.settings.GooseSettings;
import kotlin.coroutines.Continuation;
import kotlinx.coroutines.Job;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/**
 * Starts a Goose debug session: builds the program with {@code goose build
 * -g}, then starts the adapter (goose-dap or lldb-dap) over stdio. The
 * platform then sends {@code initialize} and the {@code launch} arguments
 * from {@link GooseDapLaunchArgumentsProvider}, and the adapter runs the
 * executable.
 * <p>
 * The build is here rather than in a before-launch task or the run state:
 * the platform calls {@link #launchDebugAdapter} on an IO thread, before its
 * request timeouts start, and only for Debug, so every Goose configuration
 * (saved, temporary or new) is built fresh for Debug and never for Run. A
 * failed build shows the compiler's output in the Run tool window and ends
 * the session before an adapter starts.
 */
public final class GooseDebugAdapterDescriptor extends DebugAdapterDescriptor<GooseDebugAdapterId> {
    private final Project project;

    public GooseDebugAdapterDescriptor(@NotNull Project project) {
        this.project = project;
    }

    @Override
    public @NotNull GooseDebugAdapterId getId() {
        return GooseDebugAdapterId.INSTANCE;
    }

    @Override
    public @NotNull DapBreakpointsDescription getBreakpointsDescription() {
        return breakpointsDescription(GooseLineBreakpointType.class, GooseRuntimeErrorBreakpointType.class);
    }

    /**
     * The experimental API's constructor changed: 2026.2 (262) takes the
     * source and exception breakpoint types, 2026.3 (263) adds a third, for
     * function breakpoints, whose default only Kotlin callers get. Goose has
     * no function breakpoints, so it is null there, which is that default.
     * The constructor is looked up rather than linked, so one build runs on
     * both.
     */
    static @NotNull DapBreakpointsDescription breakpointsDescription(@NotNull Class<?> source, @NotNull Class<?> exception) {
        try {
            try {
                return DapBreakpointsDescription.class.getConstructor(Class.class, Class.class, Class.class)
                        .newInstance(source, exception, null);
            } catch (NoSuchMethodException e) {
                return DapBreakpointsDescription.class.getConstructor(Class.class, Class.class)
                        .newInstance(source, exception);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("This IDE's DapBreakpointsDescription has no constructor Goose knows", e);
        }
    }

    /**
     * A Kotlin {@code suspend} function; this override never suspends, it
     * returns the handle (or throws) on the calling IO thread.
     */
    @Override
    public @Nullable Object launchDebugAdapter(@NotNull ExecutionEnvironment environment, @Nullable ExecutionResult executionResult,
                                               @NotNull String sessionId,
                                               @NotNull Continuation<? super DebugAdapterHandle> continuation) throws ExecutionException {
        if (!(environment.getRunProfile() instanceof GooseRunConfiguration configuration)) {
            throw new CantRunException("Not a Goose run configuration: " + environment.getRunProfile().getName());
        }
        GooseSettings settings = GooseSettings.getInstance(project);
        GooseDebugAdapter.Found adapter = settings.debugAdapter(project);
        if (adapter == null) {
            throw GooseDebugBuilder.fail(project, "No debug adapter found",
                    "Debugging Goose needs lldb-dap (on macOS it comes with the Command Line Tools: xcode-select --install; "
                            + "on Linux with the lldb or llvm packages) or goose-dap. Set its path (Adapter path, "
                            + "or lldb-dap path) in Settings | Languages &amp; Frameworks | Goose.", true);
        }
        Path lldbDap = adapter.kind() == GooseDebugAdapter.Kind.GOOSE_DAP ? settings.lldbDapForGooseDap(project) : null;
        // A set lldb-dap path that names nothing fails here, as it does for
        // lldb-dap, rather than goose-dap quietly starting another one.
        if (lldbDap == null && adapter.kind() == GooseDebugAdapter.Kind.GOOSE_DAP
                && !settings.getState().lldbDapPath.isBlank()) {
            throw GooseDebugBuilder.fail(project, "No lldb-dap found",
                    "The lldb-dap path (" + settings.getState().lldbDapPath + ") names no lldb-dap: a file that runs, "
                            + "or an LLVM directory with lldb-dap or lldb-vscode in it or in its bin. Fix or clear it in "
                            + "Settings | Languages &amp; Frameworks | Goose.", true);
        }
        Job job = continuation.getContext().get(Job.Key);
        GooseDebugBuilder.build(project, configuration, () -> job != null && !job.isActive());
        return new CommandLineDebugAdapterHandle(adapterCommandLine(adapter, lldbDap, configuration));
    }

    /**
     * The adapter's command line: the executable alone, speaking DAP on stdin
     * and stdout; for goose-dap, the lldb-dap it should start, when the
     * plugin has one to give ({@link GooseDebugAdapter#lldbDapForGooseDap}).
     */
    static @NotNull GeneralCommandLine adapterCommandLine(@NotNull GooseDebugAdapter.Found adapter, @Nullable Path lldbDap,
                                                          @NotNull GooseRunConfiguration configuration) {
        Path dir = configuration.workingDirectory();
        GeneralCommandLine commandLine = new GeneralCommandLine(adapter.path().toString())
                .withParentEnvironmentType(GeneralCommandLine.ParentEnvironmentType.CONSOLE)
                .withCharset(StandardCharsets.UTF_8)
                .withWorkDirectory(dir.toFile());
        if (adapter.kind() == GooseDebugAdapter.Kind.GOOSE_DAP && lldbDap != null) {
            commandLine.withEnvironment("GOOSE_DAP_LLDB_DAP", lldbDap.toString());
        }
        return commandLine;
    }
}
