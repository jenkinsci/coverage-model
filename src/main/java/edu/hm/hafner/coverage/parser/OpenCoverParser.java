package edu.hm.hafner.coverage.parser;

import edu.hm.hafner.coverage.ClassNode;
import edu.hm.hafner.coverage.Coverage.CoverageBuilder;
import edu.hm.hafner.coverage.CoverageParser;
import edu.hm.hafner.coverage.FileNode;
import edu.hm.hafner.coverage.Metric;
import edu.hm.hafner.coverage.ModuleNode;
import edu.hm.hafner.coverage.PackageNode;
import edu.hm.hafner.coverage.Value;
import edu.hm.hafner.util.FilteredLog;
import edu.hm.hafner.util.PathUtil;
import edu.hm.hafner.util.SecureXmlParserFactory;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.Reader;
import java.io.Serial;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.xml.namespace.QName;
import javax.xml.stream.XMLEventReader;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.events.StartElement;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.tuple.MutablePair;

/** A parser which parses reports made by OpenCover into a Java Object Model. */
@SuppressWarnings({"checkstyle:ClassDataAbstractionCoupling", "PMD.GodClass"})
public class OpenCoverParser extends CoverageParser {
    @Serial
    private static final long serialVersionUID = -4819428317255612971L;

    private static final PathUtil PATH_UTIL = new PathUtil();

    /** XML elements. */
    private static final QName MODULE = new QName("Module");

    private static final QName CLASS = new QName("Class");
    private static final QName METHOD = new QName("Method");
    private static final QName CLASS_NAME = new QName("FullName");
    private static final QName METHOD_NAME = new QName("Name");
    private static final QName MODULE_NAME = new QName("ModuleName");
    private static final QName FILE = new QName("File");
    private static final QName FILE_REF = new QName("FileRef");
    private static final QName SUMMARY = new QName("Summary");
    private static final QName SEQUENCE_POINTS = new QName("SequencePoints");
    private static final QName SEQUENCE_POINT = new QName("SequencePoint");
    private static final QName BRANCH_POINTS = new QName("BranchPoints");
    private static final QName BRANCH_POINT = new QName("BranchPoint");

    private static final QName SOURCE_LINE_NUMBER = new QName("sl");
    private static final QName SOURCE_LINE_HINT = new QName("vc");
    private static final QName MODULE_SKIPPED = new QName("skippedDueTo");
    private static final QName METHOD_VISITED = new QName("visited");
    private static final QName UID = new QName("uid");
    private static final QName FULL_PATH = new QName("fullPath");
    private static final QName METHOD_INSTRUCTION_COVERED = new QName("visitedSequencePoints");
    private static final QName METHOD_INSTRUCTION_TOTAL = new QName("numSequencePoints");
    private static final QName METHOD_BRANCH_COVERED = new QName("visitedBranchPoints");
    private static final QName METHOD_BRANCH_TOTAL = new QName("numBranchPoints");
    private static final QName METHOD_CYCLOMATIC_COMPLEXITY = new QName("cyclomaticComplexity");

    /** Creates a new instance of {@link OpenCoverParser}. */
    public OpenCoverParser() {
        this(ProcessingMode.FAIL_FAST);
    }

    /**
     * Creates a new instance of {@link OpenCoverParser}.
     *
     * @param processingMode determines whether to ignore errors
     */
    public OpenCoverParser(final ProcessingMode processingMode) {
        super(processingMode);
    }

    @Override
    protected ModuleNode parseReport(final Reader reader, final String fileName, final FilteredLog log) {
        try {
            var eventReader = new SecureXmlParserFactory().createXmlEventReader(reader);
            Map<String, ModuleNode> modules = new LinkedHashMap<>();
            while (eventReader.hasNext()) {
                var event = eventReader.nextEvent();
                if (event.isStartElement()) {
                    var startElement = event.asStartElement();
                    if (MODULE.equals(startElement.getName())
                            && startElement.getAttributeByName(MODULE_SKIPPED) == null) {
                        readModule(eventReader).ifPresent(module -> addModule(modules, module, log));
                    }
                }
            }
            if (modules.isEmpty()) {
                handleEmptyResults(fileName, log);
                return new ModuleNode("empty");
            }
            var root = new ModuleNode(EMPTY);
            root.addAllChildren(modules.values());
            return root;
        } catch (XMLStreamException exception) {
            throw new ParsingException(exception);
        }
    }

    private void addModule(final Map<String, ModuleNode> modules, final ModuleNode module, final FilteredLog log) {
        if (modules.putIfAbsent(module.getName(), module) != null) {
            log.logError("Found a duplicate module '%s', only the coverage of the first one is used", module.getName());
        }
    }

