package edu.hm.hafner.coverage.parser;

import static org.assertj.core.api.Assertions.*;

import edu.hm.hafner.coverage.Coverage;
import edu.hm.hafner.coverage.CoverageParser;
import edu.hm.hafner.coverage.CoverageParser.ParsingException;
import edu.hm.hafner.coverage.CoverageParser.ProcessingMode;
import edu.hm.hafner.coverage.Metric;
import edu.hm.hafner.coverage.Node;
import java.io.StringReader;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.DefaultLocale;

/** Tests for {@link Trace32Parser} - focuses on single file reports. */
class Trace32ParserTest extends AbstractParserTest {
    @Override
    CoverageParser createParser(final ProcessingMode processingMode) {
        return new Trace32Parser(processingMode);
    }

    @Override
    protected String getFolder() {
        return "trace32";
    }

    @Test
    void testEmptyReport() {
        assertThatExceptionOfType(ParsingException.class).isThrownBy(() -> readReport("empty.xml"));
    }

    @Test
    void testInvalidReport() {
        assertThatExceptionOfType(ParsingException.class).isThrownBy(() -> readReport("trace32-invalid.xml"));
    }

    @Test
    void testParseListing() {
        var root = readReport("trace32-call.xml");

        // Check root name
        assertThat(root.getName()).isEqualTo("TRACE32 Coverage");

        // Check that class nodes are created
        var classes = root.getAll(Metric.CLASS);
        assertThat(classes).isNotEmpty();

        // Check class node names (anything, but empty)
        var classNames = classes.stream().map(Node::getName).collect(Collectors.toList());
        assertThat(classNames).isNotEmpty();

        // Check that file nodes collector exist, and verify its content
        var filesNode = classes.stream()
                .filter(node -> "TRACE32 Files".equals(node.getName()))
                .findFirst();
        assertThat(filesNode).isPresent();
        assertThat(filesNode.get().getAllFileNodes())
                .extracting(Node::getName)
                .containsExactlyInAnyOrder("coverage.c", "main.c", "gesf2.c", "libgcc2.c", "start.sx", "floatsisf.c");
        assertThat(filesNode.get().getMetrics())
                .containsExactlyInAnyOrder(Metric.FILE, Metric.CLASS, Metric.FUNCTION_CALL, Metric.BYTES);

        // Check that package nodes are NOT created
        var packages = root.getAll(Metric.PACKAGE);
        assertThat(packages).isEmpty();
    }

    @Test
    void testCallCoverage() {
        var root = readReport("trace32-call.xml");

        assertThat(root.getValue(Metric.FUNCTION_CALL)).isPresent().get().satisfies(coverage -> {
            var cov = (Coverage) coverage;
            assertThat(cov.getCovered()).isEqualTo(131);
            assertThat(cov.getMissed()).isEqualTo(2);
        });

        assertThat(root.getValue(Metric.BYTES)).isPresent().get().satisfies(coverage -> {
            var cov = (Coverage) coverage;
            assertThat(cov.getCovered()).isEqualTo(9132);
            assertThat(cov.getMissed()).isEqualTo(1088);
        });
    }

    @Test
    void testConditionCoverage() {
        var root = readReport("trace32-cond.xml");

        assertThat(root.getValue(Metric.STMT_CC)).isPresent().get().satisfies(coverage -> {
            var cov = (Coverage) coverage;
            assertThat(cov.getCovered()).isEqualTo(500);
            assertThat(cov.getMissed()).isEqualTo(153);
        });

        assertThat(root.getValue(Metric.BYTES)).isPresent().get().satisfies(coverage -> {
            var cov = (Coverage) coverage;
            assertThat(cov.getCovered()).isEqualTo(9368);
            assertThat(cov.getMissed()).isEqualTo(1136);
        });

        assertThat(root.getValue(Metric.CONDITION)).isPresent().get().satisfies(coverage -> {
            var cov = (Coverage) coverage;
            assertThat(cov.getCovered()).isEqualTo(197);
            assertThat(cov.getMissed()).isEqualTo(145);
        });
    }

    @Test
    void testDecisionCoverage() {
        var root = readReport("trace32-dec.xml");

        assertThat(root.getValue(Metric.STMT_DC)).isPresent().get().satisfies(coverage -> {
            var cov = (Coverage) coverage;
            assertThat(cov.getCovered()).isEqualTo(512);
            assertThat(cov.getMissed()).isEqualTo(141);
        });

        assertThat(root.getValue(Metric.BYTES)).isPresent().get().satisfies(coverage -> {
            var cov = (Coverage) coverage;
            assertThat(cov.getCovered()).isEqualTo(9368);
            assertThat(cov.getMissed()).isEqualTo(1136);
        });

        assertThat(root.getValue(Metric.BRANCH)).isPresent().get().satisfies(coverage -> {
            var cov = (Coverage) coverage;
            assertThat(cov.getCovered()).isEqualTo(123);
            assertThat(cov.getMissed()).isEqualTo(103);
        });
    }

    @Test
    void testFunctionCoverage() {
        var root = readReport("trace32-func.xml");

        assertThat(root.getValue(Metric.FUNCTION_CALL)).isPresent().get().satisfies(coverage -> {
            var cov = (Coverage) coverage;
            assertThat(cov.getCovered()).isEqualTo(52);
            assertThat(cov.getMissed()).isEqualTo(1);
        });

        assertThat(root.getValue(Metric.BYTES)).isPresent().get().satisfies(coverage -> {
            var cov = (Coverage) coverage;
            assertThat(cov.getCovered()).isEqualTo(9132);
            assertThat(cov.getMissed()).isEqualTo(1088);
        });
    }

