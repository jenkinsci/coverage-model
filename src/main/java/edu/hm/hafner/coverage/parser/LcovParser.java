package edu.hm.hafner.coverage.parser;

import edu.hm.hafner.coverage.Coverage.CoverageBuilder;
import edu.hm.hafner.coverage.CoverageParser;
import edu.hm.hafner.coverage.FileNode;
import edu.hm.hafner.coverage.Metric;
import edu.hm.hafner.coverage.ModuleNode;
import edu.hm.hafner.coverage.PackageNode;
import edu.hm.hafner.coverage.Value;
import edu.hm.hafner.util.FilteredLog;
import edu.hm.hafner.util.LookaheadStream;
import edu.hm.hafner.util.PathUtil;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.Serial;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/** A parser for LCOV coverage reports. */
public class LcovParser extends CoverageParser {
    @Serial
    private static final long serialVersionUID = 1L;

    private static final PathUtil PATH_UTIL = new PathUtil();
    private static final int BRANCH_FIELDS = 4;

    /** Creates a new instance of {@link LcovParser}. */
    public LcovParser() {
        this(ProcessingMode.FAIL_FAST);
    }

    /**
     * Creates a new instance of {@link LcovParser}.
     *
     * @param processingMode determines whether to ignore errors
     */
    public LcovParser(final ProcessingMode processingMode) {
        super(processingMode);
    }

    @Override
    @SuppressWarnings({"PMD.CyclomaticComplexity", "PMD.CognitiveComplexity", "NullAway"})
    protected ModuleNode parseReport(final Reader reader, final String fileName, final FilteredLog log) {
        var root = new ModuleNode(EMPTY);
        Map<String, Map<Integer, LineCoverage>> files = new LinkedHashMap<>();
        var currentFile = "";

        try (var br = new BufferedReader(reader);
                var lines = br.lines();
                var stream = new LookaheadStream(lines, fileName)) {
            while (stream.hasNext()) {
                var raw = stream.next();
                var line = raw.trim();
                if (line.isEmpty()) {
                    continue;
                }

                // Source file (SF:<path>)
                if (line.startsWith("SF:")) {
                    currentFile = line.substring(3);
                    files.putIfAbsent(currentFile, new TreeMap<>());
                }

                // Instruction coverage (DA:<line number>,<execution count>[,<checksum>])
                else if (line.startsWith("DA:")) {
                    var parts = line.substring(3).split(",", 3);
                    var ln = Integer.parseInt(parts[0]);
                    var isCovered = parts.length > 1 && Long.parseLong(parts[1]) > 0;
                    getLine(files, currentFile, ln).addExecution(isCovered);
                }
                // Branch coverage (BRDA:<line>,<block>,<branch>,<taken>)
                else if (line.startsWith("BRDA:")) {
                    var parts = line.substring(5).split(",", BRANCH_FIELDS);
                    var ln = Integer.parseInt(parts[0]);
                    if (parts.length == BRANCH_FIELDS) { // incomplete branches are ignored
                        var isTaken = !"-".equals(parts[3]) && Long.parseLong(parts[3]) > 0;
                        getLine(files, currentFile, ln).addBranch(parts[1] + ',' + parts[2], isTaken);
                    }
                }
            }
        } catch (IOException | NumberFormatException e) {
            throw new ParsingException(e);
        }

        if (files.isEmpty()) {
            handleEmptyResults(fileName, log);
            return new ModuleNode("empty");
        }

        createCoverages(root, files);

        return root;
    }

