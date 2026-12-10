package edu.hm.hafner.coverage;

import static edu.hm.hafner.coverage.assertions.Assertions.assertThat;

import edu.hm.hafner.coverage.Coverage.CoverageBuilder;
import edu.hm.hafner.coverage.Metric.Computation;
import edu.hm.hafner.coverage.Metric.MetricValueType;
import java.util.Arrays;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Verifies the aggregation of {@link MetricValueType#FILE_METRIC file metrics}. These metrics are reported by tools
 * that know only the affected files (e.g., static analysis warnings or version control statistics). Therefore, the
 * values are stored in the file nodes and need to be merged with trees that contain classes and methods.
 */
class FileMetricTest {
    private static final String PACKAGE = "edu.hm.hafner";
    private static final String FIRST_FILE = "First.java";
    private static final String SECOND_FILE = "Second.java";

    private static Stream<Metric> fileMetrics() {
        return Arrays.stream(Metric.values()).filter(metric -> metric.getType() == MetricValueType.FILE_METRIC);
    }

    private static Stream<Metric> summableFileMetrics() {
        return fileMetrics().filter(metric -> metric.getComputation() == Computation.SUM);
    }

    private static Stream<Metric> distinctFileMetrics() {
        return fileMetrics().filter(metric -> metric.getComputation() == Computation.DISTINCT);
    }

    @Test
    void shouldDefineFileMetrics() {
        assertThat(fileMetrics())
                .containsExactly(
                        Metric.WARNINGS,
                        Metric.BUGS,
                        Metric.ERRORS,
                        Metric.DUPLICATIONS,
                        Metric.VULNERABILITIES,
                        Metric.AUTHORS,
                        Metric.COMMITS,
                        Metric.CODE_CHURN);
        assertThat(distinctFileMetrics()).containsExactly(Metric.AUTHORS, Metric.COMMITS);
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("fileMetrics")
    void shouldUseFilesAsTargetNodes(final Metric metric) {
        var module = createCoverageTree().merge(createFileMetricTree(metric, 3, 7));

        assertThat(metric.getTargetNodeMetric()).isEqualTo(Metric.FILE);
        assertThat(metric.getTargetNodes(module))
                .extracting(Node::getName)
                .containsExactlyInAnyOrder(FIRST_FILE, SECOND_FILE);
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("summableFileMetrics")
    void shouldAggregateFileValuesAfterMergeWithCoverageTree(final Metric metric) {
        var module = createCoverageTree().merge(createFileMetricTree(metric, 3, 7));

        assertThat(module.getValue(metric)).contains(new Value(metric, 10));
        assertThat(module.getValue(metric, MetricAggregation.MAXIMUM)).contains(new Value(metric, 7));
        assertThat(module.getValue(metric, MetricAggregation.MINIMUM)).contains(new Value(metric, 3));

        var firstFile = module.findFile(PACKAGE + "/" + FIRST_FILE).orElseThrow();
        assertThat(firstFile.getValue(metric)).contains(new Value(metric, 3));
        assertThat(firstFile.getValue(metric, MetricAggregation.MAXIMUM)).contains(new Value(metric, 3));
        assertThat(firstFile.getValue(metric, MetricAggregation.MINIMUM)).contains(new Value(metric, 3));

        assertThat(module.getValue(Metric.LINE))
                .contains(new CoverageBuilder()
                        .withMetric(Metric.LINE)
                        .withCovered(6)
                        .withMissed(14)
                        .build());
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("summableFileMetrics")
    void shouldAggregateClassValuesPerFile(final Metric metric) {
        var module = new ModuleNode("module");
        var packageNode = new PackageNode(PACKAGE);
        module.addChild(packageNode);

        var firstFile = createFile(FIRST_FILE);
        firstFile.addChild(createClass("First", metric, 2));
        firstFile.addChild(createClass("FirstInner", metric, 2));
        packageNode.addChild(firstFile);

        var secondFile = createFile(SECOND_FILE);
        secondFile.addChild(createClass("Second", metric, 3));
        packageNode.addChild(secondFile);

        assertThat(module.getValue(metric)).contains(new Value(metric, 7));
        assertThat(module.getValue(metric, MetricAggregation.MAXIMUM)).contains(new Value(metric, 4));
        assertThat(module.getValue(metric, MetricAggregation.MINIMUM)).contains(new Value(metric, 3));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("distinctFileMetrics")
    void shouldNotSumDistinctElementsOfFiles(final Metric metric) {
        var module = createCoverageTree().merge(createFileMetricTree(metric, 3, 7));

        assertThat(module.getValue(metric)).isEmpty();
        assertThat(module.getValue(metric, MetricAggregation.MAXIMUM)).contains(new Value(metric, 7));
        assertThat(module.getValue(metric, MetricAggregation.MINIMUM)).contains(new Value(metric, 3));
        assertThat(module.aggregateValues()).extracting(Value::getMetric).doesNotContain(metric);

        var firstFile = module.findFile(PACKAGE + "/" + FIRST_FILE).orElseThrow();
        assertThat(firstFile.getValue(metric)).contains(new Value(metric, 3));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("distinctFileMetrics")
    void shouldUseStoredValueOfDistinctElements(final Metric metric) {
        var module = createFileMetricTree(metric, 3, 7);
        module.addValue(new Value(metric, 8));

        assertThat(module.getValue(metric)).contains(new Value(metric, 8));
        assertThat(module.getValue(metric, MetricAggregation.MAXIMUM)).contains(new Value(metric, 7));
        assertThat(module.getChildren())
                .first()
                .satisfies(
                        packageNode -> assertThat(packageNode.getValue(metric)).isEmpty());
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("fileMetrics")
    void shouldKeepWorseFileValueWhenMergingTheSameMetric(final Metric metric) {
        var module = createFileMetricTree(metric, 3, 7).merge(createFileMetricTree(metric, 5, 2));

        assertThat(module.findFile(PACKAGE + "/" + FIRST_FILE).orElseThrow().getValue(metric))
                .contains(new Value(metric, 5));
        assertThat(module.findFile(PACKAGE + "/" + SECOND_FILE).orElseThrow().getValue(metric))
                .contains(new Value(metric, 7));
    }

    @Test
    void shouldKeepFileValuesOfBothFilesWhenMerging() {
        var module = createFileMetricTree(Metric.AUTHORS, 3, 7)
                .merge(createFileMetricTree(Metric.CYCLOMATIC_COMPLEXITY, 10, 20));

        var firstFile = module.findFile(PACKAGE + "/" + FIRST_FILE).orElseThrow();
        assertThat(firstFile.getValue(Metric.AUTHORS)).contains(new Value(Metric.AUTHORS, 3));
        assertThat(firstFile.getValue(Metric.CYCLOMATIC_COMPLEXITY))
                .contains(new Value(Metric.CYCLOMATIC_COMPLEXITY, 10));

        var secondFile = module.findFile(PACKAGE + "/" + SECOND_FILE).orElseThrow();
        assertThat(secondFile.getValue(Metric.AUTHORS)).contains(new Value(Metric.AUTHORS, 7));
        assertThat(secondFile.getValue(Metric.CYCLOMATIC_COMPLEXITY))
                .contains(new Value(Metric.CYCLOMATIC_COMPLEXITY, 20));
    }

    private ClassNode createClass(final String name, final Metric metric, final int value) {
        var classNode = new ClassNode(PACKAGE + "." + name);
        classNode.addValue(new Value(metric, value));
        return classNode;
    }

    private ModuleNode createCoverageTree() {
        var module = new ModuleNode("module");
        var packageNode = new PackageNode(PACKAGE);
        module.addChild(packageNode);

        var firstFile = createFile(FIRST_FILE);
        firstFile.addChild(createCoverageClass("First", 5, 5));
        packageNode.addChild(firstFile);

        var secondFile = createFile(SECOND_FILE);
        secondFile.addChild(createCoverageClass("Second", 1, 9));
        packageNode.addChild(secondFile);

        return module;
    }

    private ClassNode createCoverageClass(final String name, final int covered, final int missed) {
        var classNode = new ClassNode(PACKAGE + "." + name);
        classNode.addValue(new CoverageBuilder()
                .withMetric(Metric.LINE)
                .withCovered(covered)
                .withMissed(missed)
                .build());
        return classNode;
    }

    private ModuleNode createFileMetricTree(final Metric metric, final int firstValue, final int secondValue) {
        var module = new ModuleNode("module");
        var packageNode = new PackageNode(PACKAGE);
        module.addChild(packageNode);

        var firstFile = createFile(FIRST_FILE);
        firstFile.addValue(new Value(metric, firstValue));
        packageNode.addChild(firstFile);

        var secondFile = createFile(SECOND_FILE);
        secondFile.addValue(new Value(metric, secondValue));
        packageNode.addChild(secondFile);

        return module;
    }

    private FileNode createFile(final String fileName) {
        return new FileNode(fileName, PACKAGE + "/" + fileName);
    }
}
