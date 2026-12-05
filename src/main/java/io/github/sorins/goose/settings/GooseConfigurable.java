package io.github.sorins.goose.settings;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import io.github.sorins.goose.debug.GooseDebugAdapter;
import io.github.sorins.goose.lsp.GooseLspIntegrationProvider;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import java.nio.file.Path;
import java.util.Objects;

/** Settings | Languages &amp; Frameworks | Goose. */
public final class GooseConfigurable implements Configurable {
    private final Project project;
    private TextFieldWithBrowseButton compilerPath;
    private TextFieldWithBrowseButton stdlibPath;
    private JBTextArea entryFiles;
    private JBCheckBox useLanguageServer;
    private JBTextField runArguments;
    private JBLabel found;
    private ComboBox<GooseDebugAdapter.Kind> debugAdapter;
    private TextFieldWithBrowseButton debugAdapterPath;
    private TextFieldWithBrowseButton profilerPath;
    private JBLabel foundProfiler;
    private JBCheckBox profileNoInline;
    private JBCheckBox stopOnRuntimeErrors;
    private JBLabel foundAdapter;
    private TextFieldWithBrowseButton lldbDapPath;
    private JBLabel foundLldbDap;
    /** Which updateFound the version being fetched belongs to; an older one is dropped. */
    private int lldbDapGeneration;

    public GooseConfigurable(@NotNull Project project) {
        this.project = project;
    }

    @Override
    public @Nls String getDisplayName() {
        return "Goose";
    }

    @Override
    public @Nullable JComponent createComponent() {
        compilerPath = new TextFieldWithBrowseButton();
        compilerPath.addBrowseFolderListener(project,
                FileChooserDescriptorFactory.createSingleFileNoJarsDescriptor().withTitle("Goose Compiler"));
        stdlibPath = new TextFieldWithBrowseButton();
        stdlibPath.addBrowseFolderListener(project,
                FileChooserDescriptorFactory.createSingleFolderDescriptor().withTitle("Goose Standard Library"));
        entryFiles = new JBTextArea(3, 40);
        useLanguageServer = new JBCheckBox("Start the language server (goose lsp)");
        runArguments = new JBTextField();
        found = new JBLabel();
        found.setComponentStyle(UIUtil.ComponentStyle.SMALL);
        found.setFontColor(UIUtil.FontColor.BRIGHTER);
        debugAdapter = new ComboBox<>(GooseDebugAdapter.Kind.values());
        debugAdapter.setRenderer(new SimpleListCellRenderer<>() {
            @Override
            public void customize(@NotNull JList<? extends GooseDebugAdapter.Kind> list, GooseDebugAdapter.Kind value,
                                  int index, boolean selected, boolean hasFocus) {
                setText(value == null ? "" : value.title);
            }
        });
        debugAdapterPath = new TextFieldWithBrowseButton();
        debugAdapterPath.addBrowseFolderListener(project,
                FileChooserDescriptorFactory.createSingleFileNoJarsDescriptor().withTitle("Debug Adapter"));
        lldbDapPath = new TextFieldWithBrowseButton();
        lldbDapPath.addBrowseFolderListener(project,
                FileChooserDescriptorFactory.createSingleFileOrFolderDescriptor().withTitle("lldb-dap"));
        lldbDapPath.setToolTipText("lldb-dap, or an LLVM directory (or its bin) that has lldb-dap or lldb-vscode. "
                + "A file is used whatever its name: lldb-dap-19, your own build, a wrapper script.");
        foundLldbDap = new JBLabel();
        foundLldbDap.setComponentStyle(UIUtil.ComponentStyle.SMALL);
        foundLldbDap.setFontColor(UIUtil.FontColor.BRIGHTER);
        stopOnRuntimeErrors = new JBCheckBox("Stop on Goose runtime errors (assert, bounds and overflow checks)");
        foundAdapter = new JBLabel();
        foundAdapter.setComponentStyle(UIUtil.ComponentStyle.SMALL);
        foundAdapter.setFontColor(UIUtil.FontColor.BRIGHTER);
        profilerPath = new TextFieldWithBrowseButton();
        profilerPath.addBrowseFolderListener(project,
                FileChooserDescriptorFactory.createSingleFileNoJarsDescriptor().withTitle("Profiler"));
        foundProfiler = new JBLabel();
        foundProfiler.setComponentStyle(UIUtil.ComponentStyle.SMALL);
        foundProfiler.setFontColor(UIUtil.FontColor.BRIGHTER);
        profileNoInline = new JBCheckBox("Profile without inlining (goose-pprof record -no-inline)");

        JPanel panel = FormBuilder.createFormBuilder()
                .addLabeledComponent("Compiler:", compilerPath)
                .addComponentToRightColumn(comment(
                        "Empty searches goose and build/{Release,Debug}/goose in the project, then PATH, "
                                + "~/.local/bin, /opt/homebrew/bin and /usr/local/bin. "
                                + "A name without a slash is a command on PATH."))
                .addComponentToRightColumn(found)
                .addLabeledComponent("Standard library:", stdlibPath)
                .addComponentToRightColumn(comment(
                        "Passed as --stdlib. Empty uses the compiler's lookup (GOOSE_STDLIB, or stdlib/ near the executable)."))
                .addLabeledComponent("Entry files:", new JBScrollPane(entryFiles))
                .addComponentToRightColumn(comment(
                        "One per line, relative to the project. Modules they import are checked as part of their "
                                + "program. The first is what Goose | Run, Check and Build use instead of the current file."))
                .addLabeledComponent("Program arguments:", runArguments)
                .addComponentToRightColumn(comment("Passed after -- by Run with JIT."))
                .addComponent(useLanguageServer)
                .addSeparator()
                .addLabeledComponent("Debug adapter:", debugAdapter)
                .addLabeledComponent("Adapter path:", debugAdapterPath)
                .addComponentToRightColumn(comment(
                        "Empty searches goose-dap beside the compiler and on PATH, then lldb-dap (the Command Line "
                                + "Tools' on macOS; lldb-dap, lldb-vscode or lldb-dap-NN on PATH on Linux; LLVM's on "
                                + "Windows). Debug builds with goose build -g, which needs a compiler with the debugger patches."))
                .addComponentToRightColumn(foundAdapter)
                .addLabeledComponent("lldb-dap path:", lldbDapPath)
                .addComponentToRightColumn(comment(
                        "The lldb-dap that lldb-dap mode uses (when Adapter path is empty) and goose-dap starts: "
                                + "a file, used whatever its name (lldb-dap-19, your own build, a wrapper script), "
                                + "or an LLVM directory or its bin, holding lldb-dap or lldb-vscode. "
                                + "Empty searches as above, and goose-dap gets the result unless GOOSE_DAP_LLDB_DAP "
                                + "or LLDB_DAP is set."))
                .addComponentToRightColumn(foundLldbDap)
                .addComponent(stopOnRuntimeErrors)
                .addSeparator()
                .addLabeledComponent("Profiler:", profilerPath)
                .addComponentToRightColumn(comment(
                        "goose-pprof, from goose-profiler's releases. Empty searches beside the compiler, then PATH, "
                                + "~/.local/bin, /opt/homebrew/bin and /usr/local/bin. Profile builds the program with "
                                + "the compiler above and the platform's C compiler."))
                .addComponentToRightColumn(foundProfiler)
                .addComponent(profileNoInline)
                .addComponentToRightColumn(comment(
                        "Small functions that goose or the C compiler inline otherwise count in their callers. "
                                + "With this they keep their own rows, and the timings shift a little."))
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();
        reset();
        return panel;
    }

