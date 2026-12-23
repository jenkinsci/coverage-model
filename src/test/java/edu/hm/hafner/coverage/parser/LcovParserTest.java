package edu.hm.hafner.coverage.parser;

import static edu.hm.hafner.coverage.Metric.*;
import static edu.hm.hafner.coverage.assertions.Assertions.assertThat;
import static edu.hm.hafner.coverage.assertions.Assertions.assertThatExceptionOfType;

import edu.hm.hafner.coverage.Coverage;
import edu.hm.hafner.coverage.CoverageParser;
import edu.hm.hafner.coverage.CoverageParser.ParsingException;
import edu.hm.hafner.coverage.CoverageParser.ProcessingMode;
import edu.hm.hafner.coverage.FileNode;
import edu.hm.hafner.coverage.Value;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.DefaultLocale;

@DefaultLocale("en")
class LcovParserTest extends AbstractParserTest {
    @Override
    protected String getFolder() {
        return "lcov";
    }

    @Override
    CoverageParser createParser(final ProcessingMode processingMode) {
        return new LcovParser(processingMode);
    }

    @Test
    void shouldCreateSimpleCoverage() {
        var report = readReport("single.lcov", ProcessingMode.IGNORE_ERRORS);

        assertThat(report).hasName("-");

        assertThat(report.getAll(PACKAGE)).hasSize(1);
        assertThat(report.getFiles()).containsExactlyInAnyOrder("src/main.ts");
        assertThat(report.getAll(CLASS)).isEmpty();

        var builder = new Coverage.CoverageBuilder();
        assertThat(report.aggregateValues())
                .contains(
                        builder.withMetric(PACKAGE).withCovered(1).withTotal(1).build(),
                        builder.withMetric(FILE).withCovered(1).withTotal(1).build(),
                        builder.withMetric(LINE).withCovered(1).withTotal(1).build(),
                        new Value(LOC, 1));

        assertThat(report.getAllFileNodes()).map(FileNode::getFileName).containsExactlyInAnyOrder("main.ts");

        assertThat(report.getAllFileNodes())
                .satisfiesExactlyInAnyOrder(one ->
                        assertThat(one).hasName("main.ts").hasNoMissedLines().hasCoveredLines(12));

        assertThat(report.aggregateValues())
                .contains(new Coverage.CoverageBuilder()
                        .withMetric(MODULE)
                        .withCovered(2)
                        .withTotal(2)
                        .build());
    }

    @Test
    void shouldCreateCoverages() {
        var report = readReport("report.lcov", ProcessingMode.IGNORE_ERRORS);

        assertThat(report).hasName("-");

        var builder = new Coverage.CoverageBuilder();

        assertThat(report.aggregateValues())
                .contains(
                        builder.withMetric(FILE).withCovered(2).withTotal(3).build(),
                        builder.withMetric(LINE).withCovered(4).withTotal(6).build(),
                        builder.withMetric(INSTRUCTION)
                                .withCovered(3)
                                .withTotal(6)
                                .build(),
                        new Value(LOC, 6));

        // file node basenames
        assertThat(report.getAllFileNodes())
                .map(FileNode::getFileName)
                .containsExactlyInAnyOrder("main.ts", "helper.ts", "module.c");
    }

    @Test
    void shouldParseLargeHitCounts() {
        var report = readReport("large-hit-counts.lcov", ProcessingMode.IGNORE_ERRORS);

        var builder = new Coverage.CoverageBuilder();

        assertThat(report.aggregateValues())
                .contains(
                        builder.withMetric(FILE).withCovered(1).withTotal(1).build(),
                        builder.withMetric(LINE).withCovered(1).withTotal(2).build(),
                        builder.withMetric(INSTRUCTION)
                                .withCovered(1)
                                .withTotal(2)
                                .build(),
                        new Value(LOC, 2));
    }

    @Test
    void shouldReadBranchCoverage() {
        var report = readReport("branches.lcov");

        var builder = new Coverage.CoverageBuilder();
        assertThat(report.aggregateValues())
                .contains(
                        builder.withMetric(LINE).withCovered(5).withTotal(6).build(),
                        builder.withMetric(BRANCH).withCovered(4).withTotal(8).build());

        // both branches of line 2 are taken, but only one in lines 3 and 4
        assertThat(report.getAllFileNodes())
                .singleElement()
                .satisfies(file -> assertThat(file)
                        .hasOnlyCoveredLines(2, 3, 4, 7, 9)
                        .hasOnlyMissedLines(5)
                        .hasPartiallyCoveredLines(new TreeMap<>(Map.of(3, 1, 4, 1))));
    }

    @Test
    void shouldShowExecutedLineWithoutTakenBranchAsPartiallyCovered() {
        var report = readReport("not-taken-branch.lcov");

        var builder = new Coverage.CoverageBuilder();
        assertThat(report.aggregateValues())
                .contains(
                        builder.withMetric(LINE).withCovered(5).withTotal(7).build(),
                        builder.withMetric(BRANCH).withCovered(2).withTotal(3).build());

        // Node.js reports only the branch of line 3 that is not taken
        assertThat(report.getAllFileNodes())
                .singleElement()
                .satisfies(file -> assertThat(file)
                        .hasOnlyCoveredLines(1, 2, 3, 6, 7)
                        .hasOnlyMissedLines(4, 5)
                        .hasPartiallyCoveredLines(new TreeMap<>(Map.of(3, 1))));
    }

    @Test
    void shouldIgnoreIncompleteBranches() {
        var report = readReport("incomplete-branch.lcov");

        assertThat(report.aggregateValues())
                .contains(new Coverage.CoverageBuilder()
                        .withMetric(BRANCH)
                        .withCovered(1)
                        .withTotal(1)
                        .build());
        assertThat(report.getAllFileNodes())
                .singleElement()
                .satisfies(file -> assertThat(file)
                        .hasOnlyCoveredLines(1, 2)
                        .hasNoMissedLines()
                        .hasPartiallyCoveredLines(new TreeMap<>()));
    }

    @Test
    void shouldFailIfSourceFileIsMissing() {
        assertThatExceptionOfType(ParsingException.class)
                .isThrownBy(() -> readReport("missing-source-file.lcov"))
                .withMessageContaining("SF:");
    }

    @Test
    void shouldMergeSectionsOfTheSameFile() {
        var report = readReport("repeated-file.lcov");

        var builder = new Coverage.CoverageBuilder();
        assertThat(report.aggregateValues())
                .contains(
                        builder.withMetric(LINE).withCovered(3).withTotal(3).build(),
                        builder.withMetric(BRANCH).withCovered(3).withTotal(4).build());

        assertThat(report.getAllFileNodes())
                .singleElement()
                .satisfies(file -> assertThat(file)
                        .hasOnlyCoveredLines(1, 2, 3)
                        .hasNoMissedLines()
                        .hasPartiallyCoveredLines(new TreeMap<>(Map.of(3, 1))));
    }
}
