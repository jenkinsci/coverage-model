package edu.hm.hafner.coverage.parser;

import static edu.hm.hafner.coverage.Metric.*;
import static edu.hm.hafner.coverage.Metric.CLASS;
import static edu.hm.hafner.coverage.Metric.FILE;
import static edu.hm.hafner.coverage.assertions.Assertions.*;

import edu.hm.hafner.coverage.ClassNode;
import edu.hm.hafner.coverage.CoverageParser;
import edu.hm.hafner.coverage.CoverageParser.ParsingException;
import edu.hm.hafner.coverage.CoverageParser.ProcessingMode;
import edu.hm.hafner.coverage.MethodNode;
import edu.hm.hafner.coverage.Metric;
import edu.hm.hafner.coverage.MetricAggregation;
import edu.hm.hafner.coverage.Node;
import edu.hm.hafner.coverage.Value;
import java.util.Locale;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.DefaultLocale;
import org.junitpioneer.jupiter.Issue;

@DefaultLocale("en")
class MetricsParserTest extends AbstractParserTest {
    @Override
    CoverageParser createParser(final ProcessingMode processingMode) {
        return new MetricsParser(processingMode);
    }

    @Override
    protected String getFolder() {
        return "metrics";
    }

    @Test
    void shouldParseAllMetrics() {
        var tree = readReport("all-metrics.xml");

        assertThat(tree.getAll(MODULE)).hasSize(1);
        assertThat(tree.getAll(PACKAGE)).hasSize(1);
        assertThat(tree.getAll(FILE)).hasSize(13);
        assertThat(tree.getAll(CLASS)).hasSize(26);
        assertThat(tree.getAll(METHOD)).hasSize(205);

        assertThat(tree)
                .hasOnlyMetrics(
                        CYCLOMATIC_COMPLEXITY,
                        LOC,
                        NCSS,
                        COGNITIVE_COMPLEXITY,
                        NPATH_COMPLEXITY,
                        ACCESS_TO_FOREIGN_DATA,
                        COHESION,
                        FAN_OUT,
                        NUMBER_OF_ACCESSORS,
                        WEIGHT_OF_CLASS,
                        WEIGHED_METHOD_COUNT);

        var ensure = tree.findClass("edu.hm.hafner.util.Ensure");
        assertThat(ensure).isPresent().hasValueSatisfying(this::verifyEnsureClassNode);

        assertThat(tree.aggregateValues())
                .filteredOn(value -> value.getMetric() != COHESION && value.getMetric() != WEIGHT_OF_CLASS)
                .containsOnly(
                        new Value(CYCLOMATIC_COMPLEXITY, 355),
                        new Value(NCSS, 1199),
                        new Value(LOC, 3859),
                        new Value(COGNITIVE_COMPLEXITY, 172),
                        new Value(NPATH_COMPLEXITY, 432),
                        new Value(ACCESS_TO_FOREIGN_DATA, 87),
                        new Value(FAN_OUT, 224),
                        new Value(NUMBER_OF_ACCESSORS, 14),
                        new Value(WEIGHED_METHOD_COUNT, 354));
        // percentages without parts: the overall value is the mean of all 24 classes
        assertThat(tree.getValue(COHESION))
                .hasValueSatisfying(value -> assertThat(value.asDouble()).isCloseTo(0.1359, Offset.offset(0.001)));
        assertThat(tree.getValue(WEIGHT_OF_CLASS))
                .hasValueSatisfying(value -> assertThat(value.asDouble()).isCloseTo(0.8365, Offset.offset(0.001)));
        assertThat(tree.getValue(COHESION, MetricAggregation.MAXIMUM)).contains(new Value(COHESION, 5, 7));
        assertThat(tree.getValue(WEIGHT_OF_CLASS, MetricAggregation.MAXIMUM)).contains(new Value(WEIGHT_OF_CLASS, 1));

        assertThat(tree.getValue(CYCLOMATIC_COMPLEXITY)).hasValueSatisfying(value -> {
            assertThat(value.asText(Locale.ENGLISH)).isEqualTo("355");
            assertThat(value.asInteger()).isEqualTo(355);
            assertThat(value.asDouble()).isEqualTo(355.0);
        });
    }

