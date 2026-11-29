package io.github.sorins.goose.profile;

import io.github.sorins.goose.GooseProfiler;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;

import static org.junit.Assert.*;

public class GooseProfileFilterTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static String nameIn(String line) {
        Matcher m = GooseProfileFilter.TOP.matcher(line);
        if (!m.matches()) m = GooseProfileFilter.TREE.matcher(line);
        return m.matches() ? m.group(1) : null;
    }

    @Test
    public void reportRowsGiveTheirFunction() {
        assertEquals("spin_a", nameIn("  640.61ms  74.48%  74.48%   640.61ms  74.48%  spin_a"));
        assertEquals("geo::walk#3", nameIn("   234.24ms  72.70%   234.24ms    geo::walk#3"));
        assertEquals("main", nameIn("   322.19ms 100.00%        0us  main"));
        assertEquals("hex::encode_long [avx2]", nameIn("    1.20s  50.00%  50.00%    1.20s  50.00%  hex::encode_long [avx2]"));
    }

    @Test
    public void headersAndSummariesAreNotRows() {
        assertNull(nameIn("      flat   flat%    sum%        cum    cum%"));
        assertNull(nameIn("        cum    cum%       flat  function"));
        assertNull(nameIn("Showing nodes accounting for 860.09ms, 100.00% of 860.09ms total"));
        assertNull(nameIn("macos, 997 Hz: 846 samples, 860.09ms CPU in 864.72ms wall"));
    }

    @Test
    public void goosesNamesAreLinkedAndTheRestAreNot() {
        assertArrayEquals(new String[] {"", "spin_a"}, GooseProfileFilter.definitionKey("spin_a"));
        assertArrayEquals(new String[] {"geo", "walk"}, GooseProfileFilter.definitionKey("geo::walk#4"));
        assertArrayEquals(new String[] {"hex", "encode_long"}, GooseProfileFilter.definitionKey("hex::encode_long [avx512]"));
        assertNull(GooseProfileFilter.definitionKey("runtime::gs_thread_main"));
        assertNull(GooseProfileFilter.definitionKey("0x1000"));
        assertNull(GooseProfileFilter.definitionKey("libsystem_kernel.dylib\t__psynch_cvwait"));
        assertNull(GooseProfileFilter.definitionKey("ZwWaitForSingleObject x"));
    }

    @Test
    public void definitionsAreFoundByNamespace() {
        String geo = "namespace geo;\n\nrecursive fn walk<T>(n: i64) -> T {}\nfn other() {}\n";
        assertEquals(geo.indexOf("walk<"), GooseProfileFilter.definitionOffset(geo, "geo", "walk"));
        assertEquals(-1, GooseProfileFilter.definitionOffset(geo, "hex", "walk"));
        String qualified = "fn geo::sum_sq(a: i64) -> i64 { a * a }\n";
        assertEquals(qualified.indexOf("sum_sq"), GooseProfileFilter.definitionOffset(qualified, "geo", "sum_sq"));
        String plain = "import std;\n\nfn spin_b(n: i64) -> u64 {}\nthread_fn worker() {}\n";
        assertEquals(plain.indexOf("spin_b"), GooseProfileFilter.definitionOffset(plain, "", "spin_b"));
        assertEquals(plain.indexOf("worker"), GooseProfileFilter.definitionOffset(plain, "", "worker"));
        assertEquals(-1, GooseProfileFilter.definitionOffset(plain, "", "spin"));
    }

    @Test
    public void profilerIsFoundBesideTheCompilerThenOnPath() throws IOException {
        Path bin = tmp.newFolder("bin").toPath();
        Path compiler = Files.writeString(bin.resolve("goose"), "");
        Path beside = Files.writeString(bin.resolve("goose-pprof"), "");
        assertEquals(beside, GooseProfiler.find("", null, compiler, "", null, false, Files::isRegularFile));
        Path other = tmp.newFolder("other").toPath();
        Path onPath = Files.writeString(other.resolve("goose-pprof"), "");
        assertEquals(onPath, GooseProfiler.find("", null, other.resolve("goose"), other.toString(), null, false,
                Files::isRegularFile));
        assertEquals(beside, GooseProfiler.find(beside.toString(), null, null, "", null, false, Files::isRegularFile));
        assertNull(GooseProfiler.find("", null, null, "", null, false, Files::isRegularFile));
    }

    @Test
    public void recordTakesNoInlineAndTheProgramsArguments() {
        Path profile = Path.of("/p/a.gsprof");
        Path file = Path.of("/p/a.goose");
        assertEquals(List.of("record", "-o", profile.toString(), file.toString()),
                GooseProfile.recordArguments(profile, file, false, List.of()));
        assertEquals(List.of("record", "-no-inline", "-o", profile.toString(), file.toString(), "--", "x", "-y"),
                GooseProfile.recordArguments(profile, file, true, List.of("x", "-y")));
    }

    @Test
    public void profileIsWrittenBesideTheSource() {
        assertEquals(Path.of("/p/src/ratio.gsprof"), GooseProfiler.profileFor(Path.of("/p/src/ratio.goose")));
    }
}
