package edu.hm.hafner.coverage.parser;

import edu.hm.hafner.util.GoModuleDetector;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.apache.commons.lang3.StringUtils;

/**
 * Maps the import paths of Go source files to the corresponding files in the workspace. Go tools (e.g., the coverage
 * profiler) report a source file using the import path of its package: {@code example.com/module/package/file.go}. Such
 * a path does not reveal the folder of the module, this information is available in the {@code go.mod} files only.
 *
 * @author Ullrich Hafner
 * @see <a href="https://go.dev/ref/mod#go-mod-file">Go module file reference</a>
 */
public class GoModuleResolver {
    private static final String SLASH = "/";
    private static final String BACK_SLASH = "\\";
    private static final String PARENT_FOLDER = "..";

    /** The modules of the workspace, the best match is stored first. */
    private final List<GoModule> modules;

    /**
     * Creates a new instance of {@link GoModuleResolver} that scans the file system for Go module files.
     *
     * @param workspace the workspace to scan for Go module files
     */
    public GoModuleResolver(final Path workspace) {
        modules = new GoModuleDetector()
                .findModules(workspace).entrySet().stream()
                        .map(module -> new GoModule(module.getValue(), module.getKey()))
                        .sorted(Comparator.comparingInt(
                                        (GoModule module) -> -module.name().length())
                                .thenComparingInt(module -> module.folder().length())
                                .thenComparing(GoModule::folder))
                        .toList();
    }

    /**
     * Resolves the import path of a Go source file. If several modules match, then the module with the longest name
     * will be used. If a module name is not unique, then the module with the shortest folder name will be used.
     *
     * @param importPath the import path of the source file, e.g. {@code example.com/module/package/file.go}
     * @return the path of the source file relative to the workspace (with {@code /} as separator), or
     *     {@link Optional#empty()} if the file is not part of a module in the workspace. It is not checked if the file
     *     exists.
     */
    public Optional<String> resolve(final String importPath) {
        if (Arrays.asList(StringUtils.split(importPath, SLASH + BACK_SLASH)).contains(PARENT_FOLDER)) {
            return Optional.empty(); // import paths never contain relative segments, so do not leave the module
        }
        return modules.stream()
                .filter(module -> module.contains(importPath))
                .findFirst()
                .map(module -> module.toFileName(importPath));
    }

    /**
     * A Go module in the workspace.
     *
     * @param name the name of the module, i.e., the prefix of all import paths
     * @param folder the folder of the module relative to the workspace, empty for the workspace itself
     */
    private record GoModule(String name, String folder) {
        boolean contains(final String importPath) {
            return importPath.startsWith(name + SLASH);
        }

        String toFileName(final String importPath) {
            var pathInModule = importPath.substring(name.length() + 1);

            return folder.isEmpty() ? pathInModule : folder + SLASH + pathInModule;
        }
    }
}
