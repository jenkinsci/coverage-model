package edu.hm.hafner.coverage.parser;

import static edu.hm.hafner.coverage.Metric.*;
import static edu.hm.hafner.coverage.Metric.CLASS;
import static edu.hm.hafner.coverage.Metric.FILE;
import static edu.hm.hafner.coverage.assertions.Assertions.*;

import edu.hm.hafner.coverage.Coverage;
import edu.hm.hafner.coverage.Coverage.CoverageBuilder;
import edu.hm.hafner.coverage.CoverageParser;
import edu.hm.hafner.coverage.CoverageParser.ParsingException;
import edu.hm.hafner.coverage.CoverageParser.ProcessingMode;
import edu.hm.hafner.coverage.FileNode;
import edu.hm.hafner.coverage.MethodNode;
import edu.hm.hafner.coverage.ModuleNode;
import edu.hm.hafner.coverage.Node;
import edu.hm.hafner.coverage.Value;
import java.io.StringReader;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junitpioneer.jupiter.DefaultLocale;
import org.junitpioneer.jupiter.Issue;

@DefaultLocale("en")
class OpenCoverParserTest extends AbstractParserTest {
    @Override
    CoverageParser createParser(final ProcessingMode processingMode) {
        return new OpenCoverParser(processingMode);
    }

    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/404")
    void shouldReadCompleteMethodNamesContainingXmlEntities() {
        var report = """
                <CoverageSession><Modules><Module><ModuleName>Example</ModuleName>
                <Files><File uid="1" fullPath="Example.cs"/></Files><Classes><Class>
                <FullName>Example&lt;String&gt;</FullName><Methods>
                <Method cyclomaticComplexity="1"><Name>System.Boolean Example::&lt;First&gt;b__1()</Name><FileRef uid="1"/></Method>
                <Method cyclomaticComplexity="1"><Name>System.Boolean Example::&lt;Second&gt;b__2()</Name><FileRef uid="1"/></Method>
                <Method cyclomaticComplexity="1"><Name>List`1&lt;String&gt; Example::Get()</Name><FileRef uid="1"/></Method>
                </Methods></Class></Classes></Module></Modules></CoverageSession>
                """;
        var tree = new OpenCoverParser().parse(new StringReader(report), "example.xml", getLog());
        assertThat(tree.getAll(CLASS)).extracting(Node::getName).containsExactly("Example<String>");
        assertThat(tree.getAll(METHOD))
                .extracting(node -> ((MethodNode) node).getMethodName())
                .containsExactly("<First>b__1", "<Second>b__2", "Get");
    }

    @Test
    void shouldSplitNameAndSignature() {
        var root = readMethods(
                "System.Int32 Example::Sum(System.Int32,System.Int32)",
                "System.Int32 Example::Sum(System.Int32)",
                "System.Void Example::.ctor()",
                "System.Void Example::Run(method System.Void *(System.Int32))",
                "WithoutClass");

        assertThat(root.getAllMethodNodes())
                .satisfiesExactly(
                        method -> assertThat(method)
                                .hasName("Sum(System.Int32,System.Int32)")
                                .hasMethodName("Sum")
                                .hasSignature("(System.Int32,System.Int32)"),
                        method -> assertThat(method).hasMethodName("Sum").hasSignature("(System.Int32)"),
                        method -> assertThat(method).hasMethodName(".ctor").hasSignature("()"),
                        method -> assertThat(method)
                                .hasMethodName("Run")
                                .hasSignature("(method System.Void *(System.Int32))"),
                        method ->
                                assertThat(method).hasMethodName("WithoutClass").hasSignature(""));
    }

    @Test
    void shouldKeepMethodsThatDifferOnlyInTheReturnType() {
        var root = readMethods(
                "System.Int32 Example::op_Explicit(Example)",
                "System.String Example::op_Explicit(Example)",
                "System.String Example::op_Explicit(Example)");

        assertThat(root.getAllMethodNodes())
                .allSatisfy(method ->
                        assertThat(method).hasMethodName("op_Explicit").hasSignature("(Example)"))
                .extracting(Node::getId)
                .containsExactly("op_Explicit(Example)", "op_Explicit-1(Example)");
    }

