package io.github.sorins.goose.debug;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import io.github.sorins.goose.GooseCompiler;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

/** Adapter discovery, launch arguments and the debug build's command line, without the platform. */
public class GooseDebugAdapterTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static Path touch(Path p) throws IOException {
        Files.createDirectories(p.getParent());
        Files.writeString(p, "");
        return p;
    }

    private static GooseDebugAdapter.Found find(GooseDebugAdapter.Kind kind, String configured, Path compiler, String path,
                                                GooseDebugAdapter.Os os, Set<Path> present) {
        return GooseDebugAdapter.find(kind, configured, "", null, compiler, path, null, os, present::contains, () -> null);
    }

    @Test
    public void autoPrefersGooseDapBesideTheCompiler() throws IOException {
        Path bin = tmp.newFolder("bin").toPath();
        Path compiler = touch(bin.resolve("goose"));
        Path gooseDap = touch(bin.resolve("goose-dap"));
        Set<Path> present = Set.of(compiler, gooseDap, GooseDebugAdapter.MAC_CLT_LLDB_DAP);
        GooseDebugAdapter.Found found = find(GooseDebugAdapter.Kind.AUTO, "", compiler, "", GooseDebugAdapter.Os.MAC, present);
        assertEquals(new GooseDebugAdapter.Found(GooseDebugAdapter.Kind.GOOSE_DAP, gooseDap), found);
        // lldb-dap asked for by kind wins over a goose-dap that is present.
        found = find(GooseDebugAdapter.Kind.LLDB_DAP, "", compiler, "", GooseDebugAdapter.Os.MAC, present);
        assertEquals(new GooseDebugAdapter.Found(GooseDebugAdapter.Kind.LLDB_DAP, GooseDebugAdapter.MAC_CLT_LLDB_DAP), found);
    }

    @Test
    public void autoFallsBackToTheCommandLineToolsLldbDapOnMac() {
        GooseDebugAdapter.Found found = find(GooseDebugAdapter.Kind.AUTO, "", null, "", GooseDebugAdapter.Os.MAC,
                Set.of(GooseDebugAdapter.MAC_CLT_LLDB_DAP));
        assertEquals(new GooseDebugAdapter.Found(GooseDebugAdapter.Kind.LLDB_DAP, GooseDebugAdapter.MAC_CLT_LLDB_DAP), found);
        assertNull(find(GooseDebugAdapter.Kind.GOOSE_DAP, "", null, "", GooseDebugAdapter.Os.MAC,
                Set.of(GooseDebugAdapter.MAC_CLT_LLDB_DAP)));
    }

    @Test
    public void xcrunIsAskedLastOnMac() {
        Path xcode = Path.of("/Applications/Xcode-beta.app/Contents/Developer/usr/bin/lldb-dap");
        GooseDebugAdapter.Found found = GooseDebugAdapter.find(GooseDebugAdapter.Kind.AUTO, "", "", null, null, "", null,
                GooseDebugAdapter.Os.MAC, Set.of(xcode)::contains, () -> xcode);
        assertEquals(xcode, found.path());
    }

    @Test
    public void linuxFindsLldbVscodeAndVersionedLldbDapOnPath() throws IOException {
        Path a = tmp.newFolder("a").toPath();
        Path b = tmp.newFolder("b").toPath();
        Path vscode = touch(a.resolve("lldb-vscode"));
        String path = a + File.pathSeparator + b;
        assertEquals(vscode, find(GooseDebugAdapter.Kind.LLDB_DAP, "", null, path, GooseDebugAdapter.Os.LINUX,
                Set.of(vscode)).path());
        Path v18 = touch(a.resolve("lldb-dap-18"));
        Path v19 = touch(b.resolve("lldb-dap-19"));
        assertEquals(v19, find(GooseDebugAdapter.Kind.LLDB_DAP, "", null, path, GooseDebugAdapter.Os.LINUX,
                Set.of(v18, v19)).path());
    }

    @Test
    public void windowsLooksForExeOnPathAndInLlvm() throws IOException {
        Path bin = tmp.newFolder("llvm").toPath();
        Path exe = touch(bin.resolve("lldb-dap.exe"));
        assertEquals(exe, find(GooseDebugAdapter.Kind.AUTO, "", null, bin.toString(), GooseDebugAdapter.Os.WINDOWS,
                Set.of(exe)).path());
        Path llvm = Path.of("C:\\Program Files\\LLVM\\bin\\lldb-dap.exe");
        assertEquals(llvm, find(GooseDebugAdapter.Kind.AUTO, "", null, "", GooseDebugAdapter.Os.WINDOWS, Set.of(llvm)).path());
    }

    @Test
    public void configuredPathIsUsedAndItsNameGivesTheKind() throws IOException {
        Path dap = touch(tmp.getRoot().toPath().resolve("tools/goose-dap"));
        Path lldb = touch(tmp.getRoot().toPath().resolve("tools/lldb-dap"));
        Set<Path> present = Set.of(dap, lldb);
        assertEquals(new GooseDebugAdapter.Found(GooseDebugAdapter.Kind.GOOSE_DAP, dap),
                find(GooseDebugAdapter.Kind.AUTO, dap.toString(), null, "", GooseDebugAdapter.Os.MAC, present));
        assertEquals(new GooseDebugAdapter.Found(GooseDebugAdapter.Kind.LLDB_DAP, lldb),
                find(GooseDebugAdapter.Kind.AUTO, lldb.toString(), null, "", GooseDebugAdapter.Os.MAC, present));
        // A kind chosen explicitly holds whatever the file is called.
        assertEquals(GooseDebugAdapter.Kind.GOOSE_DAP,
                find(GooseDebugAdapter.Kind.GOOSE_DAP, lldb.toString(), null, "", GooseDebugAdapter.Os.MAC, present).kind());
        assertNull(find(GooseDebugAdapter.Kind.AUTO, "/no/such/lldb-dap", null, "", GooseDebugAdapter.Os.MAC, present));
        // A bare name is a command on PATH.
        assertEquals(lldb, find(GooseDebugAdapter.Kind.AUTO, "lldb-dap", null, lldb.getParent().toString(),
                GooseDebugAdapter.Os.MAC, present).path());
    }

    @Test
    public void kindParsesStoredNames() {
        assertEquals(GooseDebugAdapter.Kind.AUTO, GooseDebugAdapter.Kind.parse(""));
        assertEquals(GooseDebugAdapter.Kind.AUTO, GooseDebugAdapter.Kind.parse("nonsense"));
        assertEquals(GooseDebugAdapter.Kind.LLDB_DAP, GooseDebugAdapter.Kind.parse("LLDB_DAP"));
    }

    @Test
    public void lldbDapLaunchImportsTheFormattersAndBreaksOnRuntimeErrors() {
        Map<String, String> env = new LinkedHashMap<>();
        env.put("A", "1");
        env.put("B", "x y");
        Path script = Path.of("/plugins/goose idea/lldb/goose_lldb.py");
        Map<String, Object> args = GooseDebugAdapter.launchArguments(GooseDebugAdapter.Kind.LLDB_DAP,
                Path.of("/sys/goose/area-1234"), Path.of("/work"), List.of("one", "two words"), env, script, true);
        assertEquals(Path.of("/sys/goose/area-1234").toString(), args.get("program"));
        assertEquals(List.of("one", "two words"), args.get("args"));
        assertEquals(Path.of("/work").toString(), args.get("cwd"));
        assertEquals(List.of("A=1", "B=x y"), args.get("env"));
        assertEquals(false, args.get("stopOnEntry"));
        assertEquals(List.of(GooseDebugAdapter.importCommand(script)), args.get("initCommands"));
        assertTrue(GooseDebugAdapter.importCommand(script).endsWith("goose_lldb.py\""));
        assertEquals(List.of("breakpoint set --name gs_abort"), args.get("preRunCommands"));

        args = GooseDebugAdapter.launchArguments(GooseDebugAdapter.Kind.LLDB_DAP, Path.of("/p"), null, List.of(), Map.of(),
                null, false);
        assertFalse(args.containsKey("env"));
        assertFalse(args.containsKey("cwd"));
        assertFalse(args.containsKey("initCommands"));
        assertFalse(args.containsKey("preRunCommands"));
    }

    @Test
    public void gooseDapLaunchLeavesFormattersAndRuntimeErrorsToTheProxy() {
        Map<String, Object> args = GooseDebugAdapter.launchArguments(GooseDebugAdapter.Kind.GOOSE_DAP, Path.of("/p"),
                Path.of("/w"), List.of("a"), Map.of(), Path.of("/x/goose_lldb.py"), true);
        assertEquals(Path.of("/p").toString(), args.get("program"));
        assertEquals(List.of("a"), args.get("args"));
        assertFalse(args.containsKey("initCommands"));
        assertFalse(args.containsKey("preRunCommands"));
        assertEquals(true, args.get("stopOnRuntimeError"));
        args = GooseDebugAdapter.launchArguments(GooseDebugAdapter.Kind.GOOSE_DAP, Path.of("/p"),
                Path.of("/w"), List.of(), Map.of(), null, false);
        assertEquals(false, args.get("stopOnRuntimeError"));
    }

    private static Path forGooseDap(String configured, String path, GooseDebugAdapter.Os os, Map<String, String> env,
                                    Set<Path> present) {
        return GooseDebugAdapter.lldbDapForGooseDap(configured, null, path, os, env::get, present::contains, () -> null);
    }

    @Test
    public void gooseDapIsToldOfTheLldbDapThePluginFinds() throws IOException {
        Map<String, String> none = Map.of();
        // Windows: LLVM's install, which goose-dap's PATH search misses.
        Path llvm = Path.of("C:\\Program Files\\LLVM\\bin\\lldb-dap.exe");
        assertEquals(llvm, forGooseDap("", "", GooseDebugAdapter.Os.WINDOWS, none, Set.of(llvm)));
        // macOS without Homebrew: the Command Line Tools', which older goose-dap builds miss.
        assertEquals(GooseDebugAdapter.MAC_CLT_LLDB_DAP, forGooseDap("", "", GooseDebugAdapter.Os.MAC, none,
                Set.of(GooseDebugAdapter.MAC_CLT_LLDB_DAP)));
        // Linux: what is on PATH, a versioned one included.
        Path bin = tmp.newFolder("usr-bin").toPath();
        Path v18 = touch(bin.resolve("lldb-dap-18"));
        assertEquals(v18, forGooseDap("", bin.toString(), GooseDebugAdapter.Os.LINUX, none, Set.of(v18)));
        // Nothing found: goose-dap makes its own choice.
        assertNull(forGooseDap("", "", GooseDebugAdapter.Os.LINUX, none, Set.of()));
        assertNull(forGooseDap("", "", GooseDebugAdapter.Os.WINDOWS, none, Set.of()));
    }

    @Test
    public void theSettingComesBeforeTheEnvironmentWhichComesBeforeTheSearch() throws IOException {
        Path mine = touch(tmp.getRoot().toPath().resolve("llvm/bin/lldb-dap"));
        Set<Path> present = Set.of(mine, GooseDebugAdapter.MAC_CLT_LLDB_DAP);
        Map<String, String> named = Map.of("LLDB_DAP", "/elsewhere/lldb-dap");
        assertEquals(mine, forGooseDap(mine.toString(), "", GooseDebugAdapter.Os.MAC, named, present));
        // The environment over the search: goose-dap reads it itself.
        assertNull(forGooseDap("", "", GooseDebugAdapter.Os.MAC, named, present));
        assertNull(forGooseDap("", "", GooseDebugAdapter.Os.WINDOWS, Map.of("GOOSE_DAP_LLDB_DAP", "D:\\llvm\\lldb-dap.exe"),
                Set.of(Path.of("C:\\Program Files\\LLVM\\bin\\lldb-dap.exe"))));
        assertEquals("GOOSE_DAP_LLDB_DAP", GooseDebugAdapter.lldbDapVariable(
                Map.of("GOOSE_DAP_LLDB_DAP", "a", "LLDB_DAP", "b")::get));
        assertNull(GooseDebugAdapter.lldbDapVariable(Map.of("LLDB_DAP", "")::get));
        // A setting naming nothing usable is not passed over for the search.
        assertNull(forGooseDap("/no/such/lldb-dap", "", GooseDebugAdapter.Os.MAC, Map.of(), present));
    }

    @Test
    public void lldbDapPathIsUsedForLldbDapAndNotPassedOver() throws IOException {
        Path mine = touch(tmp.getRoot().toPath().resolve("tools/lldb-dap"));
        Set<Path> present = Set.of(mine, GooseDebugAdapter.MAC_CLT_LLDB_DAP);
        GooseDebugAdapter.Found found = GooseDebugAdapter.find(GooseDebugAdapter.Kind.LLDB_DAP, "", mine.toString(), null,
                null, "", null, GooseDebugAdapter.Os.MAC, present::contains, () -> null);
        assertEquals(new GooseDebugAdapter.Found(GooseDebugAdapter.Kind.LLDB_DAP, mine), found);
        // Auto with no goose-dap falls back to it too.
        found = GooseDebugAdapter.find(GooseDebugAdapter.Kind.AUTO, "", mine.toString(), null, null, "", null,
                GooseDebugAdapter.Os.MAC, present::contains, () -> null);
        assertEquals(mine, found.path());
        // Not usable: not found, though the Command Line Tools have one.
        assertNull(GooseDebugAdapter.find(GooseDebugAdapter.Kind.LLDB_DAP, "", "/no/such/lldb-dap", null, null, "", null,
                GooseDebugAdapter.Os.MAC, present::contains, () -> null));
        // Relative to the project, with ${workspaceFolder}, and a bare name on PATH.
        Path project = tmp.getRoot().toPath();
        assertEquals(mine, GooseDebugAdapter.lldbDap("tools/lldb-dap", project, "", GooseDebugAdapter.Os.LINUX,
                present::contains, null));
        assertEquals(mine, GooseDebugAdapter.lldbDap("${workspaceFolder}/tools/lldb-dap", project, "",
                GooseDebugAdapter.Os.LINUX, present::contains, null));
        assertEquals(mine, GooseDebugAdapter.lldbDap("lldb-dap", null, mine.getParent().toString(),
                GooseDebugAdapter.Os.LINUX, present::contains, null));
        // An Adapter path still wins: it is the lldb-dap.
        Path other = touch(tmp.getRoot().toPath().resolve("other/lldb-dap"));
        found = GooseDebugAdapter.find(GooseDebugAdapter.Kind.LLDB_DAP, other.toString(), mine.toString(), null, null, "",
                null, GooseDebugAdapter.Os.MAC, Set.of(mine, other)::contains, () -> null);
        assertEquals(other, found.path());
    }

    @Test
    public void lldbDapPathTakesAFileWhateverItsName() throws IOException {
        Path wrapper = touch(tmp.getRoot().toPath().resolve("scripts/my-lldb-dap.sh"));
        Path versioned = touch(tmp.getRoot().toPath().resolve("scripts/lldb-dap-19"));
        Set<Path> present = Set.of(wrapper, versioned);
        assertEquals(wrapper, GooseDebugAdapter.lldbDap(wrapper.toString(), null, "", GooseDebugAdapter.Os.MAC,
                present::contains, null));
        assertEquals(versioned, GooseDebugAdapter.lldbDap(versioned.toString(), null, "", GooseDebugAdapter.Os.LINUX,
                present::contains, null));
        GooseDebugAdapter.Found found = GooseDebugAdapter.find(GooseDebugAdapter.Kind.LLDB_DAP, "", wrapper.toString(),
                null, null, "", null, GooseDebugAdapter.Os.MAC, present::contains, () -> null);
        assertEquals(new GooseDebugAdapter.Found(GooseDebugAdapter.Kind.LLDB_DAP, wrapper), found);
    }

    @Test
    public void lldbDapPathTakesAnLlvmDirectoryOrItsBin() throws IOException {
        Path llvm = tmp.newFolder("llvm-19").toPath();
        Path dap = touch(llvm.resolve("bin/lldb-dap"));
        Set<Path> present = Set.of(dap);
        assertEquals(dap, GooseDebugAdapter.lldbDap(llvm.toString(), null, "", GooseDebugAdapter.Os.LINUX,
                present::contains, null));
        assertEquals(dap, GooseDebugAdapter.lldbDap(llvm.resolve("bin").toString(), null, "", GooseDebugAdapter.Os.LINUX,
                present::contains, null));
        // lldb-vscode when there is no lldb-dap; .exe on Windows.
        Path vscode = touch(llvm.resolve("bin/lldb-vscode"));
        assertEquals(vscode, GooseDebugAdapter.lldbDap(llvm.toString(), null, "", GooseDebugAdapter.Os.LINUX,
                Set.of(vscode)::contains, null));
        Path exe = touch(llvm.resolve("bin/lldb-dap.exe"));
        assertEquals(exe, GooseDebugAdapter.lldbDap(llvm.toString(), null, "", GooseDebugAdapter.Os.WINDOWS,
                Set.of(exe, dap)::contains, null));
        // A directory with neither: not found.
        Path empty = tmp.newFolder("empty").toPath();
        assertNull(GooseDebugAdapter.lldbDap(empty.toString(), null, "", GooseDebugAdapter.Os.LINUX, p -> false, null));
        assertEquals(dap, forGooseDap(llvm.toString(), "", GooseDebugAdapter.Os.LINUX, Map.of(), present));
    }

    @Test
    public void versionLineIsTheOneThatNamesTheVersion() {
        assertEquals("LLVM version 21.0.0", GooseDebugAdapter.versionLine(
                "lldb-dap: LLVM (http://llvm.org/):\n  LLVM version 21.0.0\n  Optimized build.\nliblldb: lldb-2100.0.17.203\n"));
        assertEquals("my wrapper 1.2", GooseDebugAdapter.versionLine("\nmy wrapper 1.2\nmore\n"));
        assertNull(GooseDebugAdapter.versionLine(""));
        assertNull(GooseDebugAdapter.versionLine(null));
    }

    @Test
    public void importCommandQuotesForLldb() {
        if (GooseCompiler.isWindows()) {
            // No quotes in Windows paths; backslashes are LLDB's escape.
            assertEquals("command script import \"C:\\\\a b\\\\c.py\"", GooseDebugAdapter.importCommand(Path.of("C:\\a b\\c.py")));
            return;
        }
        assertEquals("command script import \"/a \\\"b\\\"/c.py\"", GooseDebugAdapter.importCommand(Path.of("/a \"b\"/c.py")));
    }

    @Test
    public void debugBuildArguments() {
        Path file = Path.of("/src/area.goose");
        Path out = Path.of("/sys/area-0011");
        assertEquals(List.of("build", "-g", "-o", out.toString(), file.toString()),
                GooseDebugBuild.arguments(null, file, out));
        assertEquals(List.of("build", "-g", "--stdlib", Path.of("/std").toString(), "-o", out.toString(), file.toString()),
                GooseDebugBuild.arguments(Path.of("/std"), file, out));
    }

    @Test
    public void debugOutputIsPerSourcePath() {
        Path dir = Path.of("/sys/goose/debug/p");
        Path a = GooseDebugBuild.outputPath(dir, Path.of("/x/area.goose"), false);
        Path b = GooseDebugBuild.outputPath(dir, Path.of("/y/area.goose"), false);
        assertEquals(dir, a.getParent());
        assertTrue(a.getFileName().toString(), a.getFileName().toString().matches("area-[0-9a-f]{8}"));
        assertNotEquals(a, b);
        assertEquals(a, GooseDebugBuild.outputPath(dir, Path.of("/x/area.goose"), false));
        assertTrue(GooseDebugBuild.outputPath(dir, Path.of("/x/area.goose"), true).toString().endsWith(".exe"));
    }

    @Test
    public void debugInfoIsToldFromTheBuildHelp() {
        assertTrue(GooseDebugBuild.supportsDebugInfo("  -g, --debug-info      --debug, and the C built for stepping"));
        assertFalse(GooseDebugBuild.supportsDebugInfo("  --debug   Overflow, range and tag checks"));
        assertFalse(GooseDebugBuild.supportsDebugInfo(null));
    }
}