    private void createCoverages(final ModuleNode root, final Map<String, Map<Integer, LineCoverage>> files) {
        // Create nodes in model
        var packageNode = new PackageNode(EMPTY);
        var moduleNode = new ModuleNode(EMPTY);
        moduleNode.addChild(packageNode);
        root.addChild(moduleNode);

        var builder = getTreeStringBuilder();
        var lineBuilder = new CoverageBuilder().withMetric(Metric.LINE);
        var instructionBuilder = new CoverageBuilder().withMetric(Metric.INSTRUCTION);
        var branchBuilder = new CoverageBuilder().withMetric(Metric.BRANCH);

        for (var entry : files.entrySet()) {
            var path = entry.getKey();
            String normalized = normalizePath(path);
            String filename = baseName(normalized);
            var id = builder.intern(PATH_UTIL.getRelativePath(Path.of(normalized)));
            var fileNode = packageNode.findOrCreateFileNode(filename, id);

            // Compute per-file aggregated metrics from the collected per-line data
            int totalLines = entry.getValue().size();
            int coveredInstructions = 0;
            int coveredLines = 0;
            int coveredBranches = 0;
            int missedBranches = 0;
            for (var line : entry.getValue().values()) {
                if (line.isExecuted()) {
                    coveredInstructions++;
                }
                if (line.isExecuted() || line.getCoveredBranches() > 0) {
                    coveredLines++;
                }
                coveredBranches += line.getCoveredBranches();
                missedBranches += line.getMissedBranches();
            }
            int missedInstructions = Math.max(0, totalLines - coveredInstructions);
            int missedLines = Math.max(0, totalLines - coveredLines);

            // Add aggregated values so the aggregator produces PACKAGE/FILE metrics
            fileNode.addValue(instructionBuilder
                    .withCovered(coveredInstructions)
                    .withMissed(missedInstructions)
                    .build());
            fileNode.addValue(lineBuilder
                    .withCovered(coveredLines)
                    .withMissed(missedLines)
                    .build());
            if (coveredBranches + missedBranches > 0) {
                fileNode.addValue(branchBuilder
                        .withCovered(coveredBranches)
                        .withMissed(missedBranches)
                        .build());
            }
            fileNode.addValue(new Value(Metric.LOC, totalLines));

            // Add per-line counters
            entry.getValue().forEach((lineNumber, line) -> addLineAndBranchCounters(fileNode, lineNumber, line));
        }
    }

    private void addLineAndBranchCounters(final FileNode fileNode, final int lineNumber, final LineCoverage line) {
        if (line.isExecuted() && line.getCoveredBranches() == 0) {
            // V8 reports only the branch that was not taken, the line itself is still covered
            addCounters(fileNode, lineNumber, 1, line.getMissedBranches());
        } else if (line.hasBranches()) {
            addCounters(fileNode, lineNumber, line.getCoveredBranches(), line.getMissedBranches());
        } else {
            addCounters(fileNode, lineNumber, 0, 1);
        }
    }

    private static LineCoverage getLine(
            final Map<String, Map<Integer, LineCoverage>> files, final String fileName, final int lineNumber) {
        var lines = files.get(fileName);
        if (lines == null) {
            throw new ParsingException("Line %d is not part of a source file, the 'SF:' entry is missing", lineNumber);
        }
        return lines.computeIfAbsent(lineNumber, l -> new LineCoverage());
    }

    private static String normalizePath(final String path) {
        return path.trim().replace('\\', '/');
    }

    private static String baseName(final String normalizedPath) {
        if (normalizedPath.isEmpty()) {
            return "";
        }
        int idx = normalizedPath.lastIndexOf('/');
        return idx >= 0 ? normalizedPath.substring(idx + 1) : normalizedPath;
    }

    /** Coverage of a single line. A file can have several sections in a report, so the same line can be added again. */
    private static class LineCoverage {
        private final Map<String, Boolean> branches = new HashMap<>();
        private boolean executed;

        void addExecution(final boolean isExecuted) {
            executed = executed || isExecuted;
        }

        void addBranch(final String branch, final boolean isTaken) {
            branches.merge(branch, isTaken, Boolean::logicalOr);
        }

        boolean isExecuted() {
            return executed;
        }

        boolean hasBranches() {
            return !branches.isEmpty();
        }

        int getCoveredBranches() {
            return (int) branches.values().stream().filter(taken -> taken).count();
        }

        int getMissedBranches() {
            return branches.size() - getCoveredBranches();
        }
    }
}
