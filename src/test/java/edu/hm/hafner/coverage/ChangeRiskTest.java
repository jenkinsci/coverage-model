package edu.hm.hafner.coverage;

import static edu.hm.hafner.coverage.assertions.Assertions.*;

import edu.hm.hafner.coverage.Coverage.CoverageBuilder;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Tests the computation of the metric {@link Metric#CRAP}.
 *
 * @author Ullrich Hafner
 */
class ChangeRiskTest {
    @ParameterizedTest(name = "complexity {0}, covered {1}, missed {2} -> CRAP {3}")
    @CsvSource({
        "1, 5, 0, 1.00",
        "1, 0, 5, 2.00",
        "5, 0, 3, 30.00",
        "6, 0, 3, 42.00",
        "30, 10, 0, 30.00",
        "10, 1, 1, 22.50",
        "10, 2, 1, 13.70",
        "1000, 0, 1, 1001000.00",
        "4000, 1, 2, 4744741.00",
        "100000, 0, 1, 2147483647.00"
    })
    void shouldComputeScoreOfMethod(
            final int complexity, final int covered, final int missed, final String expectedScore) {
        var method = createMethod("method", complexity, covered, missed);

        assertThat(method.getMetrics()).contains(Metric.CRAP);
        assertThat(method.getValue(Metric.CRAP)).hasValueSatisfying(score -> {
            assertThat(score).hasMetric(Metric.CRAP);
            assertThat(score.asText(Locale.ENGLISH)).isEqualTo(expectedScore);
            assertThat(Value.valueOf(score.serialize())).isEqualTo(score);
        });
        assertThat(method.getValueMetrics()).doesNotContain(Metric.CRAP); // the score is not stored
    }

    @Test
    void shouldSkipMethodsWithoutComplexityOrLineCoverage() {
        var withoutComplexity = new MethodNode("coverage", "()V");
        withoutComplexity.addValue(createLineCoverage(1, 1));
        var withoutCoverage = new MethodNode("complexity", "()V");
        withoutCoverage.addValue(new Value(Metric.CYCLOMATIC_COMPLEXITY, 5));
        var withoutLines = createMethod("empty", 5, 0, 0);
        var unknownComplexity = createMethod("unknown", 0, 1, 1);

        var classNode = new ClassNode("class");
        classNode.addAllChildren(withoutComplexity, withoutCoverage, withoutLines, unknownComplexity);

        for (Node node : classNode.getAllMethodNodes()) {
            assertThat(node.getMetrics()).doesNotContain(Metric.CRAP);
            assertThat(node.getValue(Metric.CRAP)).isEmpty();
        }
        assertThat(classNode.getMetrics())
                .contains(Metric.LINE, Metric.CYCLOMATIC_COMPLEXITY)
                .doesNotContain(Metric.CRAP);
        assertThat(classNode.getValue(Metric.CRAP)).isEmpty();
    }

    @Test
    void shouldUseMaximumOfMethods() {
        var file = createFile(createMethod("good", 5, 4, 0), createMethod("bad", 5, 0, 4), createMethod("ok", 2, 1, 1));

        assertThat(file.getMetrics()).contains(Metric.CRAP);
        assertThat(file.getValue(Metric.CRAP)).contains(new Value(Metric.CRAP, 30));
        assertThat(file.getValue(Metric.CRAP, MetricAggregation.MAXIMUM)).contains(new Value(Metric.CRAP, 30));
        assertThat(file.getValue(Metric.CRAP, MetricAggregation.MINIMUM)).contains(new Value(Metric.CRAP, 2.5));
        assertThat(file.aggregateValues()).contains(new Value(Metric.CRAP, 30));
    }

    @Test
    void shouldComputeScoreOfMergedMethods() {
        var complexity = new MethodNode("method", "()V");
        complexity.addValue(new Value(Metric.CYCLOMATIC_COMPLEXITY, 6));
        var coverage = new MethodNode("method", "()V");
        coverage.addValue(createLineCoverage(0, 3));

        var merged = createFile(complexity).merge(createFile(coverage));

        assertThat(merged.getValue(Metric.CRAP)).contains(new Value(Metric.CRAP, 42));
    }

    @Test
    void shouldComputeDelta() {
        var reference = createFile(createMethod("method", 5, 4, 0));
        var current = createFile(createMethod("method", 5, 0, 4));

        assertThat(current.computeDelta(reference))
                .filteredOn(delta -> delta.getMetric() == Metric.CRAP)
                .singleElement()
                .satisfies(delta -> assertThat(delta.asText(Locale.ENGLISH)).isEqualTo("+25.00"));
    }

    private FileNode createFile(final MethodNode... methods) {
        var classNode = new ClassNode("class");
        classNode.addAllChildren(methods);
        var file = new FileNode("File.java", "src/File.java");
        file.addChild(classNode);
        return file;
    }

    private MethodNode createMethod(final String name, final int complexity, final int covered, final int missed) {
        var method = new MethodNode(name, "()V");
        method.addValue(new Value(Metric.CYCLOMATIC_COMPLEXITY, complexity));
        method.addValue(createLineCoverage(covered, missed));
        return method;
    }

    private Coverage createLineCoverage(final int covered, final int missed) {
        return new CoverageBuilder(Metric.LINE)
                .withCovered(covered)
                .withMissed(missed)
                .build();
    }
}