    private Optional<ModuleNode> readModule(final XMLEventReader reader) throws XMLStreamException {
        Map<String, String> files = new HashMap<>();
        List<CoverageClassHolder> classes = new ArrayList<>();
        var moduleName = StringUtils.EMPTY;
        while (reader.hasNext()) {
            var event = reader.nextEvent();
            if (event.isStartElement()) {
                var nextElement = event.asStartElement();
                if (CLASS.equals(nextElement.getName())) {
                    classes.add(readClass(reader));
                } else if (FILE.equals(nextElement.getName())) {
                    var fileName = getValueOf(nextElement, FULL_PATH);
                    var uid = getValueOf(nextElement, UID);
                    var relativePath = PATH_UTIL.getRelativePath(fileName);
                    files.put(uid, relativePath);
                } else if (MODULE_NAME.equals(nextElement.getName())) {
                    moduleName = reader.getElementText();
                }
            } else if (event.isEndElement()) {
                var nextElement = event.asEndElement();
                if (MODULE.equals(nextElement.getName())) {
                    break;
                }
            }
        }

        if (StringUtils.isBlank(moduleName)) {
            return Optional.empty();
        }

        var moduleNode = new ModuleNode(moduleName);
        createNodes(files, moduleNode.findOrCreatePackageNode(EMPTY), classes);

        return Optional.of(moduleNode);
    }

    private void createNodes(
            final Map<String, String> files, final PackageNode packageNode, final List<CoverageClassHolder> classes) {
        for (var file : files.entrySet()) {
            var fileNode = packageNode.findOrCreateFileNode(
                    getFileName(file.getValue()), getTreeStringBuilder().intern(file.getValue()));
            for (CoverageClassHolder clazz : classes) {
                if (clazz.hasMethods()
                        && clazz.getFileId() != null
                        && clazz.getFileId().equals(file.getKey())) {
                    createClassWithMethods(clazz, fileNode);
                }
            }
        }
    }

    private void createClassWithMethods(final CoverageClassHolder clazz, final FileNode fileNode) {
        var classNode = fileNode.createClassNode(clazz.getClassName());
        var fullNames = new HashSet<String>();
        for (var method : clazz.getMethods()) {
            if (fullNames.add(method.getFullName())) {
                createPoints(fileNode, classNode, method);
            }
        }
    }

    private void createPoints(final FileNode fileNode, final ClassNode classNode, final CoverageMethod method) {
        var methodNode = classNode.createUniqueMethodNode(method.getMethodName(), method.getSignature());
        var builder = new CoverageBuilder();
        var branchCoverage = builder.withMetric(Metric.BRANCH)
                .withCovered(method.getBranchCovered())
                .withMissed(method.getBranchMissed())
                .build();
        var instructionCoverage = builder.withMetric(Metric.INSTRUCTION)
                .withCovered(method.getInstructionCovered())
                .withMissed(method.getInstructionMissed())
                .build();
        var lineCoverage = builder.withMetric(Metric.LINE)
                .withCovered(method.getInstructionCovered())
                .withMissed(method.getInstructionMissed())
                .build();
        methodNode.addValue(lineCoverage);
        methodNode.addValue(branchCoverage);
        methodNode.addValue(instructionCoverage);
        methodNode.addValue(new Value(Metric.CYCLOMATIC_COMPLEXITY, method.getComplexity()));

        Map<Integer, LineCoverage> lines = new LinkedHashMap<>();
        for (var sequencePoint : method.getSequencePoints()) {
            lines.computeIfAbsent(sequencePoint.getLineNumber(), line -> new LineCoverage())
                    .addSequencePoint(sequencePoint.isVisited());
        }
        for (var branchPoint : method.getBranchPoints()) {
            var line = lines.get(branchPoint.getLineNumber());
            if (line != null) {
                line.addBranchPoint(branchPoint.isVisited());
            }
        }
        lines.forEach((lineNumber, line) -> addLineAndBranchCounters(fileNode, lineNumber, line));
    }

