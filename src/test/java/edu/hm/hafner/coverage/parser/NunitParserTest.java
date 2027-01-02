package edu.hm.hafner.coverage.parser;

import static edu.hm.hafner.coverage.assertions.Assertions.*;

import edu.hm.hafner.coverage.ClassNode;
import edu.hm.hafner.coverage.CoverageParser;
import edu.hm.hafner.coverage.CoverageParser.ParsingException;
import edu.hm.hafner.coverage.CoverageParser.ProcessingMode;
import edu.hm.hafner.coverage.Metric;
import edu.hm.hafner.coverage.ModuleNode;
import edu.hm.hafner.coverage.Node;
import edu.hm.hafner.coverage.PackageNode;
import edu.hm.hafner.coverage.TestCase;
import edu.hm.hafner.coverage.TestCase.TestResult;
import edu.hm.hafner.coverage.Value;
import java.io.StringReader;
import java.util.Collection;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.stream.Collectors;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.Issue;

class NunitParserTest extends AbstractParserTest {
    @Test
    void shouldReadNunit2ResultStatuses() {
        var xml = """
                <test-results><test-suite name="Fixture"><results>
                  <test-case name="passes" executed="True" result="Success" />
                  <test-case name="fails" executed="True" result="Failure" />
                  <test-case name="errors" executed="True" result="Error" />
                  <test-case name="ignored" executed="False" result="Ignored" />
                  <test-case name="broken" executed="False" result="NotRunnable" />
                </results></test-suite></test-results>
                """;
        var tree = new NunitParser().parse(new StringReader(xml), "nunit2.xml", getLog());
        var tests = ((ClassNode) tree.getAll(Metric.CLASS).getFirst()).getTestCases();
        assertThat(tests)
                .extracting(TestCase::getTestName, TestCase::getResult)
                .containsExactlyInAnyOrder(
                        tuple("passes", TestResult.PASSED),
                        tuple("fails", TestResult.FAILED),
                        tuple("errors", TestResult.FAILED),
                        tuple("ignored", TestResult.SKIPPED),
                        tuple("broken", TestResult.FAILED));
    }

    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/424")
    void shouldAssignNunit2TestsToOuterSuiteAfterNestedSuite() {
        var xml = """
                <test-results>
                  <test-suite type="TestFixture" name="Calc">
                    <results>
                      <test-suite type="ParameterizedTest" name="Add">
                        <results>
                          <test-case name="Calc.Add(1,2)" executed="True" result="Success" />
                        </results>
                      </test-suite>
                      <test-case name="Calc.Divide" executed="True" result="Failure" />
                    </results>
                  </test-suite>
                </test-results>
                """;
        var tree = new NunitParser().parse(new StringReader(xml), "nunit2.xml", getLog());

        var classNamesByTest = tree.getAll(Metric.CLASS).stream()
                .map(ClassNode.class::cast)
                .map(ClassNode::getTestCases)
                .flatMap(Collection::stream)
                .collect(Collectors.toMap(TestCase::getTestName, TestCase::getClassName));
        assertThat(classNamesByTest).containsOnly(Map.entry("Calc.Add(1,2)", "Add"), Map.entry("Calc.Divide", "Calc"));
    }

    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/426")
    void shouldReadLegacyNunitStatusesWithoutResult() {
        var xml = """
                <test-results><test-suite name="Fixture"><results>
                  <test-case name="passes" executed="true" success="true" />
                  <test-case name="fails" executed="TRUE" success="false" />
                  <test-case name="ignored" executed="False" />
                  <test-case name="incomplete" executed="True" />
                  <test-case name="unknown" executed="unknown" success="True" />
                </results></test-suite></test-results>
                """;
        var tree = new NunitParser().parse(new StringReader(xml), "nunit-legacy.xml", getLog());
        var tests = ((ClassNode) tree.getAll(Metric.CLASS).getFirst()).getTestCases();
        assertThat(tests)
                .extracting(TestCase::getTestName, TestCase::getResult)
                .containsExactlyInAnyOrder(
                        Tuple.tuple("passes", TestResult.PASSED),
                        Tuple.tuple("fails", TestResult.FAILED),
                        Tuple.tuple("ignored", TestResult.SKIPPED),
                        Tuple.tuple("incomplete", TestResult.SKIPPED),
                        Tuple.tuple("unknown", TestResult.SKIPPED));
    }