    private void verifyEnsureClassNode(final ClassNode classNode) {
        assertThat(classNode).hasName("edu.hm.hafner.util.Ensure").hasValueMetrics(NCSS);
        assertThat(classNode.aggregateValues())
                .contains(
                        new Value(CYCLOMATIC_COMPLEXITY, 14),
                        new Value(NCSS, 149),
                        new Value(LOC, 734),
                        new Value(COGNITIVE_COMPLEXITY, 0),
                        new Value(NPATH_COMPLEXITY, 12),
                        new Value(ACCESS_TO_FOREIGN_DATA, 4),
                        new Value(COHESION, 0),
                        new Value(FAN_OUT, 16),
                        new Value(NUMBER_OF_ACCESSORS, 0),
                        new Value(WEIGHT_OF_CLASS, 1),
                        new Value(WEIGHED_METHOD_COUNT, 14));
    }

    @Test
    void shouldParseMetrics() {
        var tree = readReport("metrics.xml");

        assertThat(tree.getAll(MODULE)).hasSize(1);
        assertThat(tree.getAll(PACKAGE)).hasSize(1);
        assertThat(tree.getAll(FILE)).hasSize(2);
        assertThat(tree.getAll(CLASS)).hasSize(3);
        assertThat(tree.getAll(METHOD)).hasSize(6);

        assertThat(tree).hasOnlyMetrics(CYCLOMATIC_COMPLEXITY, NPATH_COMPLEXITY, NCSS, COGNITIVE_COMPLEXITY);

        assertThat(tree.aggregateValues())
                .contains(
                        new Value(CYCLOMATIC_COMPLEXITY, 2),
                        new Value(NCSS, 1000),
                        new Value(COGNITIVE_COMPLEXITY, 0),
                        new Value(NPATH_COMPLEXITY, 2));

        assertThat(tree).hasName("testProject");

        assertThat(tree.getChildren())
                .hasSize(1)
                .element(0)
                .satisfies(packageNode -> assertThat(packageNode.getValue(NCSS)).contains(new Value(NCSS, 1000)))
                .satisfies(this::checkPackageNode);
    }

    private void checkPackageNode(final Node packageNode) {
        assertThat(packageNode).hasName("edu.hm.hafner.util").hasValueMetrics(NCSS);
        assertThat(packageNode.getChildren())
                .hasSize(2)
                .first()
                .satisfies(fileNode -> assertThat(fileNode.getValue(NCSS)).contains(new Value(NCSS, 500)))
                .satisfies(
                        fileNode -> assertThat(fileNode).hasName("Ensure.java").hasValueMetrics(NCSS))
                .satisfies(fileNode -> assertThat(fileNode.getChildren()).hasSize(2))
                .satisfies(
                        fileNode -> assertThat(fileNode.getChildren()).first().satisfies(this::checkEnsure))
                .satisfies(fileNode ->
                        assertThat(fileNode.getChildren()).element(1).satisfies(this::checkIterableCondition));
        assertThat(packageNode.getChildren())
                .element(1)
                .satisfies(fileNode -> assertThat(fileNode).hasName("FilteredLog.java"))
                .satisfies(this::checkFilteredLog);
    }

    private void checkIterableCondition(final Node node) {
        assertThat(node)
                .satisfies(classNode -> assertThat(classNode).hasName("edu.hm.hafner.util.IterableCondition"))
                .satisfies(classNode -> assertThat(classNode.getChildren()).hasSize(2))
                .satisfies(classNode -> assertThat(classNode.getChildren())
                        .element(0)
                        .satisfies(methodNode -> assertThat(methodNode)
                                .hasName("IterableCondition")
                                .hasId("IterableCondition#205"))
                        .satisfies(methodNode -> assertThat(methodNode).hasNoValueMetrics()))
                .satisfies(classNode -> assertThat(classNode.getChildren())
                        .element(1)
                        .satisfies(methodNode -> checkMethod(methodNode, "isNotEmpty", 216, COGNITIVE_COMPLEXITY, 0)));
    }

