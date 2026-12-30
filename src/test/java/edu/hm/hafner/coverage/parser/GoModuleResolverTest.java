package edu.hm.hafner.coverage.parser;

import static edu.hm.hafner.coverage.assertions.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests the class {@link GoModuleResolver}. */
class GoModuleResolverTest {
    private static final String GO_MOD = "go.mod";

    /**
     * Resolves the files of the <a href="https://github.com/egonelbre/exp/tree/main/coverage_example/demo">demo
     * project</a> of <a href="https://github.com/jenkinsci/coverage-model/issues/263">issue 263</a>.
     *
     * @param workspace the workspace with the module files
     * @throws IOException if the files could not be created
     */
    @Test
    void shouldResolveFilesOfSeveralModules(@TempDir final Path workspace) throws IOException {
        createModule(workspace, "hello.test");
        createModule(workspace.resolve("hack/ext"), "ext");
        createModule(workspace.resolve("hack/extsub"), "ext/sub");

        var resolver = new GoModuleResolver(workspace);

        assertThat(resolver.resolve("ext/sum.go")).contains("hack/ext/sum.go");
        assertThat(resolver.resolve("ext/stat/minmax.go")).contains("hack/ext/stat/minmax.go");
        assertThat(resolver.resolve("ext/sub/sub.go")).contains("hack/extsub/sub.go");
        assertThat(resolver.resolve("hello.test/main.go")).contains("main.go");
        assertThat(resolver.resolve("hello.test/cpu/main.go")).contains("cpu/main.go");
    }

    @Test
    void shouldResolveModuleInSubFolderOfWorkspace(@TempDir final Path workspace) throws IOException {
        createModule(workspace.resolve("backend"), "example.com/project");

        var resolver = new GoModuleResolver(workspace);

        assertThat(resolver.resolve("example.com/project/internal/alpha.go")).contains("backend/internal/alpha.go");
    }

    @Test
    void shouldSkipFilesThatAreNotPartOfModule(@TempDir final Path workspace) throws IOException {
        createModule(workspace, "example.com/project");

        var resolver = new GoModuleResolver(workspace);

        assertThat(resolver.resolve("github.com/external/counter.go")).isEmpty();
        assertThat(resolver.resolve("example.com/project-two/main.go")).isEmpty();
        assertThat(resolver.resolve("example.com/project")).isEmpty();
        assertThat(resolver.resolve("example.com/project/../../secret.go")).isEmpty();
        assertThat(resolver.resolve("example.com/project/..\\secret.go")).isEmpty();
        assertThat(resolver.resolve("")).isEmpty();
    }

    @Test
    void shouldUseShortestFolderIfModuleNameIsNotUnique(@TempDir final Path workspace) throws IOException {
        createModule(workspace.resolve("a/testdata"), "ext");
        createModule(workspace.resolve("lib"), "ext");
        createModule(workspace.resolve("aaa"), "ext");

        assertThat(new GoModuleResolver(workspace).resolve("ext/sum.go")).contains("aaa/sum.go");
    }

    @Test
    void shouldResolveNothingWithoutModules(@TempDir final Path workspace) throws IOException {
        Files.writeString(workspace.resolve(GO_MOD), "go 1.25.0");

        assertThat(new GoModuleResolver(workspace).resolve("hello.test/main.go"))
                .isEmpty();
    }

    private void createModule(final Path folder, final String name) throws IOException {
        Files.createDirectories(folder);
        Files.writeString(folder.resolve(GO_MOD), "module " + name + "\n\ngo 1.25.0\n");
    }
}
