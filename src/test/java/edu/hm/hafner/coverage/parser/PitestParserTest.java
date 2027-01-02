package edu.hm.hafner.coverage.parser;

import static edu.hm.hafner.coverage.Metric.*;
import static edu.hm.hafner.coverage.Metric.CLASS;
import static edu.hm.hafner.coverage.Metric.FILE;
import static edu.hm.hafner.coverage.assertions.Assertions.LIST;
import static edu.hm.hafner.coverage.assertions.Assertions.assertThat;
import static edu.hm.hafner.coverage.assertions.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.*;

import edu.hm.hafner.coverage.Coverage;
import edu.hm.hafner.coverage.CoverageParser;
import edu.hm.hafner.coverage.CoverageParser.ParsingException;
import edu.hm.hafner.coverage.CoverageParser.ProcessingMode;
import edu.hm.hafner.coverage.FileNode;
import edu.hm.hafner.coverage.Mutation;
import edu.hm.hafner.coverage.MutationAssert;
import edu.hm.hafner.coverage.MutationStatus;
import edu.hm.hafner.coverage.Node;
import java.util.List;
import org.assertj.core.api.InstanceOfAssertFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PitestParserTest extends AbstractParserTest {
    private static final String LOOKAHEAD_STREAM = "LookaheadStream.java";
    private static final String FILTERED_LOG = "FilteredLog.java";
    private static final String ENSURE = "Ensure.java";

    static final InstanceOfAssertFactory<Mutation, MutationAssert> MUTATION_FACTORY =
            new InstanceOfAssertFactory<>(Mutation.class, MutationAssert::assertThat);

    @Override
    CoverageParser createParser(final ProcessingMode processingMode) {
        return new PitestParser(processingMode);
    }

    @Override
    protected String getFolder() {
        return "pit";
    }

    private static List<String> getPaths(final Node tree) {
        return tree.getAllFileNodes().stream().map(FileNode::getRelativePath).toList();
    }

    @Test
    void shouldMergeMutationsIntoModuleOfJacocoReport() {
        var jacoco = readReport("/edu/hm/hafner/coverage/parser/jacoco/jacoco-codingstyle.xml", new JacocoParser());
        var pit = readReport("mutations-codingstyle.xml");

        assertThat(pit).hasName("-");

        var merged = Node.merge(List.of(jacoco, pit));

        assertThat(merged).hasName(jacoco.getName()).hasMetric(MODULE);
        assertThat(merged.getAllFileNodes())
                .extracting(FileNode::getRelativePath)
                .doesNotHaveDuplicates()
                .as("the PIT report is from a newer version of the project with additional files")
                .containsAll(getPaths(jacoco))
                .containsAll(getPaths(pit))
                .hasSize(13);
        // Both reports contain line coverage, but from different versions of the project: so only check
        // that the file contains the coverage of JaCoCo and the mutations of PIT in the same node
        assertThat(merged.findFile("edu/hm/hafner/util/Ensure.java")).hasValueSatisfying(file -> {
            assertThat(file.getValue(LINE)).isPresent();
            assertThat(file.getValue(BRANCH)).isPresent();
            assertThat(file.getValue(MUTATION))
                    .isPresent()
                    .isEqualTo(
                            pit.findFile(file.getRelativePath()).orElseThrow().getValue(MUTATION));
        });
        assertThat(merged.getValue(MUTATION)).isEqualTo(pit.getValue(MUTATION));
    }

    @Test
    void shouldReadAllMutationProperties() {
        var tree = readReport("mutation.xml");
        assertThat(tree.getAllFileNodes())
                .first()
                .extracting(FileNode::getMutations, as(LIST))
                .first(MUTATION_FACTORY)
                .isDetected()
                .hasMethod("add")
                .hasSignature("(Ledu/hm/hafner/coverage/CoverageNode;)V")
                .hasLine(175)
                .hasMutator("NotExisting")
                .hasKillingTest(
                        "edu.hm.hafner.coverage.CoverageNodeTest.[engine:junit-jupiter]/[class:edu.hm.hafner.coverage.CoverageNodeTest]/[method:shouldAddChildren()]")
                .hasDescription("removed call to edu/hm/hafner/coverage/CoverageNode::setParent");

        assertThat(tree.getMutations()).hasSize(1);
    }

    @Test
    void shouldReadAllMutationPropertiesEvenIfXmlContainsBlocksAndIndexes() {
        var tree = readReport("mutation-with-blocks-and-indexes.xml");
        assertThat(tree.getAllFileNodes())
                .first()
                .extracting(FileNode::getMutations, as(LIST))
                .first(MUTATION_FACTORY)
                .isNotDetected()
                .hasMethod("getFileName")
                .hasSignature("()Ljava/lang/String;")
                .hasLine(5555)
                .hasMutator("org.pitest.mutationtest.engine.gregor.mutators.returns.EmptyObjectReturnValsMutator")
                .hasKillingTest("")
                .hasDescription("replaced return value with \"\" for edu/hm/hafner/util/LookaheadStream::getFileName");
    }

    @Test
    void shouldMapLineCoveragesForPainting() {
        var tree = readReport("mutations-codingstyle.xml");

        assertThat(tree.getAllFileNodes())
                .extracting(FileNode::getName)
                .containsExactly(
                        "PathUtil.java",
                        "SecureXmlParserFactory.java",
                        "TreeStringBuilder.java",
                        LOOKAHEAD_STREAM,
                        FILTERED_LOG,
                        ENSURE,
                        "TreeString.java",
                        "ResourceExtractor.java",
                        "PrefixLogger.java");
        assertThat(tree.findFile(LOOKAHEAD_STREAM)).isPresent().get().satisfies(this::verifyLookaheadStream);
        assertThat(tree.findFile(FILTERED_LOG)).isPresent().get().satisfies(this::verifyFilteredLog);
        assertThat(tree.findFile(ENSURE)).isPresent().get().satisfies(this::verifyEnsure);
        assertThat(tree.getMutations()).hasSize(234);
    }

    private void verifyEnsure(final FileNode file) {
        assertThat(file.getMutations().stream()
                        .filter(mutation -> mutation.getStatus() == MutationStatus.NO_COVERAGE)
                        .map(Mutation::getLine)
                        .sorted())
                .containsExactly(81, 248, 486, 631);
        assertThat(file.getMutations().stream()
                        .filter(mutation -> mutation.getStatus() == MutationStatus.SURVIVED)
                        .map(Mutation::getLine)
                        .sorted())
                .containsExactly(238, 303, 340, 476, 620, 651);
        assertThat(file.getPartiallyCoveredLines()).isEmpty();
        assertThat(file.getSurvivedMutationsPerLine()).containsOnlyKeys(238, 303, 340, 476, 620, 651);
        assertThat(file.getMutationsPerLine()).hasSize(66);
        assertThat(file.getMissedLines()).containsExactly(81, 248, 486, 631);
        assertThat(file.getCoveredCounters())
                .containsExactly(
                        1, 1, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1,
                        1, 1, 1, 1, 1, 1, 1, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 0, 1, 1, 1, 1, 1, 1, 1,
                        1, 1);
        assertThat(file.getMissedCounters())
                .containsExactly(
                        0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
                        0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0,
                        0, 0);
    }

    private void verifyFilteredLog(final FileNode file) {
        assertThat(file.getValue(MUTATION))
                .isPresent()
                .get()
                .isInstanceOfSatisfying(
                        Coverage.class, c -> assertThat(c).hasCovered(15).hasMissed(2));
        assertThat(file.getLinesWithCoverage())
                .containsExactly(94, 96, 99, 103, 122, 124, 128, 137, 145, 146, 156, 165, 174);
        assertThat(file.getCoveredCounters()).containsOnly(1).hasSize(13);
        assertThat(file.getMissedCounters()).containsOnly(0).hasSize(13);
    }

    private void verifyLookaheadStream(final FileNode file) {
        assertThat(file.getValue(MUTATION))
                .isPresent()
                .get()
                .isInstanceOfSatisfying(
                        Coverage.class, c -> assertThat(c).hasCovered(18).hasMissed(1));
        assertThat(file.getLinesWithCoverage())
                .containsExactly(50, 55, 65, 77, 78, 79, 81, 84, 96, 97, 99, 115, 117, 119, 121, 130);
        assertThat(file.getCoveredCounters()).containsOnly(1).hasSize(16);
        assertThat(file.getMissedCounters()).containsOnly(0).hasSize(16);
        assertThat(file.getSurvivedMutationsPerLine()).containsOnlyKeys(50);
        assertThat(file.getSurvivedMutationsPerLine().values())
                .hasSize(1)
                .first()
                .asInstanceOf(LIST)
                .hasSize(1)
                .first()
                .isInstanceOfSatisfying(Mutation.class, this::verifyMutation);
        assertThat(file.getMissedLines()).isEmpty();
    }

    private void verifyMutation(final Mutation mutation) {
        assertThat(mutation)
                .hasSurvived()
                .hasKillingTest("")
                .hasMethod("getFileName")
                .hasSignature("()Ljava/lang/String;")
                .hasMutator("org.pitest.mutationtest.engine.gregor.mutators.returns.EmptyObjectReturnValsMutator")
                .hasDescription("replaced return value with \"\" for edu/hm/hafner/util/LookaheadStream::getFileName")
                .hasLine(50);
    }

    @Test
    void shouldMarkLineAsCoveredIfAtLeastOneMutationHasBeenExecuted() {
        var tree = readReport("mutations-mixed-line.xml");

        assertThat(tree.findFile("Mixed.java")).isPresent().get().satisfies(file -> {
            assertThat(file.getLinesWithCoverage()).containsExactly(10, 20, 30);
            assertThat(file.getCoveredCounters()).containsExactly(1, 0, 1);
            assertThat(file.getMissedCounters()).containsExactly(0, 1, 0);
            assertThat(file.getMissedLines()).containsExactly(20);
            assertThat(file.getValue(LINE)).contains(Coverage.valueOf("LINE: 2/3"));
            assertThat(file.getValue(MUTATION)).contains(Coverage.valueOf("MUTATION: 2/5"));
        });
    }

    @Test
    void shouldConvertMutationsToTree() {
        var tree = readReport("mutations.xml");

        assertThat(tree.getAll(MODULE)).hasSize(1);
        assertThat(tree.getAll(PACKAGE))
                .hasSize(3)
                .extracting(Node::getName)
                .containsExactlyInAnyOrder(
                        "edu.hm.hafner.coverage", "edu.hm.hafner.metric.parser", "edu.hm.hafner.metric");
        assertThat(tree.getAll(FILE))
                .hasSize(10)
                .extracting(Node::getName)
                .containsExactlyInAnyOrder(
                        "CoverageNode.java",
                        "FileCoverageNode.java",
                        "CoverageLeaf.java",
                        "MethodCoverageNode.java",
                        "PackageCoverageNode.java",
                        "CoberturaParser.java",
                        "JacocoParser.java",
                        "XmlParser.java",
                        "CoverageMetric.java",
                        "Coverage.java");
        assertThat(tree.getAll(CLASS))
                .hasSize(10)
                .extracting(Node::getName)
                .containsExactlyInAnyOrder(
                        "edu.hm.hafner.coverage.CoverageNode",
                        "edu.hm.hafner.coverage.FileCoverageNode",
                        "edu.hm.hafner.coverage.CoverageLeaf",
                        "edu.hm.hafner.coverage.MethodCoverageNode",
                        "edu.hm.hafner.coverage.PackageCoverageNode",
                        "edu.hm.hafner.metric.parser.CoberturaParser",
                        "edu.hm.hafner.metric.parser.JacocoParser",
                        "edu.hm.hafner.metric.parser.XmlParser",
                        "edu.hm.hafner.metric.Metric",
                        "edu.hm.hafner.metric.Coverage");
        assertThat(tree.getAll(METHOD)).hasSize(99);

        assertThat(tree).hasOnlyMetrics(MODULE, PACKAGE, FILE, CLASS, METHOD, MUTATION, LINE, TEST_STRENGTH, LOC);

        assertThat(tree.getValue(MUTATION))
                .isPresent()
                .get()
                .isInstanceOfSatisfying(
                        Coverage.class,
                        coverage -> assertThat(coverage).hasCovered(222).hasTotal(246));

        assertThat(tree.find(METHOD, "endElement(Ljavax/xml/stream/events/EndElement;)V"))
                .isPresent()
                .hasValueSatisfying(node -> assertThat(node.getValue(MUTATION))
                        .isNotEmpty()
                        .get()
                        .isInstanceOfSatisfying(
                                Coverage.class, m -> assertThat(m).hasCovered(3).hasMissed(2)));
    }

    @Test
    void shouldMapTimeouts() {
        var tree = readReport("mutations-with-timeout.xml");

        assertThat(tree.getAll(MODULE)).hasSize(1);
        assertThat(tree.getAll(PACKAGE))
                .hasSize(18)
                .extracting(Node::getName)
                .containsExactlyInAnyOrder(
                        "edu.hm.hafner.analysis",
                        "edu.hm.hafner.analysis.parser",
                        "edu.hm.hafner.analysis.parser.pvsstudio",
                        "edu.hm.hafner.analysis.parser.findbugs",
                        "edu.hm.hafner.analysis.parser.violations",
                        "edu.hm.hafner.analysis.parser.fxcop",
                        "edu.hm.hafner.analysis.parser.pmd",
                        "edu.hm.hafner.analysis.parser.ccm",
                        "edu.hm.hafner.analysis.parser.dry.dupfinder",
                        "edu.hm.hafner.analysis.parser.gendarme",
                        "edu.hm.hafner.analysis.registry",
                        "edu.hm.hafner.analysis.parser.checkstyle",
                        "edu.hm.hafner.analysis.parser.jcreport",
                        "edu.hm.hafner.analysis.util",
                        "edu.hm.hafner.analysis.parser.dry.cpd",
                        "edu.hm.hafner.analysis.parser.dry",
                        "edu.hm.hafner.analysis.parser.dry.simian",
                        "edu.hm.hafner.analysis.parser.pylint");
        assertThat(tree.getMutations())
                .filteredOn(m -> m.getStatus() == MutationStatus.TIMED_OUT)
                .hasSize(3)
                .extracting(Mutation::isDetected)
                .containsOnly(true);
        assertThat(tree.getMutations())
                .filteredOn(m -> m.getStatus() == MutationStatus.KILLED)
                .hasSize(2270)
                .extracting(Mutation::isDetected)
                .containsOnly(true);
        assertThat(tree.getMutations())
                .filteredOn(m -> m.getStatus() == MutationStatus.NO_COVERAGE)
                .hasSize(106)
                .extracting(Mutation::isDetected)
                .containsOnly(false);
        assertThat(tree.getMutations()).filteredOn(Mutation::isDetected).hasSize(2273);
        assertThat(tree.getMutations())
                .map(Mutation::getStatus)
                .containsOnly(
                        MutationStatus.KILLED,
                        MutationStatus.SURVIVED,
                        MutationStatus.TIMED_OUT,
                        MutationStatus.NO_COVERAGE);
        assertThat(tree.getValue(MUTATION)).contains(Coverage.valueOf("MUTATION: 2273/2836"));
        assertThat(tree.getValue(TEST_STRENGTH)).contains(Coverage.valueOf("TEST_STRENGTH: 2273/2730"));
    }

    /**
     * Merges the line coverage of coverage.py (Cobertura format) and the mutations of mutmut (converted to the PIT
     * format) for the same Python file. coverage.py uses the file name as class name and reports no methods, PIT uses
     * the fully qualified name of the mutated class. So the IDs do not match and both classes are kept side by side.
     */
    @Test
    void shouldKeepMutationsWhenMergingWithLineCoverageOfPython() {
        var lines = readReport(
                "/edu/hm/hafner/coverage/parser/cobertura/cobertura-python-merge.xml", new CoberturaParser());
        var mutations = readReport("mutations-python-merge.xml");

        for (Node merged : List.of(lines.merge(mutations), mutations.merge(lines))) {
            assertThat(merged.getAllFileNodes()).hasSize(1);
            var file = merged.getAllFileNodes().getFirst();
            assertThat(file.getRelativePath()).isEqualTo("example/mail/status.py");
            assertThat(file.getMutations()).hasSize(9);
            assertThat(file.getValue(LINE)).contains(Coverage.valueOf("LINE: 35/35"));
            assertThat(file.getValue(BRANCH)).contains(Coverage.valueOf("BRANCH: 20/20"));
            assertThat(file.getValue(MUTATION)).contains(Coverage.valueOf("MUTATION: 9/9"));
            assertThat(file.getValue(TEST_STRENGTH)).contains(Coverage.valueOf("TEST_STRENGTH: 9/9"));

            assertThat(file.getChildren())
                    .extracting(Node::getName)
                    .containsExactlyInAnyOrder("status.py", "example.mail.status");
            assertThat(file.findMethod("classify", "()"))
                    .hasValueSatisfying(method ->
                            assertThat(method.getValue(MUTATION)).contains(Coverage.valueOf("MUTATION: 6/6")));
            assertThat(file.findMethod("extract_code", "()"))
                    .hasValueSatisfying(method ->
                            assertThat(method.getValue(MUTATION)).contains(Coverage.valueOf("MUTATION: 3/3")));
        }
    }

    /**
     * Verifies that PIT and JaCoCo create the same class nodes for the same source files. Otherwise, the classes would
     * be shown differently in the UI and would not be merged into a single class node.
     *
     * @param fileName the name of the source file that is part of both reports
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"PathUtil.java", "TreeStringBuilder.java"})
    void shouldUseSameClassNamesAsJacoco(final String fileName) {
        var jacoco = readReport("/edu/hm/hafner/coverage/parser/jacoco/jacoco-codingstyle.xml", new JacocoParser());
        var pit = readReport("mutations-codingstyle.xml");

        assertThat(pit.findFile(fileName))
                .hasValueSatisfying(pitFile -> assertThat(jacoco.findFile(fileName))
                        .hasValueSatisfying(jacocoFile -> assertThat(getClassNames(pitFile))
                                .isNotEmpty()
                                .allMatch(name -> name.startsWith("edu.hm.hafner.util."))
                                .containsExactlyInAnyOrderElementsOf(getClassNames(jacocoFile))));
    }

    private List<String> getClassNames(final FileNode file) {
        return file.getChildren().stream().map(Node::getName).toList();
    }

    @Test
    void shouldAssignClassesWithoutPackageToEmptyPackage() {
        var tree = readReport("mutations-default-package.xml");

        assertThat(tree.getAll(PACKAGE)).extracting(Node::getName).containsExactly("-");
        assertThat(tree.getAllFileNodes()).singleElement().satisfies(file -> {
            assertThat(file).hasName("Calculator.java").hasRelativePath("Calculator.java");
            assertThat(file.getMutations()).hasSize(2);
            assertThat(getClassNames(file)).containsExactlyInAnyOrder("Calculator", "Calculator$Memory");
        });
    }

    @Test
    void shouldFailWhenParsingInvalidFiles() {
        assertThatExceptionOfType(ParsingException.class).isThrownBy(() -> readReport("/design.puml"));
    }
}