    // An HTML label is as wide as its text on one line, which made the form
    // (and its browse buttons) wider than the window; a body width wraps it.
    private static JComponent comment(String text) {
        JBLabel label = new JBLabel("<html><body style='width: " + JBUI.scale(COMMENT_WIDTH) + "px'>"
                + text + "</body></html>");
        label.setComponentStyle(UIUtil.ComponentStyle.SMALL);
        label.setFontColor(UIUtil.FontColor.BRIGHTER);
        return label;
    }

    private static final int COMMENT_WIDTH = 480;

    @Override
    public boolean isModified() {
        GooseSettings.State s = GooseSettings.getInstance(project).getState();
        return !Objects.equals(compilerPath.getText().trim(), s.compilerPath)
                || !Objects.equals(stdlibPath.getText().trim(), s.stdlibPath)
                || !Objects.equals(entryFiles.getText().trim(), s.entryFiles)
                || useLanguageServer.isSelected() != s.useLanguageServer
                || !Objects.equals(runArguments.getText().trim(), s.runArguments)
                || selectedKind() != GooseDebugAdapter.Kind.parse(s.debugAdapter)
                || !Objects.equals(debugAdapterPath.getText().trim(), s.debugAdapterPath)
                || !Objects.equals(lldbDapPath.getText().trim(), s.lldbDapPath)
                || stopOnRuntimeErrors.isSelected() != s.stopOnRuntimeErrors
                || !Objects.equals(profilerPath.getText().trim(), s.profilerPath)
                || profileNoInline.isSelected() != s.profileNoInline;
    }

    private GooseDebugAdapter.Kind selectedKind() {
        return debugAdapter.getSelectedItem() instanceof GooseDebugAdapter.Kind k ? k : GooseDebugAdapter.Kind.AUTO;
    }