    private void checkEnsure(final Node node) {
        assertThat(node)
                .satisfies(classNode -> assertThat(classNode).hasName("edu.hm.hafner.util.Ensure"))
                .satisfies(classNode -> assertThat(classNode).hasValueMetrics(NCSS))
                .satisfies(classNode -> assertThat(classNode.getValue(NCSS)).contains(new Value(NCSS, 149)))
                .satisfies(classNode -> assertThat(classNode.getChildren())
                        .hasSize(1)
                        .first()
                        .satisfies(methodNode -> checkMethod(methodNode, "that", 47, COGNITIVE_COMPLEXITY, 0))
                        .satisfies(methodNode -> checkMethod(methodNode, "that", 47, CYCLOMATIC_COMPLEXITY, 1))
                        .satisfies(methodNode -> checkMethod(methodNode, "that", 47, NCSS, 2))
                        .satisfies(methodNode -> checkMethod(methodNode, "that", 47, NPATH_COMPLEXITY, 1)));
    }

    private void checkFilteredLog(final Node fileNode) {
        assertThat(fileNode.getChildren())
                .hasSize(1)
                .element(0)
                .satisfies(classNode -> assertThat(classNode)
                        .hasName("edu.hm.hafner.util.FilteredLog")
                        .hasValueMetrics(NCSS))
                .satisfies(classNode -> assertThat(classNode.getValue(NCSS)).contains(new Value(NCSS, 96)))
                .satisfies(classNode -> assertThat(classNode.getChildren()).hasSize(3))
                .satisfies(classNode -> assertThat(classNode.getChildren())
                        .element(0)
                        .satisfies(methodNode -> checkMethod(methodNode, "FilteredLog", 41, CYCLOMATIC_COMPLEXITY, 1)))
                .satisfies(classNode -> assertThat(classNode.getChildren())
                        .element(1)
                        .satisfies(methodNode -> checkMethod(methodNode, "FilteredLog", 51, NCSS, 2)))
                .satisfies(classNode -> assertThat(classNode.getChildren())
                        .element(2)
                        .satisfies(methodNode -> checkMethod(methodNode, "FilteredLog", 63, NPATH_COMPLEXITY, 1)));
    }

    private void checkMethod(
            final Node node, final String name, final int line, final Metric metric, final int expected) {
        assertThat(node)
                .isInstanceOfSatisfying(
                        MethodNode.class,
                        methodNode -> assertThat(methodNode)
                                .hasName(name)
                                .hasMethodName(name)
                                .hasLineNumber(line)
                                .hasId(name + "#" + line)
                                .hasValueMetrics(metric));
        assertThat(node.getValue(metric)).contains(new Value(metric, expected));
    }

    @Test
    void shouldHandleEmptyMetrics() {
        var tree = readReport("metrics-exception.xml");

        assertThat(tree.getAll(MODULE)).hasSize(1);
        assertThat(tree.getAll(PACKAGE)).hasSize(1);
        assertThat(tree.getAll(FILE)).hasSize(2);
        assertThat(tree.getAll(CLASS)).hasSize(2);
        assertThat(tree.getAll(METHOD)).isEmpty();

        assertThat(tree)
                .hasOnlyMetrics(
                        LOC,
                        NCSS,
                        ACCESS_TO_FOREIGN_DATA,
                        COHESION,
                        FAN_OUT,
                        NUMBER_OF_ACCESSORS,
                        WEIGHT_OF_CLASS,
                        WEIGHED_METHOD_COUNT);

        assertThat(tree.aggregateValues()).contains(new Value(LOC, 10), new Value(NCSS, 2));

        assertThat(LOC.getTargetNodes(tree).stream().map(n -> n.getValue(LOC))).hasSize(2);
    }

