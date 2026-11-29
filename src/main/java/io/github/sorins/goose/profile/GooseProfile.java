package io.github.sorins.goose.profile;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.RunContentExecutor;
import com.intellij.execution.configurations.CommandLineState;
import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.execution.process.KillableColoredProcessHandler;
import com.intellij.execution.process.ProcessEvent;
import com.intellij.execution.process.ProcessHandler;
import com.intellij.execution.process.ProcessListener;
import com.intellij.execution.process.ProcessTerminatedListener;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.execution.util.ExecUtil;
import com.intellij.ide.BrowserUtil;
import com.intellij.ide.actions.RevealFileAction;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import io.github.sorins.goose.GooseProfiler;
import io.github.sorins.goose.run.GooseConsoleFilter;
import io.github.sorins.goose.run.GooseRunConfiguration;
import io.github.sorins.goose.settings.GooseSettings;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Profile's run: {@code goose-pprof record [-no-inline] -o <stem>.gsprof file.goose -- args},
 * in the configuration's working directory and environment, with the
 * plugin's compiler as {@code $GOOSE} (which every goose-pprof reads; its
 * {@code -goose} flag came in 0.1.1). goose-pprof builds the program with its sampler, runs it,
 * writes the profile beside the source and prints its top functions, which
 * {@link GooseProfileFilter} links to their definitions. When it ends, a
 * notification offers the call tree and a flame graph.
 */
public final class GooseProfile {
    private GooseProfile() {}

    static final String NOT_FOUND = "goose-pprof not found; install goose-profiler and set it in "
            + "Settings | Languages & Frameworks | Goose";

    public static @NotNull CommandLineState state(@NotNull GooseRunConfiguration configuration,
                                                  @NotNull ExecutionEnvironment environment) {
        Project project = configuration.getProject();
        Path profile = GooseProfiler.profileFor(configuration.programFile());
        CommandLineState state = new CommandLineState(environment) {
            @Override
            protected @NotNull ProcessHandler startProcess() throws ExecutionException {
                long started = System.currentTimeMillis();
                KillableColoredProcessHandler handler = new KillableColoredProcessHandler(commandLine(configuration, profile));
                ProcessTerminatedListener.attach(handler);
                handler.addProcessListener(new ProcessListener() {
                    @Override
                    public void processTerminated(@NotNull ProcessEvent event) {
                        try {
                            if (Files.getLastModifiedTime(profile).toMillis() + 2000 >= started) written(project, profile);
                        } catch (IOException ignored) {
                            // No profile: the build or the run failed, and said so.
                        }
                    }
                });
                return handler;
            }
        };
        state.addConsoleFilters(new GooseConsoleFilter(project), new GooseProfileFilter(project));
        return state;
    }

    static @NotNull GeneralCommandLine commandLine(@NotNull GooseRunConfiguration configuration, @NotNull Path profile)
            throws ExecutionException {
        Project project = configuration.getProject();
        GooseSettings settings = GooseSettings.getInstance(project);
        Path profiler = settings.profiler(project);
        if (profiler == null) throw new ExecutionException(NOT_FOUND);
        Path compiler = settings.compiler(project);
        if (compiler == null) throw new ExecutionException("Goose compiler not found; set it in Settings | Languages & Frameworks | Goose");
        GeneralCommandLine commandLine = new GeneralCommandLine(profiler.toString())
                .withParameters(recordArguments(profile, configuration.programFile(), settings.getState().profileNoInline,
                        configuration.programArguments()))
                .withParentEnvironmentType(GeneralCommandLine.ParentEnvironmentType.CONSOLE)
                .withCharset(StandardCharsets.UTF_8)
                .withWorkDirectory(configuration.workingDirectory().toFile());
        commandLine.withEnvironment(configuration.environment());
        commandLine.withEnvironment("GOOSE", compiler.toString());
        // goose-pprof's build takes no --stdlib; the compiler reads GOOSE_STDLIB.
        Path stdlib = settings.stdlib(project);
        if (stdlib != null) commandLine.withEnvironment("GOOSE_STDLIB", stdlib.toString());
        return commandLine;
    }