    @Override
    public void apply() {
        GooseSettings.State s = GooseSettings.getInstance(project).getState();
        boolean serverChanged = !Objects.equals(compilerPath.getText().trim(), s.compilerPath)
                || !Objects.equals(stdlibPath.getText().trim(), s.stdlibPath)
                || !Objects.equals(entryFiles.getText().trim(), s.entryFiles)
                || useLanguageServer.isSelected() != s.useLanguageServer;
        s.compilerPath = compilerPath.getText().trim();
        s.stdlibPath = stdlibPath.getText().trim();
        s.entryFiles = entryFiles.getText().trim();
        s.useLanguageServer = useLanguageServer.isSelected();
        s.runArguments = runArguments.getText().trim();
        s.debugAdapter = selectedKind().name();
        s.debugAdapterPath = debugAdapterPath.getText().trim();
        s.lldbDapPath = lldbDapPath.getText().trim();
        s.stopOnRuntimeErrors = stopOnRuntimeErrors.isSelected();
        s.profilerPath = profilerPath.getText().trim();
        s.profileNoInline = profileNoInline.isSelected();
        updateFound();
        if (serverChanged) GooseLspIntegrationProvider.restart(project);
    }

    @Override
    public void reset() {
        GooseSettings.State s = GooseSettings.getInstance(project).getState();
        compilerPath.setText(s.compilerPath);
        stdlibPath.setText(s.stdlibPath);
        entryFiles.setText(s.entryFiles);
        useLanguageServer.setSelected(s.useLanguageServer);
        runArguments.setText(s.runArguments);
        debugAdapter.setSelectedItem(GooseDebugAdapter.Kind.parse(s.debugAdapter));
        debugAdapterPath.setText(s.debugAdapterPath);
        lldbDapPath.setText(s.lldbDapPath);
        stopOnRuntimeErrors.setSelected(s.stopOnRuntimeErrors);
        profilerPath.setText(s.profilerPath);
        profileNoInline.setSelected(s.profileNoInline);
        updateFound();
    }

    private void updateFound() {
        Path compiler = GooseSettings.getInstance(project).compiler(project);
        found.setText(compiler == null ? "No Goose compiler found." : "Using " + compiler);
        GooseDebugAdapter.Found adapter = GooseSettings.getInstance(project).debugAdapter(project);
        foundAdapter.setText(adapter == null ? "No debug adapter found." : "Using " + adapter.kind().title + ": " + adapter.path());
        updateFoundLldbDap(adapter);
        Path profiler = GooseSettings.getInstance(project).profiler(project);
        foundProfiler.setText(profiler == null ? "No goose-pprof found." : "Using " + profiler);
    }

    /**
     * The lldb-dap a session will use: lldb-dap's own when it is the adapter,
     * the one goose-dap is started with (or where goose-dap is told of one),
     * and its version, fetched off the UI thread, so that an old or wrong one
     * shows before a debug session does.
     */
    private void updateFoundLldbDap(@Nullable GooseDebugAdapter.Found adapter) {
        GooseSettings settings = GooseSettings.getInstance(project);
        Path lldbDap;
        String text;
        if (adapter != null && adapter.kind() == GooseDebugAdapter.Kind.GOOSE_DAP) {
            lldbDap = settings.lldbDapForGooseDap(project);
            String variable = GooseDebugAdapter.lldbDapVariable(System::getenv);
            if (lldbDap != null) {
                text = "goose-dap starts lldb-dap: " + lldbDap;
            } else if (!settings.getState().lldbDapPath.isBlank()) {
                text = "No lldb-dap found at the lldb-dap path: debugging will fail.";
            } else if (variable != null) {
                String value = System.getenv(variable);
                try {
                    lldbDap = GooseDebugAdapter.isExecutableFile(Path.of(value)) ? Path.of(value) : null;
                } catch (RuntimeException e) {
                    lldbDap = null;
                }
                text = "goose-dap starts lldb-dap: " + value + " (from $" + variable + ")";
            } else {
                text = "No lldb-dap found; goose-dap will look for one itself.";
            }
        } else {
            lldbDap = adapter != null ? adapter.path() : settings.lldbDap(project);
            text = lldbDap == null ? "No lldb-dap found." : "lldb-dap: " + lldbDap;
        }
        foundLldbDap.setText(text);
        int generation = ++lldbDapGeneration;
        if (lldbDap == null) return;
        Path path = lldbDap;
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            String version = GooseSettings.lldbDapVersion(path);
            if (version == null) return;
            ApplicationManager.getApplication().invokeLater(() -> {
                if (foundLldbDap != null && generation == lldbDapGeneration) foundLldbDap.setText(text + " (" + version + ")");
            }, ModalityState.any());
        });
    }

    @Override
    public void disposeUIResources() {
        compilerPath = null;
        stdlibPath = null;
        entryFiles = null;
        useLanguageServer = null;
        runArguments = null;
        found = null;
        debugAdapter = null;
        debugAdapterPath = null;
        stopOnRuntimeErrors = null;
        foundAdapter = null;
        lldbDapPath = null;
        foundLldbDap = null;
        profilerPath = null;
        foundProfiler = null;
        profileNoInline = null;
    }
}