    /**
     * Reads a report of the Archimetrics Maven plugin: the module {@code bookshop-orders} of a small demo project with
     * two packages and seven classes. The report contains the architecture metrics and the metrics that PMD reports as
     * well (lines of code, statements, cyclomatic and cognitive complexity).
     */
    @Test
    void shouldParseArchitectureMetrics() {
        var tree = readReport("archimetrics.xml");

        assertThat(tree).hasName("bookshop-orders");
        assertThat(tree.getAll(PACKAGE)).hasSize(2);
        assertThat(tree.getAll(FILE)).hasSize(7);
        assertThat(tree.getAll(CLASS)).hasSize(7);
        assertThat(tree.getAll(METHOD)).hasSize(22);

        // the dependency counts of the module are stored directly below <metrics>: these elements are skipped
        assertThat(tree).hasNoValues();
        assertThat(tree)
                .hasOnlyMetrics(
                        LOC,
                        NCSS,
                        CYCLOMATIC_COMPLEXITY,
                        COGNITIVE_COMPLEXITY,
                        AFFERENT_COUPLING,
                        EFFERENT_COUPLING,
                        INSTABILITY,
                        ABSTRACTNESS,
                        DISTANCE_FROM_MAIN_SEQUENCE,
                        CYCLIC_DEPENDENCIES,
                        USED_DEPENDENCIES);

        assertThat(tree.findPackage("demo.bookshop.orders")).hasValueSatisfying(this::verifyOrdersPackage);
        assertThat(tree.findPackage("demo.bookshop.orders.pricing")).hasValueSatisfying(this::verifyPricingPackage);

        // two dependencies of Order lead back to it: its customer and its lines
        assertThat(tree.findClass("demo.bookshop.orders.Order"))
                .hasValueSatisfying(order -> assertThat(order)
                        .hasOnlyValues(
                                new Value(AFFERENT_COUPLING, 7),
                                new Value(EFFERENT_COUPLING, 3),
                                new Value(CYCLIC_DEPENDENCIES, 2),
                                new Value(USED_DEPENDENCIES, 1),
                                new Value(LOC, 30),
                                new Value(NCSS, 17)));

        // package metrics: the overall value of the module is the mean of the values of the two packages
        assertThat(tree.getValue(INSTABILITY)).contains(new Value(INSTABILITY, 9429, 20_000));
        assertThat(tree.getValue(ABSTRACTNESS)).contains(new Value(ABSTRACTNESS, 1, 8));
        assertThat(tree.getValue(DISTANCE_FROM_MAIN_SEQUENCE))
                .contains(new Value(DISTANCE_FROM_MAIN_SEQUENCE, 9071, 20_000));
        assertThat(tree.getValue(INSTABILITY, MetricAggregation.MAXIMUM)).contains(new Value(INSTABILITY, 4, 5));

        // coupling is reported for packages and classes: the overall value of the module is the mean of the classes
        assertThat(tree.getValue(AFFERENT_COUPLING)).contains(new Value(AFFERENT_COUPLING, 23, 7));
        assertThat(tree.getValue(AFFERENT_COUPLING, MetricAggregation.MAXIMUM))
                .contains(new Value(AFFERENT_COUPLING, 7));
        assertThat(tree.getValue(EFFERENT_COUPLING)).contains(new Value(EFFERENT_COUPLING, 25, 7));
        assertThat(tree.getValue(EFFERENT_COUPLING, MetricAggregation.MAXIMUM))
                .contains(new Value(EFFERENT_COUPLING, 8));

        // used dependencies: the overall value of the module is the mean of the classes
        assertThat(tree.getValue(USED_DEPENDENCIES)).contains(new Value(USED_DEPENDENCIES, 4, 7));

        // cyclic dependencies: the overall value of the module is the sum of the classes
        assertThat(tree.getValue(CYCLIC_DEPENDENCIES)).contains(new Value(CYCLIC_DEPENDENCIES, 4));
        assertThat(tree.getValue(CYCLIC_DEPENDENCIES, MetricAggregation.MAXIMUM))
                .contains(new Value(CYCLIC_DEPENDENCIES, 2));

        // the metrics that are also part of the PMD reports are aggregated as before
        assertThat(tree.aggregateValues())
                .contains(
                        new Value(LOC, 168),
                        new Value(NCSS, 98),
                        new Value(CYCLOMATIC_COMPLEXITY, 38),
                        new Value(COGNITIVE_COMPLEXITY, 19));
        assertThat(tree.getValue(CYCLOMATIC_COMPLEXITY, MetricAggregation.MAXIMUM))
                .contains(new Value(CYCLOMATIC_COMPLEXITY, 11));
    }

