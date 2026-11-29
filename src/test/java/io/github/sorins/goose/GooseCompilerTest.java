package io.github.sorins.goose;

import io.github.sorins.goose.run.GooseRunConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

public class GooseCompilerTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static Path touch(Path p) throws IOException {
        Files.createDirectories(p.getParent());
        Files.writeString(p, "");
        return p;
    }

    @Test
    public void configuredPathIsResolvedAgainstTheProject() throws IOException {
        Path project = tmp.newFolder("project").toPath();
        Path compiler = touch(project.resolve("tools/goose"));
        assertEquals(compiler, GooseCompiler.find("tools/goose", project, "", null, false, Files::isRegularFile));
        assertEquals(compiler, GooseCompiler.find("${workspaceFolder}/tools/goose", project, "", null, false, Files::isRegularFile));
        assertEquals(compiler, GooseCompiler.find("$PROJECT_DIR$/tools/goose", project, "", null, false, Files::isRegularFile));
        assertNull(GooseCompiler.find("tools/missing", project, "", null, false, Files::isRegularFile));
    }

    @Test
    public void configuredCommandIsLookedUpOnPath() throws IOException {
        Path bin = tmp.newFolder("bin").toPath();
        Path compiler = touch(bin.resolve("goose-dev"));
        String path = "/nonexistent" + java.io.File.pathSeparator + bin;
        assertEquals(compiler, GooseCompiler.find("goose-dev", null, path, null, false, Files::isRegularFile));
    }

    @Test
    public void projectBuildComesBeforePath() throws IOException {
        Path project = tmp.newFolder("checkout").toPath();
        Path bin = tmp.newFolder("bin").toPath();
        touch(bin.resolve("goose"));
        Path debug = touch(project.resolve("build/Debug/goose"));
        assertEquals(debug, GooseCompiler.find("", project, bin.toString(), null, false, Files::isRegularFile));
        Path release = touch(project.resolve("build/Release/goose"));
        assertEquals(release, GooseCompiler.find("", project, bin.toString(), null, false, Files::isRegularFile));
        Path top = touch(project.resolve("goose"));
        assertEquals(top, GooseCompiler.find("", project, bin.toString(), null, false, Files::isRegularFile));
    }

    @Test
    public void pathComesBeforeLocalBin() throws IOException {
        Path home = tmp.newFolder("home").toPath();
        Path local = touch(home.resolve(".local/bin/goose"));
        Path bin = tmp.newFolder("bin").toPath();
        assertEquals(local, GooseCompiler.find("", null, bin.toString(), home, false, Files::isRegularFile));
        Path onPath = touch(bin.resolve("goose"));
        assertEquals(onPath, GooseCompiler.find("", null, bin.toString(), home, false, Files::isRegularFile));
    }

    @Test
    public void fallsBackToHomebrewAndUsrLocal() {
        Set<Path> exists = Set.of(Path.of("/usr/local/bin/goose"));
        assertEquals(Path.of("/usr/local/bin/goose"), GooseCompiler.find("", null, "", Path.of("/nohome"), false, exists::contains));
        assertNull(GooseCompiler.find("", null, "", Path.of("/nohome"), true, exists::contains));
    }

    @Test
    public void windowsLooksForExe() {
        Set<Path> exists = Set.of(Path.of("C:\\bin", "goose.exe"));
        assertEquals(Path.of("C:\\bin", "goose.exe").toAbsolutePath(),
                GooseCompiler.find("", null, "C:\\bin", null, true, exists::contains));
    }

    @Test
    public void lspArguments() {
        assertEquals(List.of("lsp"), GooseCompiler.lspArguments(null));
        assertEquals(List.of("lsp", "--stdlib", p("/s")), GooseCompiler.lspArguments(Path.of("/s")));
    }

    /** A path as the platform writes it ({@code \p\main.goose} on Windows). */
    private static String p(String path) {
        return Path.of(path).toString();
    }

    @Test
    public void actionArgumentsMirrorTheVsCodeExtension() {
        Path file = Path.of("/p/main.goose");
        Path stdlib = Path.of("/s");
        assertEquals(List.of("--stdlib", p("/s"), "--jit", p("/p/main.goose"), "--", "a", "b c"),
                GooseCompiler.actionArguments(GooseCompiler.Action.RUN, stdlib, file, null, List.of("a", "b c")));
        assertEquals(List.of("--jit", p("/p/main.goose")),
                GooseCompiler.actionArguments(GooseCompiler.Action.RUN, null, file, null, List.of()));
        assertEquals(List.of("check", "--stdlib", p("/s"), p("/p/main.goose")),
                GooseCompiler.actionArguments(GooseCompiler.Action.CHECK, stdlib, file, null, List.of("ignored")));
        assertEquals(List.of("build", p("/p/main.goose")),
                GooseCompiler.actionArguments(GooseCompiler.Action.BUILD, null, file, null, List.of()));
        assertEquals(List.of("-o", p("/p/main.c"), p("/p/main.goose")),
                GooseCompiler.actionArguments(GooseCompiler.Action.GENERATE_C, null, file, null, List.of()));
        assertEquals(List.of("build", "--stdlib", p("/s"), "-o", p("/out/main"), p("/p/main.goose")),
                GooseCompiler.buildArguments(stdlib, file, Path.of("/out/main")));
        assertEquals(List.of("build", "-o", p("/out/main.exe"), p("/p/main.goose")),
                GooseCompiler.buildArguments(null, file, Path.of("/out/main.exe")));
    }

    @Test
    public void onlyProgramRunsTakeOverTheToolbar() {
        assertTrue(io.github.sorins.goose.run.GooseRunner.selects(GooseCompiler.Action.RUN));
        assertTrue(io.github.sorins.goose.run.GooseRunner.selects(GooseCompiler.Action.BUILD_RUN));
        assertFalse(io.github.sorins.goose.run.GooseRunner.selects(GooseCompiler.Action.BUILD));
        assertFalse(io.github.sorins.goose.run.GooseRunner.selects(GooseCompiler.Action.CHECK));
        assertFalse(io.github.sorins.goose.run.GooseRunner.selects(GooseCompiler.Action.GENERATE_C));
    }

    @Test
    public void theJitsThreadLimitIsRecognized() {
        assertTrue(GooseCompiler.isJitThreadLimit("JIT mode does not support threads yet (TinyCC cannot place "
                + "thread-local storage in an in-memory run); compile with -o and a C compiler instead\n"));
        assertFalse(GooseCompiler.isJitThreadLimit("main.goose:3: error: unknown name x\n"));
        assertFalse(GooseCompiler.isJitThreadLimit(null));
    }

    @Test
    public void gooseFileNames() {
        assertTrue(GooseFiles.isGooseFileName("main.goose"));
        assertFalse(GooseFiles.isGooseFileName(".goose"));
        assertFalse(GooseFiles.isGooseFileName("main.goose.bak"));
        assertFalse(GooseFiles.isGooseFileName("goose"));
    }

    @Test
    public void runConfigurationNamesShowTheDirectory() {
        Path project = Path.of("/p");
        assertEquals("main.goose", GooseRunConfiguration.name(GooseCompiler.Action.RUN, project.resolve("main.goose"), project));
        assertEquals("handshake.goose (examples/tls)",
                GooseRunConfiguration.name(GooseCompiler.Action.RUN, project.resolve("examples/tls/handshake.goose"), project));
        assertEquals("Check Program handshake.goose (crypto/tls)",
                GooseRunConfiguration.name(GooseCompiler.Action.CHECK, project.resolve("crypto/tls/handshake.goose"), project));
        assertEquals("x.goose", GooseRunConfiguration.name(GooseCompiler.Action.RUN, Path.of("/elsewhere/x.goose"), project));
        assertEquals("Build and Run main.goose",
                GooseRunConfiguration.name(GooseCompiler.Action.BUILD_RUN, project.resolve("main.goose"), project));
    }
}
