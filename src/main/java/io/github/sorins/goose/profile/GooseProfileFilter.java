package io.github.sorins.goose.profile;

import com.intellij.execution.filters.Filter;
import com.intellij.execution.filters.HyperlinkInfo;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.StatusBar;
import com.intellij.psi.search.FilenameIndex;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.openapi.vfs.VfsUtilCore;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.Collection;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Links the Goose functions in goose-pprof's reports to their definitions:
 * {@code top}'s rows ({@code flat flat% sum% cum cum% name}) and {@code tree}'s
 * ({@code cum cum% flat  name}, indented). The names are goose-pprof's:
 * {@code hex::encode_long}, {@code geo::walk#4} (an instance),
 * {@code ... [avx2]}; runtime and library functions have no Goose source.
 */
public final class GooseProfileFilter implements Filter {
    static final Pattern TOP = Pattern.compile("^\\s*\\d\\S*\\s+\\S+%\\s+\\S+%\\s+\\d\\S*\\s+\\S+%\\s+(\\S.*?)\\s*$");
    static final Pattern TREE = Pattern.compile("^\\s*\\d\\S*\\s+\\S+%\\s+\\d\\S*\\s+(\\S.*?)\\s*$");
    private final Project project;

    public GooseProfileFilter(Project project) {
        this.project = project;
    }

    @Override
    public @Nullable Result applyFilter(@NotNull String line, int entireLength) {
        String text = line.endsWith("\n") ? line.substring(0, line.length() - 1) : line;
        Matcher m = TOP.matcher(text);
        if (!m.matches()) m = TREE.matcher(text);
        if (!m.matches()) return null;
        String name = m.group(1);
        int indent = 0;
        while (indent < name.length() && (name.charAt(indent) == ' ' || name.charAt(indent) == '|'
                || name.charAt(indent) == '-' || name.charAt(indent) == '`')) indent++;
        String goose = name.substring(indent);
        if (definitionKey(goose) == null) return null;
        int start = entireLength - line.length() + m.start(1) + indent;
        return new Result(start, start + goose.length(), new Link(project, goose));
    }

    /**
     * {namespace or "", function} for a Goose function's name, without an
     * instance number or a SIMD level; null for what has no Goose source
     * (the runtime, a library function, an address).
     */
    static @Nullable String[] definitionKey(@NotNull String name) {
        String n = name;
        int sp = n.indexOf(' ');
        if (sp >= 0) {
            if (!n.substring(sp).matches(" \\[avx2]| \\[avx512]")) return null;
            n = n.substring(0, sp);
        }
        int hash = n.indexOf('#');
        if (hash >= 0) n = n.substring(0, hash);
        if (n.startsWith("runtime::") || n.startsWith("0x")) return null;
        if (!n.matches("[A-Za-z_][A-Za-z0-9_]*(::[A-Za-z_][A-Za-z0-9_]*)?")) return null;
        int sep = n.indexOf("::");
        return sep < 0 ? new String[] {"", n} : new String[] {n.substring(0, sep), n.substring(sep + 2)};
    }

    /** Where {@code fn name} (or {@code fn ns::name}) is declared in a file's text, or -1. */
    static int definitionOffset(@NotNull CharSequence text, @NotNull String namespace, @NotNull String function) {
        String qualified = namespace.isEmpty() ? "" : "(?:" + Pattern.quote(namespace) + "::)?";
        Matcher m = Pattern.compile("(?m)^[ \\t]*(?:[A-Za-z_]+[ \\t]+)*(?:fn|thread_fn)[ \\t]+" + qualified
                + "(" + Pattern.quote(function) + ")[ \\t]*[<(]").matcher(text);
        if (!m.find()) return -1;
        if (!namespace.isEmpty() && !text.toString().contains(namespace + "::" + function)
                && !Pattern.compile("(?m)^\\s*namespace\\s+" + Pattern.quote(namespace) + "\\s*;").matcher(text).find()) {
            return -1;
        }
        return m.start(1);
    }

    /** Opens the first project file that declares the function. */
    static final class Link implements HyperlinkInfo {
        private final Project project;
        private final String name;

        Link(Project project, String name) {
            this.project = project;
            this.name = name;
        }

        @Override
        public void navigate(@NotNull Project project) {
            String[] key = definitionKey(name);
            if (key == null) return;
            OpenFileDescriptor target = ApplicationManager.getApplication().runReadAction((Computable<OpenFileDescriptor>) () -> {
                Collection<VirtualFile> files = FilenameIndex.getAllFilesByExt(project, "goose",
                        GlobalSearchScope.projectScope(project));
                for (VirtualFile file : files) {
                    CharSequence text;
                    try {
                        text = VfsUtilCore.loadText(file);
                    } catch (IOException e) {
                        continue;
                    }
                    int at = definitionOffset(text, key[0], key[1]);
                    if (at >= 0) return new OpenFileDescriptor(project, file, at);
                }
                return null;
            });
            if (target != null) {
                target.navigate(true);
            } else {
                StatusBar.Info.set("No definition of " + name + " in the project's Goose files", project);
            }
        }
    }
}