    private ModuleNode readMethods(final String... fullNames) {
        var methods = Arrays.stream(fullNames)
                .map("<Method cyclomaticComplexity=\"1\"><Name>%s</Name><FileRef uid=\"1\"/></Method>"::formatted)
                .collect(Collectors.joining());
        var report = """
                <CoverageSession><Modules><Module><ModuleName>Example</ModuleName>
                <Files><File uid="1" fullPath="Example.cs"/></Files><Classes><Class>
                <FullName>Example</FullName><Methods>METHODS</Methods>
                </Class></Classes></Module></Modules></CoverageSession>
                """.replace("METHODS", methods);
        return new OpenCoverParser().parse(new StringReader(report), "example.xml", getLog());
    }

    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/404")
    void shouldReadDistinctNestedClassesInTheSameFile() {
        var report = """
                <CoverageSession><Modules><Module><ModuleName>Example</ModuleName>
                <Files><File uid="1" fullPath="Example.cs"/></Files><Classes>
                <Class><FullName>E/&lt;&gt;c__A</FullName><Methods>
                <Method cyclomaticComplexity="1"><Name>First</Name><FileRef uid="1"/></Method>
                </Methods></Class>
                <Class><FullName>E/&lt;&gt;c__B</FullName><Methods>
                <Method cyclomaticComplexity="1"><Name>Second</Name><FileRef uid="1"/></Method>
                </Methods></Class>
                </Classes></Module></Modules></CoverageSession>
                """;
        var tree = new OpenCoverParser().parse(new StringReader(report), "example.xml", getLog());
        assertThat(tree.getAll(CLASS)).extracting(Node::getName).containsExactlyInAnyOrder("E.<>c__A", "E.<>c__B");
        assertThat(tree.getAll(METHOD)).hasSize(2);
    }

    @Test
    void shouldReadReport() {
        readExampleReport();
    }

    @Test
    void shouldReadEmptyModules() {
        readReport("opencover-empty-module.xml", new OpenCoverParser(ProcessingMode.IGNORE_ERRORS));
    }

    @Test
    void shouldReadWithMissingModuleName() {
        readReport("opencover-missing-module-name.xml", new OpenCoverParser(ProcessingMode.IGNORE_ERRORS));
    }

    @Test
    void shouldReadWithMissingSourceLine() {
        var root = readReport("opencover-missing-source-line.xml", new OpenCoverParser(ProcessingMode.IGNORE_ERRORS));

        // without line numbers, there are no lines that could be counted
        assertThat(root.aggregateValues())
                .contains(
                        Coverage.nullObject(LINE),
                        Coverage.valueOf(INSTRUCTION, "1/1"),
                        Coverage.valueOf(METHOD, "1/1"),
                        new Value(LOC, 0));
        assertThat(root.getAllFileNodes())
                .singleElement()
                .satisfies(file -> assertThat(file).hasNoCoveredLines().hasNoMissedLines());
    }

    @Test
    void shouldCreatePackageName() {
        var tree = readExampleReport();
        assertThat(tree.find(PACKAGE, "-"))
                .isNotEmpty()
                .hasValueSatisfying(node -> assertThat(node)
                        .hasName("-")
                        .hasParentName("-.MyLogging")
                        .hasParent()
                        .isNotRoot());
        var fileName = "MyLogging.FancyClass.cs";
        assertThat(tree.find(FILE, fileName))
                .isNotEmpty()
                .hasValueSatisfying(node -> assertThat(node)
                        .hasName(fileName)
                        .hasParentName("-")
                        .hasParent()
                        .isNotRoot());
    }

    @Test
    void shouldFilterByFiles() {
        var root = readExampleReport();
        assertThat(root.getAll(MODULE)).hasSize(2);
        assertThat(root.getAll(PACKAGE)).hasSize(1);
        assertThat(root.getAll(FILE)).hasSize(3);
        assertThat(root.getAll(CLASS)).hasSize(3);
        assertThat(root.getAll(METHOD)).hasSize(21);

        assertThat(root.aggregateValues())
                .contains(
                        Coverage.valueOf(MODULE, "2/2"),
                        Coverage.valueOf(PACKAGE, "1/1"),
                        Coverage.valueOf(METHOD, "19/21"),
                        Coverage.valueOf(BRANCH, "35/48"),
                        Coverage.valueOf(INSTRUCTION, "122/138"),
                        new Value(CYCLOMATIC_COMPLEXITY, 61),
                        new Value(LOC, 138));
        var fileNode = getFileNode(root);
        assertThat(fileNode)
                .hasMissedLines(32)
                .hasCoveredLines(16, 30, 34, 36, 38, 40, 51, 127, 161, 188, 197, 218, 226);
        verifyCoverageMetrics(root);
        verifyLineCoverage(fileNode);
    }

