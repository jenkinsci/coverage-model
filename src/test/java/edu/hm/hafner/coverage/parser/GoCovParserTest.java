package edu.hm.hafner.coverage.parser;

import static edu.hm.hafner.coverage.Metric.CLASS;
import static edu.hm.hafner.coverage.Metric.FILE;
import static edu.hm.hafner.coverage.Metric.INSTRUCTION;
import static edu.hm.hafner.coverage.Metric.LINE;
import static edu.hm.hafner.coverage.Metric.LOC;
import static edu.hm.hafner.coverage.Metric.MODULE;
import static edu.hm.hafner.coverage.Metric.PACKAGE;
import static edu.hm.hafner.coverage.assertions.Assertions.assertThat;

import edu.hm.hafner.coverage.Coverage.CoverageBuilder;
import edu.hm.hafner.coverage.CoverageParser;
import edu.hm.hafner.coverage.CoverageParser.ProcessingMode;
import edu.hm.hafner.coverage.FileNode;
import edu.hm.hafner.coverage.ModuleNode;
import edu.hm.hafner.coverage.Node;
import edu.hm.hafner.coverage.Value;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class GoCovParserTest extends AbstractParserTest {
    @Override
    protected String getFolder() {
        return "go";
    }

    @Override
    CoverageParser createParser(final ProcessingMode processingMode) {
        return new GoCovParser(processingMode);
    }

    @Test
    void shouldCountEachLineOnceForOverlappingBlocks() {
        String profile = """
                mode: set
                github.com/example/project/pkg/file.go:5.1,5.4 1 1
                github.com/example/project/pkg/file.go:5.4,5.5 1 1
                github.com/example/project/pkg/file.go:5.5,5.9 1 0
                github.com/example/project/pkg/file.go:6.1,6.4 1 0
                github.com/example/project/pkg/file.go:6.5,6.9 1 0
                """;
        var report = createParser(ProcessingMode.FAIL_FAST).parse(new StringReader(profile), "profile.out", getLog());
        assertThat(report.findFile("file.go").orElseThrow()).hasCoveredLines(5).hasMissedLines(6);
        assertThat(report.aggregateValues())
                .contains(
                        new CoverageBuilder()
                                .withMetric(LINE)
                                .withCovered(1)
                                .withTotal(2)
                                .build(),
                        new CoverageBuilder()
                                .withMetric(INSTRUCTION)
                                .withCovered(2)
                                .withTotal(5)
                                .build());
    }

    @Test
    void shouldCreateCoverages() {
        var report = readReport("go-coverage-atomic.out", ProcessingMode.IGNORE_ERRORS);

        assertThat(report).hasName("github.com/example");
        assertThat(report.getFiles())
                .containsExactlyInAnyOrder(
                        "github.com/example/project/cmd/file3.go",
                        "github.com/example/project/pkg/db/file2.go",
                        "github.com/example/project/pkg/test/file4.go",
                        "github.com/example/project/pkg/utils/file1.go");

        verifyReport(report);

        assertThat(report.aggregateValues())
                .contains(new CoverageBuilder()
                        .withMetric(MODULE)
                        .withCovered(2)
                        .withTotal(2)
                        .build());
    }

    @Test
    void shouldMapMultipleModulesWithoutOrg() {
        var report = readReport("go-relative-import.out");

        assertThat(report.getFiles())
                .containsExactlyInAnyOrder(
                        "example/common/pkg/db/file2.go",
                        "example/common/pkg/test/file4.go",
                        "example/project/cmd/file3.go",
                        "example/project/pkg/utils/file1.go");

        verifyReport(report);

        assertThat(report.aggregateValues())
                .contains(new CoverageBuilder()
                        .withMetric(MODULE)
                        .withCovered(3)
                        .withTotal(3)
                        .build());
    }

    @Test
    void shouldMergeBlocksReportedByEveryTestBinaryWithCoverpkg() {
        // go test -coverpkg=./... ./... writes every instrumented block once per test binary
        var report = readReport("go-coverpkg.out");

        var builder = new CoverageBuilder();
        assertThat(report.aggregateValues())
                .contains(
                        builder.withMetric(LINE).withCovered(10).withTotal(12).build(),
                        builder.withMetric(INSTRUCTION)
                                .withCovered(8)
                                .withTotal(10)
                                .build());
        assertThat(report.getAllFileNodes())
                .singleElement()
                .satisfies(file -> assertThat(file)
                        .hasName("file1.go")
                        .hasMissedLines(19, 20)
                        .hasCoveredLines(5, 6, 7, 8, 10, 11, 12, 13, 14, 15));
    }

    @ParameterizedTest(name = "[{index}] Import path: {0}")
    @CsvSource({
        "main.go, -, -, -",
        "ext/sum.go, ext, ext, -",
        "example.com/internal/helper.go, example.com, example.com, internal",
        "github.com/example/project/main.go, github.com/example, project, -",
        "github.com/example/project/pkg/db/file.go, github.com/example, project, pkg.db",
        "example/project/cmd/file.go, example, project, cmd"
    })
    void shouldKeepImportPath(
            final String importPath, final String projectName, final String moduleName, final String packageName) {
        var report = parse("mode: set\n" + importPath + ":3.16,5.2 1 1\n");

        assertThat(report).hasName(projectName);
        assertThat(report.getChildren())
                .singleElement()
                .satisfies(module -> assertThat(module).hasName(moduleName));
        assertThat(report.getAll(PACKAGE)).map(Node::getName).containsExactly(packageName);
        assertThat(report.getAllFileNodes())
                .singleElement()
                .satisfies(file -> assertThat(file).hasRelativePath(importPath).hasCoveredLines(3, 4, 5));
    }

    @Test
    void shouldNotMixFilesOfDifferentProjects() {
        var report = parse("""
                mode: set
                github.com/one/project/pkg/file.go:3.16,5.2 1 1
                github.com/two/project/pkg/file.go:3.16,5.2 1 0
                """);

        assertThat(report.getAllFileNodes())
                .satisfiesExactlyInAnyOrder(
                        one -> assertThat(one)
                                .hasRelativePath("github.com/one/project/pkg/file.go")
                                .hasCoveredLines(3, 4, 5)
                                .hasNoMissedLines(),
                        two -> assertThat(two)
                                .hasRelativePath("github.com/two/project/pkg/file.go")
                                .hasNoCoveredLines()
                                .hasMissedLines(3, 4, 5));
    }

    /**
     * Resolves the files of the <a href="https://github.com/egonelbre/exp/tree/main/coverage_example/demo">demo
     * project</a> of <a href="https://github.com/jenkinsci/coverage-model/issues/263">issue 263</a>.
     *
     * @param workspace the workspace with the module files
     * @throws IOException if the files could not be created
     */
    @Test
    void shouldResolveFilesOfReport(@TempDir final Path workspace) throws IOException {
        createModule(workspace, "hello.test");
        createModule(workspace.resolve("hack/ext"), "ext");
        createModule(workspace.resolve("hack/extsub"), "ext/sub");

        var report = readReport("go-demo.out");

        assertThat(report.getFiles())
                .containsExactlyInAnyOrder(
                        "ext/sum.go",
                        "ext/stat/minmax.go",
                        "ext/sub/sub.go",
                        "hello.test/main.go",
                        "hello.test/cpu/main.go");

        var resolver = new GoModuleResolver(workspace);
        assertThat(report.getFiles().stream().map(resolver::resolve).flatMap(Optional::stream))
                .containsExactlyInAnyOrder(
                        "hack/ext/sum.go", "hack/ext/stat/minmax.go", "hack/extsub/sub.go", "main.go", "cpu/main.go");
    }

    private void createModule(final Path folder, final String name) throws IOException {
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("go.mod"), "module " + name + "\n");
    }

    private ModuleNode parse(final String profile) {
        return createParser(ProcessingMode.FAIL_FAST).parse(new StringReader(profile), "profile.out", getLog());
    }

    private void verifyReport(final ModuleNode report) {
        assertThat(report.getAll(PACKAGE))
                .hasSize(4)
                .map(Node::getName)
                .containsExactlyInAnyOrder("pkg.utils", "pkg.db", "cmd", "pkg.test");
        assertThat(report.getAll(CLASS)).isEmpty();

        var builder = new CoverageBuilder();
        assertThat(report.aggregateValues())
                .contains(
                        builder.withMetric(PACKAGE).withCovered(3).withTotal(4).build(),
                        builder.withMetric(FILE).withCovered(3).withTotal(4).build(),
                        builder.withMetric(LINE).withCovered(23).withTotal(33).build(),
                        builder.withMetric(INSTRUCTION)
                                .withCovered(14)
                                .withTotal(21)
                                .build(),
                        new Value(LOC, 33));

        assertThat(report.getAllFileNodes())
                .map(FileNode::getFileName)
                .containsExactlyInAnyOrder("file1.go", "file2.go", "file3.go", "file4.go");

        assertThat(report.getAllFileNodes())
                .satisfiesExactlyInAnyOrder(
                        one -> assertThat(one)
                                .hasName("file1.go")
                                .hasMissedLines(19, 20)
                                .hasCoveredLines(5, 6, 7, 8, 10, 11, 12, 13, 14, 15, 24, 25, 30, 31, 32),
                        two -> assertThat(two)
                                .hasName("file2.go")
                                .hasMissedLines(12, 13, 14, 15)
                                .hasCoveredLines(17, 18, 19, 20, 21, 22),
                        three -> assertThat(three)
                                .hasName("file3.go")
                                .hasMissedLines(10, 15, 16, 17)
                                .hasNoCoveredLines(),
                        four -> assertThat(four)
                                .hasName("file4.go")
                                .hasNoMissedLines()
                                .hasCoveredLines(10, 11));
    }
}
