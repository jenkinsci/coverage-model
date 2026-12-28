package edu.hm.hafner.coverage;

import static edu.hm.hafner.coverage.assertions.Assertions.*;

import edu.hm.hafner.coverage.Coverage.CoverageBuilder;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class MethodNodeTest extends AbstractNodeTest {
    @Override
    Node createNode(final String name) {
        return new MethodNode(name, StringUtils.EMPTY, 1234);
    }

    @Override
    Metric getMetric() {
        return Metric.METHOD;
    }

    @Test
    void shouldCreateMethodCoverageNode() {
        assertThat(new MethodNode("shouldCreateMethodCoverageNode()", "(Ljava/util/Map;)V", 16))
                .hasMetric(Metric.METHOD)
                .hasName("shouldCreateMethodCoverageNode()(Ljava/util/Map;)V")
                .hasMethodName("shouldCreateMethodCoverageNode()")
                .hasSignature("(Ljava/util/Map;)V")
                .hasLineNumber(16)
                .hasValidLineNumber()
                .isNotAggregation();
    }

    @Test
    void shouldGetValidLineNumber() {
        int validLineNumber = 5;
        var node = new MethodNode("main", "(Ljava/util/Map;)V", validLineNumber);

        assertThat(node).hasValidLineNumber().hasLineNumber(validLineNumber);

        int secondValidLineNumber = 1;
        var secondNode = new MethodNode("main", "(Ljava/util/Map;)V", secondValidLineNumber);
        assertThat(secondNode).hasValidLineNumber().hasLineNumber(secondValidLineNumber);
    }

    @ParameterizedTest(name = "[{index}] Compute method coverage based on {0} metric")
    @EnumSource(
            value = Metric.class,
            names = {"LINE", "BRANCH", "INSTRUCTION"})
    void shouldComputeMethodCoverage(final Metric targetMetric) {
        var builder = new CoverageBuilder().withMetric(Metric.METHOD);
        var notCovered = builder.withCovered(0).withMissed(1).build();
        var covered = builder.withCovered(1).withMissed(0).build();

        var node = new MethodNode("method", "signature");
        assertThat(node.getValue(Metric.METHOD)).isEmpty();

        node.addValue(
                builder.withMetric(targetMetric).withCovered(1).withMissed(0).build());
        assertThat(node.getValue(Metric.METHOD)).isPresent().contains(covered);

        node.replaceValue(
                builder.withMetric(targetMetric).withCovered(0).withMissed(1).build());
        assertThat(node.getValue(Metric.METHOD)).isPresent().contains(notCovered);
    }

    @Test
    void shouldCheckInvalidLineNumber() {
        // Given
        var node = new MethodNode("main", "(Ljava/util/Map;)V", -1);
        var secondNode = new MethodNode("main", "(Ljava/util/Map;)V", 0);

        // When & Then
        assertThat(node).doesNotHaveValidLineNumber();
        assertThat(secondNode).doesNotHaveValidLineNumber();
    }

    @Test
    void shouldCheckLineNumberZero() {
        // Given
        var node = new MethodNode("main", "(Ljava/util/Map;)V");

        // When & Then
        assertThat(node).hasMetric(Metric.METHOD).hasLineNumber(0);
    }

    @Test
    void shouldUseLineInIdOnlyIfSignatureIsMissing() {
        assertThat(new MethodNode("run", "", 12))
                .hasName("run")
                .hasMethodName("run")
                .hasId("run#12");
        assertThat(new MethodNode("run", "")).hasName("run").hasId("run");
        assertThat(new MethodNode("run", "()V", 12)).hasName("run()V").hasId("run()V");
    }

    @Test
    void shouldUseIndexInIdOfMethodsWithSameNameAndSignature() {
        var classNode = new ClassNode("Class");
        var first = classNode.createUniqueMethodNode("run", "()V");
        var second = classNode.createUniqueMethodNode("run", "()V");
        var third = classNode.createUniqueMethodNode("run", "()V");

        assertThat(classNode.getAllMethodNodes())
                .containsExactly(first, second, third)
                .allSatisfy(method -> assertThat(method)
                        .hasName("run()V")
                        .hasMethodName("run")
                        .hasSignature("()V"))
                .extracting(Node::getId)
                .containsExactly("run()V", "run-1()V", "run-2()V");
        assertThat(classNode.find(Metric.METHOD, "run-1()V")).contains(second);
        assertThat(classNode.copyTree()).isEqualTo(classNode);
        assertThat(classNode.merge(classNode.copyTree())).isEqualTo(classNode);
        assertThat(restore(second)).isEqualTo(second).hasId("run-1()V");
        assertThat(new MethodNode("run", "", 12, 1)).hasId("run-1#12");

        assertThat(classNode.createUniqueMethodNode("run-1", "()V"))
                .hasMethodName("run-1")
                .hasId("run-1-1()V");
    }

    @Test
    void shouldDistinguishOverloadedMethodsWithoutSignature() {
        var first = createMethodWithComplexity(10, 1);
        var second = createMethodWithComplexity(20, 2);
        var classNode = new ClassNode("Class");
        classNode.addAllChildren(first, second);

        assertThat(classNode).hasOnlyChildren(first, second);
        assertThat(classNode.find(Metric.METHOD, "run")).contains(first);
        assertThat(classNode.find(Metric.METHOD, "run#20")).contains(second);
        assertThat(classNode.find(Metric.METHOD, "run#30")).isEmpty();
        assertThat(classNode.find(Metric.CLASS, "run")).isEmpty();
        assertThat(classNode.findByHashCode(Metric.METHOD, "run".hashCode())).contains(first);
        assertThat(classNode.findByHashCode(Metric.METHOD, "run#20".hashCode())).contains(second);
        assertThat(classNode.findByHashCode(Metric.METHOD, "run#30".hashCode())).isEmpty();
        assertThat(classNode.findByHashCode(Metric.CLASS, "run".hashCode())).isEmpty();

        var duplicate = createMethodWithComplexity(10, 1);
        assertThatIllegalArgumentException().isThrownBy(() -> classNode.addChild(duplicate));
    }

    @Test
    void shouldMergeOverloadedMethodsWithoutSignatureByLine() {
        var left = new ClassNode("Class");
        left.addAllChildren(createMethodWithComplexity(10, 1), createMethodWithComplexity(20, 2));
        var right = new ClassNode("Class");
        right.addAllChildren(createMethodWithComplexity(20, 5), createMethodWithComplexity(30, 3));

        assertThat(left.merge(right))
                .hasOnlyChildren(
                        createMethodWithComplexity(10, 1),
                        createMethodWithComplexity(20, 5),
                        createMethodWithComplexity(30, 3));
    }

    private MethodNode createMethodWithComplexity(final int line, final int complexity) {
        var method = new MethodNode("run", "", line);
        method.addValue(new Value(Metric.CYCLOMATIC_COMPLEXITY, complexity));
        return method;
    }

    @Test
    void shouldRemoveLineFromNameOfOldSerializations() {
        assertThat(restore(new MethodNode("run#12", "", 12))).isEqualTo(new MethodNode("run", "", 12));

        assertThatNodeIsNotChanged(new MethodNode("run", "", 12));
        assertThatNodeIsNotChanged(new MethodNode("run#12", "", 2));
        assertThatNodeIsNotChanged(new MethodNode("run#0", ""));
        assertThatNodeIsNotChanged(new MethodNode("run#12", "()V", 12));
    }

    private void assertThatNodeIsNotChanged(final MethodNode node) {
        assertThat(restore(node)).isEqualTo(node);
    }

    private Node restore(final MethodNode node) {
        return restore(toByteArray(node));
    }
}