    @Test
    void shouldDetectMethodCoverage() {
        var module = readExampleReport();

        assertThat(module.getAll(PACKAGE)).hasSize(1);
        assertThat(module.findFile("MyLogging.FancyClass.cs"))
                .isPresent()
                .hasValueSatisfying(file -> assertThat(file.findClass("MyLogging.FancyClass"))
                        .isPresent()
                        .hasValueSatisfying(classNode ->
                                assertThat(file.getAll(METHOD).size()).isEqualTo(14)));

        var methods = module.getAll(METHOD);
        assertThat(methods).hasSize(21);
        assertThat(module.getValue(METHOD))
                .isPresent()
                .get()
                .isInstanceOfSatisfying(
                        Coverage.class,
                        coverage -> assertThat(coverage).hasTotal(21).hasCovered(19));
    }

    @ParameterizedTest
    @Issue("JENKINS-72595")
    @ValueSource(strings = {"opencover-reporttotestsourcefiles.xml", "opencover-with-bom.xml"})
    void shouldReportTestSourceFiles(final String fileName) {
        var module = readReport(fileName);
        assertThat(module.getAll(MODULE)).hasSize(2);
        assertThat(module.getAll(PACKAGE)).hasSize(1);
        assertThat(module.getAll(FILE)).hasSize(1);
        assertThat(module.getAll(CLASS)).hasSize(1);
        assertThat(module.getAll(METHOD)).hasSize(1);

        assertThat(module.aggregateValues())
                .contains(
                        Coverage.valueOf(MODULE, "2/2"),
                        Coverage.valueOf(PACKAGE, "1/1"),
                        Coverage.valueOf(METHOD, "1/1"),
                        Coverage.valueOf(BRANCH, "3/6"),
                        Coverage.valueOf(INSTRUCTION, "9/15"),
                        new Value(CYCLOMATIC_COMPLEXITY, 6),
                        new Value(LOC, 15));
    }

    @Test
    void shouldReportWithSkippedModules() {
        var module = readReport("opencover-withskippedmodules.xml");
        assertThat(getLog().getInfoMessages())
                .contains("Skipped 206 methods without a resolvable FileRef in module 'OpenCover.Framework'");
        assertThat(module.getAll(MODULE)).hasSize(2);
        assertThat(module.getAll(PACKAGE)).hasSize(1);
        assertThat(module.getAll(FILE)).hasSize(25);
        assertThat(module.getAll(CLASS)).hasSize(45);
        assertThat(module.getAll(METHOD)).hasSize(207);

        assertThat(module.aggregateValues())
                .contains(
                        Coverage.valueOf(MODULE, "2/2"),
                        Coverage.valueOf(PACKAGE, "1/1"),
                        Coverage.valueOf(METHOD, "207/207"),
                        Coverage.valueOf(LINE, "1355/1373"),
                        Coverage.valueOf(BRANCH, "769/883"),
                        Coverage.valueOf(INSTRUCTION, "1577/1613"),
                        new Value(CYCLOMATIC_COMPLEXITY, 570),
                        new Value(LOC, 1373));
    }

    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/401")
    void shouldReadAllModules() {
        var root = readReport("opencover-several-modules.xml");

        assertThat(root.getAll(MODULE))
                .extracting(Node::getName)
                .containsExactlyInAnyOrder("-", "Shop.Core", "Shop.Web");
        assertThat(root.getAll(FILE)).extracting(Node::getName).containsExactlyInAnyOrder("Cart.cs", "Page.cs");
        // both files use the same uid
        assertThat(root.findFile("Cart.cs"))
                .hasValueSatisfying(file -> assertThat(file)
                        .hasRelativePath("C:/src/Shop.Core/Cart.cs")
                        .satisfies(node ->
                                assertThat(node.getParent().getParentName()).isEqualTo("-.Shop.Core")));
        assertThat(root.findFile("Page.cs"))
                .hasValueSatisfying(file -> assertThat(file)
                        .hasRelativePath("C:/src/Shop.Web/Page.cs")
                        .satisfies(node ->
                                assertThat(node.getParent().getParentName()).isEqualTo("-.Shop.Web")));

        assertThat(getLog().getErrorMessages()).isEmpty();
        assertThat(root.aggregateValues())
                .contains(
                        Coverage.valueOf(MODULE, "3/3"),
                        Coverage.valueOf(FILE, "2/2"),
                        Coverage.valueOf(LINE, "4/6"),
                        Coverage.valueOf(INSTRUCTION, "4/6"),
                        new Value(LOC, 6));
    }

    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/401")
    void shouldMergeDuplicateModuleIfFirstOneHasNoCoverage() {
        var root = readReport("opencover-duplicate-module.xml");

        assertThat(root.getAll(MODULE)).extracting(Node::getName).containsExactlyInAnyOrder("-", "Shop.Core");
        assertThat(root.getValue(LINE)).contains(Coverage.valueOf(LINE, "1/2"));
        assertThat(getLog().getErrorMessages()).isEmpty();
    }