    @Override
    CoverageParser createParser(final ProcessingMode processingMode) {
        return new NunitParser(processingMode);
    }

    @Override
    protected String getFolder() {
        return "nunit";
    }

    @Test
    void shouldReadReport() {
        var tree = readNunitReport("nunit.xml");
        assertThat(getPackage(tree)).hasName("-");
        assertThat(getFirstClass(tree)).hasName("Tests");
        assertThat(getFirstTest(tree).getDescription())
                .contains("Expected string length 4 but was 5. Strings differ at index 4");

        assertThat(tree.aggregateValues()).contains(new Value(Metric.TESTS, 4));
    }

    @Test
    void shouldReadReportInV2Format() {
        var tree = readNunitReport("nunit2-format.xml");
        assertThat(getPackage(tree)).hasName("-");
        assertThat(getFirstClass(tree)).hasName("MockTestFixture");
        assertThat(getFirstTest(tree).getDescription()).contains("Intentional failure");

        assertThat(tree.aggregateValues()).contains(new Value(Metric.TESTS, 28));
        var tests = tree.getAll(Metric.CLASS).stream()
                .map(ClassNode.class::cast)
                .map(ClassNode::getTestCases)
                .flatMap(Collection::stream)
                .toList();
        assertThat(tests)
                .filteredOn(test -> test.getResult() == TestResult.FAILED)
                .extracting(TestCase::getDescription)
                .contains("Method is not public", "No arguments were provided", "No suitable constructor was found");
        var results = tests.stream().map(TestCase::getResult).toList();
        assertThat(results).filteredOn(TestResult.PASSED::equals).hasSize(18);
        assertThat(results).filteredOn(TestResult.FAILED::equals).hasSize(5);
        assertThat(results).filteredOn(TestResult.SKIPPED::equals).hasSize(5);
    }

    @Test
    void shouldReadReportWithoutErrorMessage() {
        var tree = readNunitReport("nunit-no-message.xml");
        assertThat(getPackage(tree)).hasName("-");
        assertThat(getFirstClass(tree)).hasName("Tests");
        assertThat(getFirstTest(tree).getDescription()).contains("");
        assertThat(tree.aggregateValues()).contains(new Value(Metric.TESTS, 4));
    }

    @Test
    void shouldReadReportWithoutFailure() {
        var tree = readNunitReport("nunit-no-failure-block.xml");
        assertThat(getPackage(tree)).hasName("-");
        assertThat(getFirstClass(tree)).hasName("Tests");
        assertThat(getFirstTest(tree).getDescription()).contains("");
        assertThat(tree.aggregateValues()).contains(new Value(Metric.TESTS, 4));
    }

    private ModuleNode readNunitReport(final String fileName) {
        var tree = readReport(fileName);
        assertThat(tree).hasName(fileName);
        return tree;
    }

    @Test
    void shouldReadReportWithInvalidStatus() {
        var tree = readNunitReport("nunit-invalid-status.xml");
        assertThat(getPackage(tree)).hasName("-");
        assertThat(getFirstClass(tree)).hasName("Tests");
        assertThat(tree.aggregateValues()).contains(new Value(Metric.TESTS, 4));
    }

    private PackageNode getPackage(final Node node) {
        var children = node.getChildren();
        assertThat(children).hasSize(1).first().isInstanceOf(PackageNode.class);

        return (PackageNode) children.getFirst();
    }

    private ClassNode getFirstClass(final Node node) {
        var packageNode = getPackage(node);

        var children = packageNode.getChildren();
        assertThat(children).isNotEmpty().first().isInstanceOf(ClassNode.class);

        return (ClassNode) children.getFirst();
    }

    private TestCase getFirstTest(final Node node) {
        return node.getAll(Metric.CLASS).stream()
                .map(ClassNode.class::cast)
                .map(ClassNode::getTestCases)
                .flatMap(Collection::stream)
                .filter(test -> test.getResult() == TestResult.FAILED)
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("No failed test found"));
    }

    @Test
    void shouldFailWhenParsingInvalidFiles() {
        assertThatExceptionOfType(ParsingException.class).isThrownBy(() -> readReport("/design.puml"));
    }
}