    private void verifyOrdersPackage(final Node orders) {
        assertThat(orders)
                .hasValueMetrics(
                        AFFERENT_COUPLING, EFFERENT_COUPLING, INSTABILITY, ABSTRACTNESS, DISTANCE_FROM_MAIN_SEQUENCE);
        // a package uses its own values, even if its classes provide values for the same metric
        assertThat(orders.getValue(AFFERENT_COUPLING)).contains(new Value(AFFERENT_COUPLING, 6));
        assertThat(orders.getValue(EFFERENT_COUPLING)).contains(new Value(EFFERENT_COUPLING, 1));
        assertThat(orders.getValue(INSTABILITY)).contains(new Value(INSTABILITY, 1429, 10_000));
        assertThat(orders.getValue(ABSTRACTNESS)).contains(new Value(ABSTRACTNESS, 0));
        assertThat(orders.getValue(DISTANCE_FROM_MAIN_SEQUENCE))
                .contains(new Value(DISTANCE_FROM_MAIN_SEQUENCE, 8571, 10_000));
        // class metrics are derived from the three classes of the package
        assertThat(orders.getValue(CYCLIC_DEPENDENCIES)).contains(new Value(CYCLIC_DEPENDENCIES, 4));
        assertThat(orders.getValue(USED_DEPENDENCIES)).contains(new Value(USED_DEPENDENCIES, 2, 3));
        assertThat(orders.getValue(LOC)).contains(new Value(LOC, 91));
    }

    private void verifyPricingPackage(final Node pricing) {
        assertThat(pricing.getValue(INSTABILITY)).hasValueSatisfying(value -> {
            assertThat(value).isEqualTo(new Value(INSTABILITY, 4, 5));
            assertThat(value.asDouble()).isEqualTo(0.8);
            assertThat(value.asText(Locale.ENGLISH)).isEqualTo("80.00%");
        });
        assertThat(pricing.getValue(ABSTRACTNESS)).contains(new Value(ABSTRACTNESS, 1, 4));
        assertThat(pricing.getValue(DISTANCE_FROM_MAIN_SEQUENCE))
                .hasValueSatisfying(
                        value -> assertThat(value.asText(Locale.ENGLISH)).isEqualTo("5.00%"));
        assertThat(pricing.getValue(CYCLIC_DEPENDENCIES)).contains(new Value(CYCLIC_DEPENDENCIES, 0));
        assertThat(pricing.getValue(CYCLOMATIC_COMPLEXITY)).contains(new Value(CYCLOMATIC_COMPLEXITY, 20));
    }