    @Test
    void shouldReadAllLinesOfMethod() {
        var root = readReport("opencover-reporttotestsourcefiles.xml");

        assertThat(root.getValue(LINE)).contains(Coverage.valueOf(LINE, "9/15"));
        // three of the six branches in line 10 are taken
        assertThat(root.getAllFileNodes())
                .singleElement()
                .satisfies(file -> assertThat(file)
                        .hasOnlyCoveredLines(8, 9, 10, 22, 23, 25, 26, 28, 29)
                        .hasOnlyMissedLines(13, 14, 16, 17, 19, 20)
                        .hasPartiallyCoveredLines(new TreeMap<>(Map.of(10, 3))));
    }

    @Test
    void shouldCountBranchesRatherThanVisits() {
        var root = readReport("opencover.xml", new OpenCoverParser());

        assertThat(root.getAllFileNodes())
                .filteredOn(file -> "FancyHelper.cs".equals(file.getName()))
                .singleElement()
                .satisfies(file -> {
                    // both branches are taken
                    assertThat(file.getCoveredOfLine(10)).isEqualTo(2);
                    assertThat(file.getMissedOfLine(10)).isZero();
                });
        assertThat(root.getAllFileNodes())
                .allSatisfy(file ->
                        assertThat(Arrays.stream(file.getMissedCounters())).allMatch(missed -> missed >= 0));
    }

    @Test
    void shouldCoverLineIfOneOfItsSequencePointsIsVisited() {
        var root = readReport("opencover-withskippedmodules.xml");

        // line 38 has one visited sequence point and one that is not visited
        assertThat(root.findFile("MemoryManager.cs")).hasValueSatisfying(file -> {
            assertThat(file.getCoveredLines()).contains(37, 38, 40).doesNotContain(39);
            assertThat(file.findMethod("AllocateMemoryBuffer", "(System.Int32,System.UInt32)"))
                    .hasValueSatisfying(method -> assertThat(method)
                            .hasValues(createLineCoverage(14, 0), Coverage.valueOf(INSTRUCTION, "14/15")));
        });
    }

    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/400")
    void shouldCombineSequencePointsFromMethodsSharingALine() {
        var file = readReport("opencover-shared-lines.xml").findFile("Foo.cs").orElseThrow();

        assertThat(file).hasCoveredLines(10, 11);
        assertThat(file.getAll(METHOD)).hasSize(2);
    }

    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/421")
    void shouldCountSharedLinesOnceInFile() {
        var file = readReport("opencover-shared-lines.xml").findFile("Foo.cs").orElseThrow();
        assertThat(file.getValue(LINE)).contains(Coverage.valueOf(LINE, "4/4"));
        assertThat(file.getAll(METHOD)).hasSize(2);
    }