    @Test
    void testMcdcCoverage() {
        var root = readReport("trace32-mcdc.xml");

        assertThat(root.getValue(Metric.BRANCH)).isPresent().get().satisfies(coverage -> {
            var cov = (Coverage) coverage;
            assertThat(cov.getCovered()).isEqualTo(53);
            assertThat(cov.getMissed()).isEqualTo(60);
        });

        assertThat(root.getValue(Metric.CONDITION)).isPresent().get().satisfies(coverage -> {
            var cov = (Coverage) coverage;
            assertThat(cov.getCovered()).isEqualTo(197);
            assertThat(cov.getMissed()).isEqualTo(145);
        });

        assertThat(root.getValue(Metric.MCDC_PAIR)).isPresent().get().satisfies(coverage -> {
            var cov = (Coverage) coverage;
            assertThat(cov.getCovered()).isEqualTo(456);
            assertThat(cov.getMissed()).isEqualTo(197);
        });

        assertThat(root.getValue(Metric.BYTES)).isPresent().get().satisfies(coverage -> {
            var cov = (Coverage) coverage;
            assertThat(cov.getCovered()).isEqualTo(9368);
            assertThat(cov.getMissed()).isEqualTo(1136);
        });
    }

    @Test
    void testStatementCoverage() {
        var root = readReport("trace32-stmt.xml");

        assertThat(root.getValue(Metric.INSTRUCTION)).isPresent().get().satisfies(coverage -> {
            var cov = (Coverage) coverage;
            assertThat(cov.getCovered()).isEqualTo(618);
            assertThat(cov.getMissed()).isEqualTo(35);
        });

        assertThat(root.getValue(Metric.BYTES)).isPresent().get().satisfies(coverage -> {
            var cov = (Coverage) coverage;
            assertThat(cov.getCovered()).isEqualTo(9780);
            assertThat(cov.getMissed()).isEqualTo(724);
        });
    }

    @Test
    void testObjectCodeCoverage() {
        var root = readReport("trace32-objcode.xml");

        assertThat(root.getValue(Metric.BYTES)).isPresent().get().satisfies(coverage -> {
            var cov = (Coverage) coverage;
            assertThat(cov.getCovered()).isEqualTo(9132);
            assertThat(cov.getMissed()).isEqualTo(1088);
        });

        assertThat(root.getValue(Metric.BRANCH)).isPresent().get().satisfies(coverage -> {
            var cov = (Coverage) coverage;
            assertThat(cov.getCovered()).isEqualTo(375);
            assertThat(cov.getMissed()).isEqualTo(149);
        });
    }

    @Test
    void shouldReadCompleteFunctionNamesContainingXmlEntities() {
        var report = """
                <TRACE32><coverage><COVerage.EXPORT.ListFunc metric="stmt">
                <module>
                <tree>\\\\app\\math</tree><lines>10</lines><linesok>5</linesok><bytes>40</bytes><bytesok>20</bytesok>
                <function>
                <tree>\\\\app\\math\\max&lt;int&gt;</tree>
                <lines>4</lines><linesok>4</linesok><bytes>16</bytes><bytesok>16</bytesok></function>
                <function>
                <tree>\\\\app\\math\\max&lt;float&gt;</tree>
                <lines>6</lines><linesok>1</linesok><bytes>24</bytes><bytesok>4</bytesok></function>
                <total>
                <lines>10</lines><linesok>5</linesok><bytes>40</bytes><bytesok>20</bytesok></total>
                </module></COVerage.EXPORT.ListFunc></coverage></TRACE32>
                """;

        var root = new Trace32Parser().parse(new StringReader(report), "trace32.xml", getLog());

        assertThat(root.getAll(Metric.CLASS))
                .extracting(Node::getName)
                .containsExactlyInAnyOrder("app", "math", "max<int>", "max<float>", "TRACE32 Files");
        assertThat(root.findClass("max<int>"))
                .hasValueSatisfying(node -> assertThat(node.getValue(Metric.INSTRUCTION))
                        .contains(Coverage.valueOf(Metric.INSTRUCTION, "4/4")));
        assertThat(root.findClass("max<float>"))
                .hasValueSatisfying(node -> assertThat(node.getValue(Metric.INSTRUCTION))
                        .contains(Coverage.valueOf(Metric.INSTRUCTION, "1/6")));
    }

    @Test
    void shouldReadReportWithoutWhitespaceBetweenElements() {
        var report = "<TRACE32><coverage><COVerage.EXPORT.ListFunc metric=\"stmt\"><module><tree>app</tree>"
                + "<function><tree>app\\main</tree><lines>4</lines><linesok>3</linesok></function>"
                + "<total><lines>4</lines><linesok>3</linesok></total>"
                + "</module></COVerage.EXPORT.ListFunc></coverage></TRACE32>";

        var root = new Trace32Parser().parse(new StringReader(report), "trace32.xml", getLog());

        assertThat(root.findClass("main"))
                .hasValueSatisfying(node -> assertThat(node.getValue(Metric.INSTRUCTION))
                        .contains(Coverage.valueOf(Metric.INSTRUCTION, "3/4")));
    }

    @Test
    @DefaultLocale("tr-TR")
    void shouldReadMetricsIndependentlyOfDefaultLocale() {
        var root = readReport("trace32-stmt.xml");

        assertThat(root.getValue(Metric.INSTRUCTION))
                .isPresent()
                .get()
                .isInstanceOfSatisfying(
                        Coverage.class,
                        coverage -> assertThat(coverage.getTotal()).isPositive());
    }
}
