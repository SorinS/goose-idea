package io.github.sorins.goose;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Finds goose-pprof (<a href="https://github.com/SorinS/goose-profiler">goose-profiler</a>),
 * the sampling CPU profiler the Profile executor runs.
 */
public final class GooseProfiler {
    private GooseProfiler() {}

    public static String executableName(boolean windows) {
        return windows ? "goose-pprof.exe" : "goose-pprof";
    }

    /**
     * The configured path (a name without a slash is a command on PATH), else
     * goose-pprof beside the compiler, on PATH, in ~/.local/bin,
     * /opt/homebrew/bin or /usr/local/bin.
     */
    public static @Nullable Path find(String configured, Path projectDir, @Nullable Path compiler, String pathEnv,
                                      Path home, boolean windows, Predicate<Path> usable) {
        String name = executableName(windows);
        if (configured != null && !configured.isBlank()) {
            String expanded = GooseCompiler.expand(configured.trim(), projectDir);
            if (expanded.contains("/") || expanded.contains("\\")) {
                Path path = GooseCompiler.absolute(expanded, projectDir);
                return usable.test(path) ? path : null;
            }
            return GooseCompiler.onPath(expanded, pathEnv, windows, usable);
        }
        if (compiler != null && compiler.getParent() != null) {
            Path beside = compiler.getParent().resolve(name);
            if (usable.test(beside)) return beside;
        }
        Path found = GooseCompiler.onPath(name, pathEnv, windows, usable);
        if (found != null) return found;
        List<Path> fallbacks = new ArrayList<>();
        if (home != null) fallbacks.add(home.resolve(".local").resolve("bin").resolve(name));
        if (!windows) {
            fallbacks.add(Path.of("/opt/homebrew/bin", name));
            fallbacks.add(Path.of("/usr/local/bin", name));
        }
        for (Path candidate : fallbacks) {
            if (usable.test(candidate)) return candidate;
        }
        return null;
    }

    public static @Nullable Path find(String configured, Path projectDir, @Nullable Path compiler) {
        String home = System.getProperty("user.home");
        return find(configured, projectDir, compiler, System.getenv("PATH"), home == null ? null : Path.of(home),
                GooseCompiler.isWindows(), GooseCompiler::isExecutableFile);
    }

    /** The profile a run of {@code file} writes: {@code <stem>.gsprof} beside it. */
    public static @NotNull Path profileFor(@NotNull Path file) {
        String name = file.getFileName().toString();
        String stem = name.endsWith(".goose") ? name.substring(0, name.length() - ".goose".length()) : name;
        return file.resolveSibling(stem + ".gsprof");
    }
}