    @Test
    void shouldAggregateClassValuesFromMergedOpenCoverMethods() {
        var first = parseMergeReport(Map.of("a", true, "b", false));
        var second = parseMergeReport(Map.of("a", false, "b", true));
        var merged = first.merge(second);

        assertThat(merged.getAll(CLASS))
                .singleElement()
                .satisfies(node -> assertThat(node.getValue(LINE)).contains(Coverage.valueOf(LINE, "4/4")));
        assertThat(merged.getAll(FILE))
                .singleElement()
                .satisfies(node -> assertThat(node.getValue(LINE)).contains(Coverage.valueOf(LINE, "4/4")));
    }

    @Test
    void shouldAggregateClassValuesFromDisjointOpenCoverReports() {
        var first = parseMergeReport(Map.of("a", true));
        var second = parseMergeReport(Map.of("b", true));
        var merged = first.merge(second);

        assertThat(merged.getAll(CLASS))
                .singleElement()
                .satisfies(node -> assertThat(node.getValue(LINE)).contains(Coverage.valueOf(LINE, "4/4")));
        assertThat(merged.getAll(FILE))
                .singleElement()
                .satisfies(node -> assertThat(node.getValue(LINE)).contains(Coverage.valueOf(LINE, "4/4")));
    }

    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/401")
    void shouldMergeCoverageFromRepeatedModules() {
        var report = """
                <CoverageSession><Modules>
                  <Module><ModuleName>Example</ModuleName>
                    <Files><File uid="1" fullPath="Example.cs"/></Files>
                    <Classes><Class><FullName>Example</FullName><Methods>
                      <Method cyclomaticComplexity="1"><Name>Example::a()</Name><FileRef uid="1"/>
                        <SequencePoints><SequencePoint sl="1" vc="1"/><SequencePoint sl="2" vc="0"/></SequencePoints>
                      </Method>
                    </Methods></Class></Classes>
                  </Module>
                  <Module><ModuleName>Example</ModuleName>
                    <Files><File uid="1" fullPath="Example.cs"/></Files>
                    <Classes><Class><FullName>Example</FullName><Methods>
                      <Method cyclomaticComplexity="1"><Name>Example::a()</Name><FileRef uid="1"/>
                        <SequencePoints><SequencePoint sl="1" vc="0"/><SequencePoint sl="2" vc="1"/></SequencePoints>
                      </Method>
                    </Methods></Class></Classes>
                  </Module>
                </Modules></CoverageSession>
                """;
        var root = new OpenCoverParser().parse(new StringReader(report), "example.xml", getLog());

        assertThat(root.getAll(MODULE)).extracting(Node::getName).containsExactlyInAnyOrder("-", "Example");
        assertThat(root.getValue(LINE)).contains(Coverage.valueOf(LINE, "2/2"));
        assertThat(getLog().getErrorMessages()).isEmpty();
    }

    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/401")
    void shouldMergeIndividualBranchesAndMethodLinesOfRepeatedModules() {
        var first = branchModule("1", 1, 0, 1, 0);
        var second = branchModule("2", 0, 1, 0, 1);
        var root = parseModules(first, second);
        var file = root.findFile("Example.cs").orElseThrow();

        assertThat(getLog().getInfoMessages()).contains("Merging repeated OpenCover module 'Example'");
        assertThat(file.getValue(LINE)).contains(Coverage.valueOf(LINE, "2/2"));
        assertThat(file.getValue(BRANCH)).contains(Coverage.valueOf(BRANCH, "2/2"));
        assertThat(file.getAll(METHOD)).singleElement().satisfies(method -> {
            assertThat(method.getValue(LINE)).contains(Coverage.valueOf(LINE, "2/2"));
            assertThat(method.getValue(BRANCH)).contains(Coverage.valueOf(BRANCH, "2/2"));
        });
    }

    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/401")
    void shouldKeepBranchesWhenAnotherModuleOnlyExecutesTheLine() {
        var covered = branchModule("1", 1, 1, 1, 0);
        var uncovered = branchModule("2", 0, 0, 1, 0);
        for (var root : List.of(parseModules(covered, uncovered), parseModules(uncovered, covered))) {
            var file = root.findFile("Example.cs").orElseThrow();
            assertThat(file.getCoveredOfLine(1)).isEqualTo(2);
            assertThat(file.getMissedOfLine(1)).isZero();
            assertThat(file.getValue(BRANCH)).contains(Coverage.valueOf(BRANCH, "2/2"));
            assertThat(file.getAll(METHOD))
                    .singleElement()
                    .satisfies(method -> assertThat(method.getValue(BRANCH)).contains(Coverage.valueOf(BRANCH, "2/2")));
        }
    }

    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/401")
    void shouldKeepDifferentLinesOfMethodsWithTheSameName() {
        for (var offset : List.of(" offset=\"0\"", "")) {
            var module = """
                    <Module><ModuleName>Example</ModuleName>
                      <Files><File uid="1" fullPath="Example.cs"/></Files>
                      <Classes><Class><FullName>Example</FullName><Methods>
                        <Method cyclomaticComplexity="1"><Name>Example::Register()</Name><FileRef uid="1"/>
                          <SequencePoints><SequencePoint sl="10"$offset vc="0"/></SequencePoints>
                        </Method>
                        <Method cyclomaticComplexity="1"><Name>Example::Register()</Name><FileRef uid="1"/>
                          <SequencePoints><SequencePoint sl="20"$offset vc="1"/></SequencePoints>
                        </Method>
                      </Methods></Class></Classes>
                    </Module>
                    """.replace("$offset", offset);
            var file = parseModules(module).findFile("Example.cs").orElseThrow();
            assertThat(file.getCoveredOfLine(10)).isZero();
            assertThat(file.getMissedOfLine(10)).isEqualTo(1);
            assertThat(file.getCoveredOfLine(20)).isEqualTo(1);
            assertThat(file.getMissedOfLine(20)).isZero();
            assertThat(file.getValue(LINE)).contains(Coverage.valueOf(LINE, "1/2"));
        }
    }

