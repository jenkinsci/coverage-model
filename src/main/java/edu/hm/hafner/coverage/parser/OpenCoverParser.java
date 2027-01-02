package edu.hm.hafner.coverage.parser;

import edu.hm.hafner.coverage.ClassNode;
import edu.hm.hafner.coverage.Coverage.CoverageBuilder;
import edu.hm.hafner.coverage.CoverageParser;
import edu.hm.hafner.coverage.FileNode;
import edu.hm.hafner.coverage.Metric;
import edu.hm.hafner.coverage.ModuleNode;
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

/**
 * A parser which parses reports made by OpenCover into a Java Object Model.
 *
 * <p>The branch counters of a line contain the branch points of all methods that are reported for this line. If the C#
 * compiler copies a conditional field initializer into several constructors, then each copy contributes to the total.
 * For example, two constructors can report three of four covered branches, even if the tests took both paths of the
 * initializer. OpenCover does not identify which branch points of different methods are copies of the same source code.
 */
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
    private static final QName POINT_OFFSET = new QName("offset");
    private static final QName POINT_PATH = new QName("path");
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
            Map<String, ModuleData> modules = new LinkedHashMap<>();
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
            for (var data : modules.values()) {
                var module = new ModuleNode(data.name);
                createNodes(data.files, module, data.classes, log);
                root.addChild(module);
            }
            return root;
        } catch (XMLStreamException exception) {
            throw new ParsingException(exception);
        }
    }

    private static void addModule(
            final Map<String, ModuleData> modules, final ModuleData module, final FilteredLog log) {
        if (modules.containsKey(module.name)) {
            log.logInfo("Merging repeated OpenCover module '%s'", module.name);
        }
        modules.computeIfAbsent(module.name, ModuleData::new).add(module);
    }

    private Optional<ModuleData> readModule(final XMLEventReader reader) throws XMLStreamException {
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

        var module = new ModuleData(moduleName);
        module.files.putAll(files);
        module.classes.addAll(classes);
        return Optional.of(module);
    }

    private void createNodes(
            final Map<String, String> files,
            final ModuleNode module,
            final List<CoverageClassHolder> classes,
            final FilteredLog log) {
        var packageNode = module.findOrCreatePackageNode(EMPTY);
        Map<String, FileCoverage> coverageByPath = new HashMap<>();
        for (var path : files.values()) {
            coverageByPath.computeIfAbsent(
                    path,
                    relativePath -> new FileCoverage(packageNode.findOrCreateFileNode(
                            getFileName(relativePath), getTreeStringBuilder().intern(relativePath))));
        }
        int skipped = 0;
        for (var clazz : classes) {
            for (var method : clazz.getMethods()) {
                var coverage =
                        Optional.ofNullable(files.get(method.getFileId())).map(coverageByPath::get);
                if (coverage.isPresent()) {
                    coverage.get().addMethod(clazz.getClassName(), method);
                } else {
                    skipped++;
                }
            }
        }
        coverageByPath.values().forEach(FileCoverage::createLineCounters);
        if (skipped > 0) {
            log.logInfo("Skipped %d methods without a resolvable FileRef in module '%s'", skipped, module.getName());
        }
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
                                    getIntegerValueOf(nextElement, SOURCE_LINE_HINT),
                                    pointIdentity(nextElement)));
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
                                    getIntegerValueOf(nextElement, SOURCE_LINE_HINT),
                                    pointIdentity(nextElement)));
                }
            } else if (event.isEndElement()) {
                var endElement = event.asEndElement();
                if (BRANCH_POINTS.equals(endElement.getName())) {
                    break;
                }
            }
        }
    }

    private String pointIdentity(final StartElement point) {
        return getOptionalValueOf(point, POINT_OFFSET)
                .map(offset ->
                        offset + ":" + getOptionalValueOf(point, POINT_PATH).orElse(""))
                .orElse(":");
    }

    @SuppressFBWarnings("NP_NULL_ON_SOME_PATH_FROM_RETURN_VALUE")
    private String getFileName(final String relativePath) {
        return Path.of(PATH_UTIL.getAbsolutePath(relativePath)).getFileName().toString();
    }

    private static class ModuleData {
        private final String name;
        private final Map<String, String> files = new LinkedHashMap<>();
        private final List<CoverageClassHolder> classes = new ArrayList<>();

        ModuleData(final String name) {
            this.name = name;
        }

        void add(final ModuleData module) {
            Map<String, String> ids = new HashMap<>();
            module.files.forEach((id, path) -> {
                var newId = String.valueOf(files.size());
                files.put(newId, path);
                ids.put(id, newId);
            });
            for (var clazz : module.classes) {
                for (var method : clazz.getMethods()) {
                    method.setFileId(ids.getOrDefault(method.getFileId(), ""));
                }
                classes.add(clazz);
            }
        }
    }

    private static class FileCoverage {
        private final FileNode file;
        private final Map<Integer, LineCoverage> lines = new LinkedHashMap<>();
        private final List<CoverageHint> branchPoints = new ArrayList<>();
        private final Map<String, Map<String, CoverageMethod>> methods = new LinkedHashMap<>();

        FileCoverage(final FileNode file) {
            this.file = file;
        }

        void addMethod(final String className, final CoverageMethod method) {
            methods.computeIfAbsent(className, name -> new LinkedHashMap<>())
                    .merge(method.getFullName(), method, (first, next) -> {
                        first.merge(next);
                        return first;
                    });
        }

        private void createMethodNode(final ClassNode classNode, final CoverageMethod method) {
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
            Map<Integer, LineCoverage> methodLines = new HashMap<>();
            for (var point : method.getSequencePoints()) {
                methodLines
                        .computeIfAbsent(point.getLineNumber(), line -> new LineCoverage())
                        .addSequencePoint(point.isVisited());
            }
            methodLines.forEach((number, coverage) ->
                    lines.computeIfAbsent(number, line -> new LineCoverage()).addSequencePoint(coverage.isExecuted()));
            int coveredLines = (int) methodLines.values().stream()
                    .filter(LineCoverage::isExecuted)
                    .count();
            var lineCoverage = builder.withMetric(Metric.LINE)
                    .withCovered(coveredLines)
                    .withMissed(methodLines.size() - coveredLines)
                    .build();
            methodNode.addValue(lineCoverage);
            methodNode.addValue(branchCoverage);
            methodNode.addValue(instructionCoverage);
            methodNode.addValue(new Value(Metric.CYCLOMATIC_COMPLEXITY, method.getComplexity()));
        }

        void createLineCounters() {
            methods.forEach((name, entries) -> {
                var classNode = file.findOrCreateClassNode(name);
                for (var method : entries.values()) {
                    createMethodNode(classNode, method);
                    branchPoints.addAll(method.getBranchPoints());
                }
            });
            addLineValue(file, lines);
            for (var point : branchPoints) {
                var line = lines.get(point.getLineNumber());
                if (line != null) {
                    line.addBranchPoint(point.isVisited());
                }
            }
            lines.forEach(this::addLineAndBranchCounters);
        }

        private void addLineValue(final FileNode node, final Map<Integer, LineCoverage> coveredLines) {
            if (coveredLines.isEmpty()) {
                return;
            }
            int covered = (int) coveredLines.values().stream()
                    .filter(LineCoverage::isExecuted)
                    .count();
            node.addValue(new CoverageBuilder()
                    .withMetric(Metric.LINE)
                    .withCovered(covered)
                    .withMissed(coveredLines.size() - covered)
                    .build());
        }

        private void addLineAndBranchCounters(final int lineNumber, final LineCoverage line) {
            if (line.isExecuted() && line.getCoveredBranches() == 0) {
                // the line itself is covered, even if none of its branches has been taken
                addCounters(file, lineNumber, 1, line.getMissedBranches());
            } else if (line.hasBranches()) {
                addCounters(file, lineNumber, line.getCoveredBranches(), line.getMissedBranches());
            } else {
                addCounters(file, lineNumber, 0, 1);
            }
        }
    }

    private static class CoverageClassHolder extends MutablePair<String, List<CoverageMethod>> {
        @Serial
        private static final long serialVersionUID = 1L;

        CoverageClassHolder(final String className, final List<CoverageMethod> methods) {
            super(className, methods);
        }

        List<CoverageMethod> getMethods() {
            return getRight();
        }

        String getClassName() {
            return getLeft();
        }
    }

    private static class CoverageHint extends MutablePair<Integer, Integer> {
        @Serial
        private static final long serialVersionUID = 1L;

        private final String identity;

        CoverageHint(final Integer lineNumber, final Integer hint, final String identity) {
            super(lineNumber, hint);
            this.identity = identity;
        }

        String pointId() {
            return identity;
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

        void merge(final CoverageMethod other) {
            mergePoints(sequencePoints, other.sequencePoints);
            mergePoints(branchPoints, other.branchPoints);
            if (!sequencePoints.isEmpty()) {
                instructionCovered = (int)
                        sequencePoints.stream().filter(CoverageHint::isVisited).count();
                instructionMissed = sequencePoints.size() - instructionCovered;
            }
            if (!branchPoints.isEmpty()) {
                branchCovered = (int)
                        branchPoints.stream().filter(CoverageHint::isVisited).count();
                branchMissed = branchPoints.size() - branchCovered;
            }
        }

        private static void mergePoints(final List<CoverageHint> first, final List<CoverageHint> next) {
            Map<String, CoverageHint> points = new LinkedHashMap<>();
            for (int i = 0; i < first.size(); i++) {
                var point = first.get(i);
                points.put(pointKey(point, i), point);
            }
            for (int i = 0; i < next.size(); i++) {
                var point = next.get(i);
                var key = pointKey(point, i);
                var existing = points.get(key);
                if (existing == null) {
                    first.add(point);
                    points.put(key, point);
                } else if (point.isVisited()) {
                    existing.setRight(1);
                }
            }
        }

        private static String pointKey(final CoverageHint point, final int index) {
            var identity = point.pointId().equals(":") ? "index:" + index : "point:" + point.pointId();
            return point.getLineNumber() + ":" + identity;
        }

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