    @SuppressWarnings("PMD.CognitiveComplexity")
    private CoverageClassHolder readClass(final XMLEventReader reader) throws XMLStreamException {
        var className = StringUtils.EMPTY;
        List<CoverageMethod> methods = new ArrayList<>();
        while (reader.hasNext()) {
            var event = reader.nextEvent();
            if (event.isStartElement()) {
                var nextElement = event.asStartElement();
                if (CLASS_NAME.equals(nextElement.getName())) {
                    className = reader.getElementText();
                }
                // Only add visited methods
                var visited = nextElement.getAttributeByName(METHOD_VISITED);
                if (METHOD.equals(nextElement.getName()) && (visited == null || "true".equals(visited.getValue()))) {
                    methods.add(readMethod(reader, nextElement));
                }
            } else if (event.isEndElement()) {
                var endElement = event.asEndElement();
                if (CLASS.equals(endElement.getName())) {
                    break;
                }
            }
        }

        return new CoverageClassHolder(className, methods);
    }

    @SuppressWarnings({"PMD.CyclomaticComplexity", "PMD.CognitiveComplexity"})
    private CoverageMethod readMethod(final XMLEventReader reader, final StartElement parentElement)
            throws XMLStreamException {
        var coverageMethod = new CoverageMethod();
        coverageMethod.setComplexity(getIntegerValueOf(parentElement, METHOD_CYCLOMATIC_COMPLEXITY));
        while (reader.hasNext()) {
            var event = reader.nextEvent();
            if (event.isStartElement()) {
                var nextElement = event.asStartElement();
                if (METHOD_NAME.equals(nextElement.getName())) {
                    coverageMethod.setFullName(reader.getElementText());
                }
                if (SUMMARY.equals(nextElement.getName())) {
                    readMethodSummary(coverageMethod, nextElement);
                }
                if (BRANCH_POINTS.equals(nextElement.getName())) {
                    readBranchPoints(reader, coverageMethod);
                }
                if (SEQUENCE_POINTS.equals(nextElement.getName())) {
                    readSequencePoints(reader, coverageMethod);
                }
                if (FILE_REF.equals(nextElement.getName())) {
                    coverageMethod.setFileId(getValueOf(nextElement, UID));
                }
            } else if (event.isEndElement()) {
                var endElement = event.asEndElement();
                if (METHOD.equals(endElement.getName())) {
                    break;
                }
            }
        }

        return coverageMethod;
    }

    private void readMethodSummary(final CoverageMethod coverageMethod, final StartElement startElement) {
        coverageMethod.setBranchCovered(getIntegerValueOf(startElement, METHOD_BRANCH_COVERED));
        coverageMethod.setBranchMissed(
                getIntegerValueOf(startElement, METHOD_BRANCH_TOTAL) - coverageMethod.getBranchCovered());
        coverageMethod.setInstructionCovered(getIntegerValueOf(startElement, METHOD_INSTRUCTION_COVERED));
        coverageMethod.setInstructionMissed(
                getIntegerValueOf(startElement, METHOD_INSTRUCTION_TOTAL) - coverageMethod.getInstructionCovered());
    }

    private void readSequencePoints(final XMLEventReader reader, final CoverageMethod coverageMethod)
            throws XMLStreamException {
        while (reader.hasNext()) {
            var event = reader.nextEvent();
            if (event.isStartElement()) {
                var nextElement = event.asStartElement();
                if (SEQUENCE_POINT.equals(nextElement.getName())
                        && nextElement.getAttributeByName(SOURCE_LINE_NUMBER) != null) {
                    coverageMethod
                            .getSequencePoints()
                            .add(new CoverageHint(
                                    getIntegerValueOf(nextElement, SOURCE_LINE_NUMBER),
                                    getIntegerValueOf(nextElement, SOURCE_LINE_HINT)));
                }
            } else if (event.isEndElement()) {
                var endElement = event.asEndElement();
                if (SEQUENCE_POINTS.equals(endElement.getName())) {
                    break;
                }
            }
        }
    }

    private void readBranchPoints(final XMLEventReader reader, final CoverageMethod coverageMethod)
            throws XMLStreamException {
        while (reader.hasNext()) {
            var event = reader.nextEvent();
            if (event.isStartElement()) {
                var nextElement = event.asStartElement();
                if (BRANCH_POINT.equals(nextElement.getName())
                        && nextElement.getAttributeByName(SOURCE_LINE_NUMBER) != null) {
                    coverageMethod
                            .getBranchPoints()
                            .add(new CoverageHint(
                                    getIntegerValueOf(nextElement, SOURCE_LINE_NUMBER),
                                    getIntegerValueOf(nextElement, SOURCE_LINE_HINT)));
                }
            } else if (event.isEndElement()) {
                var endElement = event.asEndElement();
                if (BRANCH_POINTS.equals(endElement.getName())) {
                    break;
                }
            }
        }
    }