    private ModuleNode parseModules(final String... modules) {
        var report = "<CoverageSession><Modules>" + String.join("", modules) + "</Modules></CoverageSession>";
        return new OpenCoverParser().parse(new StringReader(report), "example.xml", getLog());
    }

    private String branchModule(final String id, final int left, final int right, final int line1, final int line2) {
        return """
                <Module><ModuleName>Example</ModuleName>
                  <Files><File uid="$id" fullPath="Example.cs"/></Files>
                  <Classes><Class><FullName>Example</FullName><Methods>
                    <Method cyclomaticComplexity="2"><Name>Example::a()</Name><FileRef uid="$id"/>
                      <SequencePoints>
                        <SequencePoint sl="1" offset="0" vc="$line1"/>
                        <SequencePoint sl="2" offset="1" vc="$line2"/>
                      </SequencePoints>
                      <BranchPoints>
                        <BranchPoint sl="1" offset="0" path="0" vc="$left"/>
                        <BranchPoint sl="1" offset="0" path="1" vc="$right"/>
                      </BranchPoints>
                    </Method>
                  </Methods></Class></Classes>
                </Module>
                """.replace("$id", id)
                .replace("$line1", String.valueOf(line1))
                .replace("$line2", String.valueOf(line2))
                .replace("$left", String.valueOf(left))
                .replace("$right", String.valueOf(right));
    }

    private ModuleNode parseMergeReport(final Map<String, Boolean> methods) {
        var entries = new StringBuilder();
        for (var method : methods.entrySet()) {
            var name = method.getKey();
            boolean visited = method.getValue();
            int line = name.equals("a") ? 1 : 3;
            entries.append(("<Method cyclomaticComplexity=\"1\"><Name>Example::%s()</Name><FileRef uid=\"1\"/>%n"
                            + "<SequencePoints><SequencePoint sl=\"%d\" vc=\"%d\"/><SequencePoint sl=\"%d\" vc=\"%d\"/></SequencePoints>%n"
                            + "</Method>%n")
                    .formatted(name, line, visited ? 1 : 0, line + 1, visited ? 1 : 0));
        }
        var report = "<CoverageSession><Modules><Module><ModuleName>Example</ModuleName>%n"
                + "<Files><File uid=\"1\" fullPath=\"Example.cs\"/></Files><Classes><Class>%n"
                + "<FullName>Example</FullName><Methods>%s</Methods></Class></Classes>%n"
                + "</Module></Modules></CoverageSession>%n";
        report = report.formatted(entries);
        return new OpenCoverParser().parse(new StringReader(report), "example.xml", getLog());
    }

    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/400")
    void shouldKeepBranchesFromMethodsSharingALine() {
        var file = readReport("opencover-shared-lines.xml").findFile("Foo.cs").orElseThrow();

        assertThat(file.getCoveredOfLine(12)).isEqualTo(1);
        assertThat(file.getMissedOfLine(12)).isEqualTo(1);
    }

    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/400")
    void shouldKeepPartialClassLinesInTheirOwnFiles() {
        var root = readReport("opencover-shared-lines.xml");

        assertThat(root.findFile("Foo.cs"))
                .hasValueSatisfying(file -> assertThat(file).hasCoveredLines(20));
        assertThat(root.findFile("Foo.Designer.cs")).hasValueSatisfying(file -> {
            assertThat(file).hasOnlyMissedLines(20);
            assertThat(file.getAll(METHOD)).hasSize(1);
        });
    }

