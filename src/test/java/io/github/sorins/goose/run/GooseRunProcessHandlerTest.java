package io.github.sorins.goose.run;

import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.execution.process.ProcessEvent;
import com.intellij.execution.process.ProcessListener;
import com.intellij.openapi.util.Key;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import io.github.sorins.goose.GooseCompiler;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * A run's steps, with shell commands standing in for goose: the JIT run,
 * the build when the JIT cannot run threads, and the program.
 */
public class GooseRunProcessHandlerTest extends BasePlatformTestCase {
    private static GeneralCommandLine sh(String script) {
        return new GeneralCommandLine("/bin/sh", "-c", script);
    }

    private record Fake(String jitScript, String buildScript, String programScript, Path executable)
            implements GooseRunProcessHandler.Steps {
        @Override public GeneralCommandLine jit() { return sh(jitScript); }
        @Override public GeneralCommandLine build() { return sh(buildScript); }
        @Override public GeneralCommandLine program() { return sh(programScript); }
    }

    private record Result(int code, String output) {}

    private Result run(GooseRunProcessHandler.Steps steps, boolean jitFirst) {
        GooseRunProcessHandler handler = new GooseRunProcessHandler(steps, jitFirst);
        List<String> output = new ArrayList<>();
        handler.addProcessListener(new ProcessListener() {
            @Override
            public void onTextAvailable(@NotNull ProcessEvent event, @NotNull Key outputType) {
                synchronized (output) { output.add(event.getText()); }
            }
        });
        handler.startNotify();
        // Minutes: goose's first build with a toolchain compiles its runtime.
        assertTrue("the run did not end", handler.waitFor(300000));
        Integer code = handler.getExitCode();
        synchronized (output) { return new Result(code == null ? -1 : code, String.join("", output)); }
    }

    private Path dir;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        dir = java.nio.file.Files.createTempDirectory("goose-run");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            com.intellij.openapi.util.io.FileUtil.delete(dir);
        } finally {
            super.tearDown();
        }
    }

    private Path executable() {
        return dir.resolve("out").resolve("prog");
    }

    public void testAJitRunIsAllWhenItWorks() {
        if (GooseCompiler.isWindows()) return;
        Result r = run(new Fake("echo jit ran; exit 3", "echo BUILT", "echo PROGRAM", executable()), true);
        assertEquals(3, r.code());
        assertTrue(r.output(), r.output().contains("jit ran"));
        assertFalse(r.output(), r.output().contains("BUILT") || r.output().contains("PROGRAM"));
    }

    public void testThreadsTheJitCannotRunAreBuiltAndRun() {
        if (GooseCompiler.isWindows()) return;
        Result r = run(new Fake("echo '" + GooseCompiler.JIT_NO_THREADS + " yet (TinyCC ...)' >&2; exit 1",
                "echo BUILT", "echo PROGRAM; exit 7", executable()), true);
        assertEquals(7, r.code());
        assertTrue(r.output(), r.output().indexOf("BUILT") < r.output().indexOf("PROGRAM"));
        assertTrue(r.output(), r.output().contains("building it instead"));
    }

    public void testOtherJitErrorsEndTheRun() {
        if (GooseCompiler.isWindows()) return;
        Result r = run(new Fake("echo 'x.goose:1: error: no main' >&2; exit 1", "echo BUILT", "echo PROGRAM",
                executable()), true);
        assertEquals(1, r.code());
        assertFalse(r.output(), r.output().contains("BUILT"));
    }

    /** With a real goose (-PgooseCompiler): a program with a thread_fn, which its JIT refuses, still runs. */
    public void testAProgramWithThreadsRunsWithGoose() throws Exception {
        String goose = System.getProperty("goose.compiler", "");
        if (goose.isEmpty()) return;
        Path source = java.nio.file.Files.writeString(dir.resolve("threads.goose"), """
                import std;
                thread_fn worker(n: i64) { print("worker ", n); }
                fn main() {
                    let t = thread_spawn(worker, 7);
                    thread_wait(t);
                    print("main done");
                }
                """);
        Path exe = dir.resolve("out").resolve(GooseCompiler.isWindows() ? "threads.exe" : "threads");
        GooseRunProcessHandler.Steps steps = new GooseRunProcessHandler.Steps() {
            @Override public GeneralCommandLine jit() {
                return new GeneralCommandLine(goose, "--jit", source.toString()).withWorkDirectory(dir.toFile());
            }
            @Override public GeneralCommandLine build() {
                return new GeneralCommandLine(goose).withParameters(GooseCompiler.buildArguments(null, source, exe))
                        .withWorkDirectory(dir.toFile());
            }
            @Override public GeneralCommandLine program() {
                return new GeneralCommandLine(exe.toString()).withWorkDirectory(dir.toFile());
            }
            @Override public Path executable() { return exe; }
        };
        Result r = run(steps, true);
        assertTrue(r.output(), r.output().contains(GooseCompiler.JIT_NO_THREADS));
        assertEquals(r.output(), 0, r.code());
        assertTrue(r.output(), r.output().contains("worker 7") && r.output().contains("main done"));
    }

    public void testBuildAndRunStopsAtAFailedBuild() {
        if (GooseCompiler.isWindows()) return;
        Result r = run(new Fake("echo JIT", "echo 'build failed' >&2; exit 2", "echo PROGRAM", executable()), false);
        assertEquals(2, r.code());
        assertFalse(r.output(), r.output().contains("JIT") || r.output().contains("PROGRAM"));
        Result ok = run(new Fake("echo JIT", "true", "echo PROGRAM", executable()), false);
        assertEquals(0, ok.code());
        assertTrue(ok.output(), ok.output().contains("PROGRAM"));
    }
}