    private void addLineAndBranchCounters(final FileNode fileNode, final int lineNumber, final LineCoverage line) {
        if (line.isExecuted() && line.getCoveredBranches() == 0) {
            // the line itself is covered, even if none of its branches has been taken
            addCounters(fileNode, lineNumber, 1, line.getMissedBranches());
        } else if (line.hasBranches()) {
            addCounters(fileNode, lineNumber, line.getCoveredBranches(), line.getMissedBranches());
        } else {
            addCounters(fileNode, lineNumber, 0, 1);
        }
    }

    @SuppressFBWarnings("NP_NULL_ON_SOME_PATH_FROM_RETURN_VALUE")
    private String getFileName(final String relativePath) {
        return Path.of(PATH_UTIL.getAbsolutePath(relativePath)).getFileName().toString();
    }

    private static class CoverageClassHolder extends MutablePair<String, List<CoverageMethod>> {
        @Serial
        private static final long serialVersionUID = 1L;

        CoverageClassHolder(final String className, final List<CoverageMethod> methods) {
            super(className, methods);
        }

        boolean hasMethods() {
            return !getMethods().isEmpty();
        }

        List<CoverageMethod> getMethods() {
            return getRight();
        }

        String getClassName() {
            return getLeft();
        }

        String getFileId() {
            return getMethods().getFirst().getFileId();
        }
    }

    private static class CoverageHint extends MutablePair<Integer, Integer> {
        @Serial
        private static final long serialVersionUID = 1L;

        CoverageHint(final Integer lineNumber, final Integer hint) {
            super(lineNumber, hint);
        }

        Integer getLineNumber() {
            return getLeft();
        }

        boolean isVisited() {
            return getRight() > 0;
        }
    }

    /** Coverage of a single line, which can have several sequence points and branch points. */
    private static class LineCoverage {
        private boolean executed;
        private int coveredBranches;
        private int missedBranches;

        void addSequencePoint(final boolean isVisited) {
            executed = executed || isVisited;
        }

        void addBranchPoint(final boolean isVisited) {
            if (isVisited) {
                coveredBranches++;
            } else {
                missedBranches++;
            }
        }

        boolean isExecuted() {
            return executed;
        }

        boolean hasBranches() {
            return coveredBranches + missedBranches > 0;
        }

        int getCoveredBranches() {
            return coveredBranches;
        }

        int getMissedBranches() {
            return missedBranches;
        }
    }

    @SuppressWarnings("PMD.DataClass")
    private static class CoverageMethod {
        private static final String CLASS_SEPARATOR = "::";
        private static final String PARAMETERS_START = "(";

        private String fullName = StringUtils.EMPTY;
        private String fileId = StringUtils.EMPTY;
        private int instructionCovered;
        private int instructionMissed;
        private int branchCovered;
        private int branchMissed;
        private int complexity;
        private final List<CoverageHint> sequencePoints = new ArrayList<>();
        private final List<CoverageHint> branchPoints = new ArrayList<>();

        /**
         * Returns the full name of the method as reported by OpenCover: {@code ReturnType
         * Namespace.Class::Name(Types)}.
         *
         * @return the full name
         */
        String getFullName() {
            return fullName;
        }

        void setFullName(final String fullName) {
            this.fullName = fullName;
        }

        String getMethodName() {
            return StringUtils.substringBefore(getNameWithParameters(), PARAMETERS_START);
        }

        String getSignature() {
            return getNameWithParameters().substring(getMethodName().length());
        }

        private String getNameWithParameters() {
            return fullName.contains(CLASS_SEPARATOR)
                    ? StringUtils.substringAfter(fullName, CLASS_SEPARATOR)
                    : fullName;
        }

        String getFileId() {
            return fileId;
        }

        void setFileId(final String fileId) {
            this.fileId = fileId;
        }

        int getInstructionCovered() {
            return instructionCovered;
        }

        void setInstructionCovered(final int instructionCovered) {
            this.instructionCovered = instructionCovered;
        }

        int getInstructionMissed() {
            return instructionMissed;
        }

        void setInstructionMissed(final int instructionMissed) {
            this.instructionMissed = instructionMissed;
        }

        int getBranchCovered() {
            return branchCovered;
        }

        void setBranchCovered(final int branchCovered) {
            this.branchCovered = branchCovered;
        }

        int getBranchMissed() {
            return branchMissed;
        }

        void setBranchMissed(final int branchMissed) {
            this.branchMissed = branchMissed;
        }

        int getComplexity() {
            return complexity;
        }

        void setComplexity(final int complexity) {
            this.complexity = complexity;
        }

        List<CoverageHint> getSequencePoints() {
            return sequencePoints;
        }

        List<CoverageHint> getBranchPoints() {
            return branchPoints;
        }
    }
}