    @Test
    void shouldFailWhenParsingInvalidFiles() {
        assertThatExceptionOfType(ParsingException.class).isThrownBy(() -> readReport("/design.puml"));
    }

    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/438")
    void shouldIgnoreDuplicateClassMetrics() {
        var tree = readReport("duplicate-class-metrics.xml", ProcessingMode.IGNORE_ERRORS);

        assertThat(tree.getAll(CLASS))
                .extracting(Node::getName)
                .containsExactlyInAnyOrder("shop.Cart", "shop.Shop", "shop.Labels.Helper");

        assertThat(tree.findClass("shop.Cart"))
                .hasValueSatisfying(cart -> assertThat(cart.getValues()).containsExactly(new Value(LOC, 17)));
        assertThat(tree.findClass("shop.Shop")).hasValueSatisfying(shop -> {
            assertThat(shop.getValues()).containsExactlyInAnyOrder(new Value(LOC, 24), new Value(NCSS, 9));
            assertThat(shop.getAllMethodNodes())
                    .extracting(MethodNode::getMethodName)
                    .containsExactlyInAnyOrder("checkout", "run");
        });
        assertThat(tree.findClass("shop.Labels.Helper"))
                .hasValueSatisfying(helper -> assertThat(helper.getValues()).containsExactly(new Value(LOC, 12)));

        assertThat(getLog().hasErrors()).isTrue();
        assertThat(getLog().getErrorMessages())
                .contains(
                        "Found a duplicate metric 'LOC' in 'duplicate-class-metrics.xml' for 'shop.Shop': keeping 'Lines of Code: 24' and ignoring 'Lines of Code: 8'",
                        "Found a duplicate metric 'NCSS' in 'duplicate-class-metrics.xml' for 'shop.Shop': keeping 'Non Commenting Source Statements: 9' and ignoring 'Non Commenting Source Statements: 3'",
                        "Found a duplicate metric 'LOC' in 'duplicate-class-metrics.xml' for 'shop.Labels.Helper': keeping 'Lines of Code: 12' and ignoring 'Lines of Code: 6'");
    }

    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/438")
    void shouldFailOnDuplicateClassMetricsInFailFastMode() {
        assertThatExceptionOfType(ParsingException.class)
                .isThrownBy(() -> readReport("duplicate-class-metrics.xml", ProcessingMode.FAIL_FAST))
                .withCauseInstanceOf(IllegalArgumentException.class)
                .withMessageContaining("duplicate-class-metrics.xml")
                .withMessageContaining("shop.Shop")
                .withMessageContaining("LOC")
                .withMessageContaining("Lines of Code: 24")
                .withMessageContaining("ignoreErrors=true");
    }

    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/438")
    void shouldIgnoreDuplicateMethods() {
        var tree = readReport("duplicate-methods.xml", ProcessingMode.IGNORE_ERRORS);

        assertThat(tree.getAll(CLASS)).extracting(Node::getName).containsExactlyInAnyOrder("shop.Shop", "shop.Cart");

        assertThat(tree.findClass("shop.Cart"))
                .hasValueSatisfying(cart -> assertThat(cart.getValues()).containsExactly(new Value(LOC, 17)));
        assertThat(tree.findClass("shop.Shop")).hasValueSatisfying(shop -> {
            assertThat(shop.getValues()).containsExactlyInAnyOrder(new Value(LOC, 24), new Value(NCSS, 9));
            var methods = shop.getAllMethodNodes();
            assertThat(methods).extracting(Node::getId).containsExactlyInAnyOrder("run#14", "run#18", "checkout#22");
            assertThat(methods.stream().filter(m -> "run#14".equals(m.getId())).findFirst())
                    .hasValueSatisfying(m -> assertThat(m.getValues())
                            .containsExactlyInAnyOrder(new Value(NCSS, 2), new Value(CYCLOMATIC_COMPLEXITY, 1)));
            assertThat(methods.stream().filter(m -> "run#18".equals(m.getId())).findFirst())
                    .hasValueSatisfying(m -> assertThat(m.getValues()).containsExactly(new Value(NCSS, 3)));
            assertThat(methods.stream()
                            .filter(m -> "checkout#22".equals(m.getId()))
                            .findFirst())
                    .hasValueSatisfying(m -> assertThat(m.getValues()).containsExactly(new Value(NCSS, 5)));
        });

        assertThat(getLog().hasErrors()).isTrue();
        assertThat(getLog().getErrorMessages())
                .containsExactly(
                        "Errors",
                        "Found a duplicate method 'run#14' in 'duplicate-methods.xml' for 'shop.Shop': skipping duplicate method");
    }

    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/438")
    void shouldFailOnDuplicateMethodsInFailFastMode() {
        assertThatExceptionOfType(ParsingException.class)
                .isThrownBy(() -> readReport("duplicate-methods.xml", ProcessingMode.FAIL_FAST))
                .withCauseInstanceOf(IllegalArgumentException.class)
                .withMessageContaining("duplicate-methods.xml")
                .withMessageContaining("shop.Shop")
                .withMessageContaining("[METHOD] run <14>")
                .withMessageContaining("ignoreErrors=true");
    }
}
