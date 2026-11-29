package io.github.sorins.goose.run;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.execution.process.KillableColoredProcessHandler;
import com.intellij.execution.process.ProcessEvent;
import com.intellij.execution.process.ProcessHandler;
import com.intellij.execution.process.ProcessListener;
import com.intellij.execution.process.ProcessOutputTypes;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.Key;
import io.github.sorins.goose.GooseCompiler;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A program run, in one Run tab: Run with JIT ({@code goose --jit}), and
 * when goose says its JIT cannot run the program's threads, Build and Run
 * instead: {@code goose build -o} an executable in the IDE's system
 * directory, then that executable with the program's arguments. Each step
 * is a process of its own; their output, and the console's input, go
 * through this handler.
 */
final class GooseRunProcessHandler extends ProcessHandler {
    /** The command lines of a run, made when they are needed. */
    interface Steps {
        GeneralCommandLine jit() throws ExecutionException;

        GeneralCommandLine build() throws ExecutionException;

        GeneralCommandLine program() throws ExecutionException;

        Path executable();
    }

    private final Steps steps;
    private final boolean jitFirst;
    private final Object lock = new Object();
    private ProcessHandler current;
    private boolean stopped;

    GooseRunProcessHandler(@NotNull Steps steps, boolean jitFirst) {
        this.steps = steps;
        this.jitFirst = jitFirst;
    }

    @Override
    public void startNotify() {
        super.startNotify();
        ApplicationManager.getApplication().executeOnPooledThread(this::run);
    }

    private void run() {
        int code;
        try {
            if (jitFirst) {
                StringBuilder output = new StringBuilder();
                code = step(steps.jit(), output);
                if (code == 0 || stopped() || !GooseCompiler.isJitThreadLimit(output.toString())) {
                    notifyProcessTerminated(code);
                    return;
                }
                notifyTextAvailable("The program starts threads, which goose's JIT cannot run: building it instead.\n",
                        ProcessOutputTypes.SYSTEM);
            }
            Files.createDirectories(steps.executable().getParent());
            code = step(steps.build(), null);
            if (code == 0 && !stopped()) code = step(steps.program(), null);
        } catch (ExecutionException | IOException e) {
            notifyTextAvailable(e.getMessage() + "\n", ProcessOutputTypes.STDERR);
            code = -1;
        }
        notifyProcessTerminated(code);
    }

    /** Runs one command line to its end, passing its output on (and into {@code output}, when given). */
    private int step(GeneralCommandLine commandLine, @Nullable StringBuilder output) throws ExecutionException {
        KillableColoredProcessHandler handler = new KillableColoredProcessHandler(commandLine);
        handler.addProcessListener(new ProcessListener() {
            @Override
            public void onTextAvailable(@NotNull ProcessEvent event, @NotNull Key outputType) {
                notifyTextAvailable(event.getText(), outputType);
                if (output != null && output.length() < 16384) output.append(event.getText());
            }
        });
        synchronized (lock) {
            if (stopped) return -1;
            current = handler;
        }
        handler.startNotify();
        handler.waitFor();
        Integer code = handler.getExitCode();
        return code == null ? -1 : code;
    }

    private boolean stopped() {
        synchronized (lock) {
            return stopped;
        }
    }

    private void stop() {
        ProcessHandler running;
        synchronized (lock) {
            stopped = true;
            running = current;
        }
        if (running != null) running.destroyProcess();
    }

    @Override
    protected void destroyProcessImpl() {
        stop();
    }

    @Override
    protected void detachProcessImpl() {
        stop();
    }

    @Override
    public boolean detachIsDefault() {
        return false;
    }

    /** The console's input, to the step that is running. */
    @Override
    public @Nullable OutputStream getProcessInput() {
        return new OutputStream() {
            private @Nullable OutputStream target() {
                synchronized (lock) {
                    return current == null ? null : current.getProcessInput();
                }
            }

            @Override
            public void write(int b) throws IOException {
                OutputStream target = target();
                if (target != null) target.write(b);
            }

            @Override
            public void write(byte @NotNull [] b, int off, int len) throws IOException {
                OutputStream target = target();
                if (target != null) target.write(b, off, len);
            }

            @Override
            public void flush() throws IOException {
                OutputStream target = target();
                if (target != null) target.flush();
            }
        };
    }
}