    /** {@code record [-no-inline] -o profile file [-- args]}. */
    static @NotNull List<String> recordArguments(@NotNull Path profile, @NotNull Path file, boolean noInline,
                                                 @NotNull List<String> programArgs) {
        List<String> args = new ArrayList<>(List.of("record"));
        if (noInline) args.add("-no-inline");
        args.addAll(List.of("-o", profile.toString(), file.toString()));
        if (!programArgs.isEmpty()) {
            args.add("--");
            args.addAll(programArgs);
        }
        return args;
    }

    private static void written(Project project, Path profile) {
        Notification notification = NotificationGroupManager.getInstance().getNotificationGroup("Goose")
                .createNotification("Profile written", profile.getFileName().toString(), NotificationType.INFORMATION);
        notification.addAction(NotificationAction.createSimple("Call tree", () -> report(project, profile, "tree")));
        notification.addAction(NotificationAction.createSimple("Top by cumulative time",
                () -> report(project, profile, "top", "-cum", "-n", "40")));
        notification.addAction(NotificationAction.createSimple("Flame graph (speedscope)", () -> flameGraph(project, profile)));
        notification.notify(project);
    }

    /** A goose-pprof report of the profile in a Run tab of its own, its functions linked. */
    static void report(Project project, Path profile, String... args) {
        Path profiler = GooseSettings.getInstance(project).profiler(project);
        if (profiler == null) return;
        List<String> all = new ArrayList<>(List.of(args));
        all.add(profile.toString());
        try {
            KillableColoredProcessHandler handler = new KillableColoredProcessHandler(
                    new GeneralCommandLine(profiler.toString()).withParameters(all).withCharset(StandardCharsets.UTF_8));
            new RunContentExecutor(project, handler)
                    .withTitle("goose-pprof " + args[0] + " " + profile.getFileName())
                    .withFilter(new GooseProfileFilter(project))
                    .withActivateToolWindow(true)
                    .run();
        } catch (ExecutionException e) {
            NotificationGroupManager.getInstance().getNotificationGroup("Goose")
                    .createNotification("goose-pprof failed", e.getMessage(), NotificationType.ERROR).notify(project);
        }
    }

    /**
     * speedscope's JSON beside the profile, then speedscope.app in the
     * browser, which opens a file dropped on it (it cannot be handed a local
     * file), and the file in the system's file manager.
     */
    static void flameGraph(Project project, Path profile) {
        Path profiler = GooseSettings.getInstance(project).profiler(project);
        if (profiler == null) return;
        String name = profile.getFileName().toString();
        Path json = profile.resolveSibling(name.substring(0, name.length() - ".gsprof".length()) + ".speedscope.json");
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                var output = ExecUtil.execAndGetOutput(new GeneralCommandLine(profiler.toString(), "speedscope",
                        profile.toString()).withCharset(StandardCharsets.UTF_8), 60000);
                if (output.getExitCode() != 0) throw new IOException(output.getStderr());
                Files.writeString(json, output.getStdout(), StandardCharsets.UTF_8);
            } catch (ExecutionException | IOException e) {
                ApplicationManager.getApplication().invokeLater(() -> NotificationGroupManager.getInstance()
                        .getNotificationGroup("Goose")
                        .createNotification("goose-pprof speedscope failed", String.valueOf(e.getMessage()),
                                NotificationType.ERROR).notify(project));
                return;
            }
            ApplicationManager.getApplication().invokeLater(() -> {
                NotificationGroupManager.getInstance().getNotificationGroup("Goose")
                        .createNotification("Flame graph", "Drop " + json.getFileName()
                                + " onto speedscope.app in the browser.", NotificationType.INFORMATION)
                        .notify(project);
                BrowserUtil.browse("https://www.speedscope.app/");
                RevealFileAction.openFile(json);
            });
        });
    }
}