    private void verifyLineCoverage(final FileNode a) {
        var children = a.getAll(METHOD).stream()
                .filter(m -> "get_IsMyCodeWrittenWell()".equals(m.getName()))
                .collect(Collectors.toList());

        assertThat(children)
                .hasSize(1)
                .element(0)
                .isInstanceOfSatisfying(
                        MethodNode.class,
                        m -> assertThat(m)
                                .hasName("get_IsMyCodeWrittenWell()")
                                .hasMethodName("get_IsMyCodeWrittenWell")
                                .hasSignature("()")
                                .hasValues(
                                        createLineCoverage(1, 0),
                                        createBranchCoverage(1, 1),
                                        new Value(CYCLOMATIC_COMPLEXITY, 2)));
    }

    private Coverage createBranchCoverage(final int covered, final int missed) {
        return new CoverageBuilder()
                .withMetric(BRANCH)
                .withCovered(covered)
                .withMissed(missed)
                .build();
    }

    private Coverage createLineCoverage(final int covered, final int missed) {
        return new CoverageBuilder()
                .withMetric(LINE)
                .withCovered(covered)
                .withMissed(missed)
                .build();
    }

    private FileNode getFileNode(final ModuleNode a) {
        var fileNodes = a.getAllFileNodes();
        assertThat(fileNodes).hasSize(3);

        var lineRange = fileNodes.getFirst();
        assertThat(lineRange)
                .hasName("MyLogging.FancyClass.cs")
                .hasRelativePath("C:/temp/opencovertests/MyLogging.FancyClass.cs");

        return lineRange;
    }

    private void verifyCoverageMetrics(final Node tree) {
        List<Node> nodes = tree.getAll(FILE);

        long missedInstructions = 0;
        long coveredInstructions = 0;
        long missedBranches = 0;
        long coveredBranches = 0;
        long missedLines = 0;
        long coveredLines = 0;
        for (Node node : nodes) {
            var instructionCoverage = (Coverage) node.getValue(INSTRUCTION).orElse(Coverage.nullObject(INSTRUCTION));
            missedInstructions = missedInstructions + instructionCoverage.getMissed();
            coveredInstructions = coveredInstructions + instructionCoverage.getCovered();
            var branchCoverage = (Coverage) node.getValue(BRANCH).orElse(Coverage.nullObject(BRANCH));
            missedBranches = missedBranches + branchCoverage.getMissed();
            coveredBranches = coveredBranches + branchCoverage.getCovered();
            var lineCoverage = (Coverage) node.getValue(LINE).orElse(Coverage.nullObject(LINE));
            missedLines = missedLines + lineCoverage.getMissed();
            coveredLines = coveredLines + lineCoverage.getCovered();
        }

        assertThat(missedInstructions).isEqualTo(16L);
        assertThat(coveredInstructions).isEqualTo(122L);
        assertThat(missedBranches).isEqualTo(13L);
        assertThat(coveredBranches).isEqualTo(35L);
        assertThat(missedLines).isEqualTo(16L);
        assertThat(coveredLines).isEqualTo(122L);
    }

    private ModuleNode readExampleReport() {
        return readReport("opencover.xml", new OpenCoverParser());
    }

    @Override
    protected String getFolder() {
        return "opencover";
    }

    @Test
    void shouldFailWhenParsingInvalidFiles() {
        assertThatExceptionOfType(ParsingException.class).isThrownBy(() -> readReport("/design.puml"));
    }
}
