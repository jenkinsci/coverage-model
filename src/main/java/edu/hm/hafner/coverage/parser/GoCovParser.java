package edu.hm.hafner.coverage.parser;

import edu.hm.hafner.coverage.Coverage.CoverageBuilder;
import edu.hm.hafner.coverage.CoverageParser;
import edu.hm.hafner.coverage.FileNode;
import edu.hm.hafner.coverage.Metric;
import edu.hm.hafner.coverage.ModuleNode;
import edu.hm.hafner.util.FilteredLog;
import edu.hm.hafner.util.LineRange;
import edu.hm.hafner.util.LookaheadStream;
import edu.hm.hafner.util.PathUtil;
import edu.hm.hafner.util.TreeStringBuilder;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.Serial;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;

/**
 * A parser for Go coverage reports. These reports identify a source file using the import path of its package, e.g.
 * {@code example.com/module/package/file.go}. This import path is stored as relative path of the file nodes, use the
 * {@link GoModuleResolver} to map it to a file in the workspace. The report does not contain the names of the Go
 * modules, so the names of the module and package nodes are derived from the structure of the import path.
 *
 * @see <a href="https://go.dev/doc/build-cover">Go coverage profiling support</a>
 * @author Ullrich Hafner
 */
public class GoCovParser extends CoverageParser {
    @Serial
    private static final long serialVersionUID = -4511292826873362408L;

    private static final PathUtil PATH_UTIL = new PathUtil();
    private static final String SLASH = "/";
    private static final Pattern LINE_PATTERN = Pattern.compile("(?<path>[^:]+):"
            + "(?<lineStart>\\d+)\\.(?<columnStart>\\d+),"
            + "(?<lineEnd>\\d+)\\.(?<columnEnd>\\d+)\\s+"
            + "(?<statements>\\d+)\\s+"
            + "(?<executions>\\d+)");

    /** Creates a new instance of {@link GoCovParser}. */
    public GoCovParser() {
        super(ProcessingMode.FAIL_FAST);
    }

    /**
     * Creates a new instance of {@link GoCovParser}.
     *
     * @param processingMode determines whether to ignore errors
     */
    public GoCovParser(final ProcessingMode processingMode) {
        super(processingMode);
    }

    @Override
    protected ModuleNode parseReport(final Reader reader, final String reportFile, final FilteredLog log) {
        try (var bufferedReader = new BufferedReader(reader);
                var lines = bufferedReader.lines();
                var stream = new LookaheadStream(lines, reportFile)) {
            // Store the coverage information per file in different maps so we can merge them afterward
            var coveredRangesPerFile = new HashMap<String, List<LineRange>>();
            var coveredInstructionsPerFile = new HashMap<String, Integer>();
            var missedRangesPerFile = new HashMap<String, List<LineRange>>();
            var missedInstructionsPerFile = new HashMap<String, Integer>();
            var files = new HashSet<FileNode>();
            // With -coverpkg, every test binary reports each instrumented block, so the same block occurs repeatedly
            var blocks = new LinkedHashMap<String, Block>();

            var builder = new TreeStringBuilder();
            var modules = new LinkedHashMap<String, ModuleNode>();
            var projectName = StringUtils.EMPTY;
            while (stream.hasNext()) {
                var line = stream.next();
                var matcher = LINE_PATTERN.matcher(line);
                if (matcher.find()) {
                    var importPath = ImportPath.parse(matcher.group("path"));
                    projectName = importPath.projectName();

                    var fileNode = modules.computeIfAbsent(importPath.moduleName(), ModuleNode::new)
                            .findOrCreatePackageNode(importPath.packageName())
                            .findOrCreateFileNode(
                                    importPath.fileName(),
                                    builder.intern(PATH_UTIL.getRelativePath(importPath.path())));

                    var instructions = asInt(matcher, "statements");
                    var range = new LineRange(asInt(matcher, "lineStart"), asInt(matcher, "lineEnd"));
                    files.add(fileNode);
                    var block = new Block(fileNode.getId(), range, instructions, asInt(matcher, "executions") > 0);
                    blocks.merge(fileNode.getId() + ":" + getPosition(matcher), block, Block::merge);
                }
            }

            for (Block block : blocks.values()) {
                if (block.covered()) {
                    merge(coveredRangesPerFile, block.fileId(), block.range());
                    coveredInstructionsPerFile.merge(block.fileId(), block.statements(), Integer::sum);
                } else {
                    merge(missedRangesPerFile, block.fileId(), block.range());
                    missedInstructionsPerFile.merge(block.fileId(), block.statements(), Integer::sum);
                }
            }

            builder.dedup();

            buildCoverages(
                    files,
                    coveredInstructionsPerFile,
                    missedInstructionsPerFile,
                    coveredRangesPerFile,
                    missedRangesPerFile);

            handleEmptyResults(reportFile, log, modules.isEmpty());

            var container = new ModuleNode(projectName);
            container.addAllChildren(modules.values());
            return container;
        } catch (IOException exception) {
            throw new ParsingException(exception, "Can't read the coverage report: %s", reportFile);
        }
    }

    private String getPosition(final Matcher matcher) {
        return matcher.group("lineStart") + "." + matcher.group("columnStart") + "," + matcher.group("lineEnd") + "."
                + matcher.group("columnEnd");
    }

    private void buildCoverages(
            final Set<FileNode> files,
            final Map<String, Integer> coveredInstructionsPerFile,
            final Map<String, Integer> missedInstructionsPerFile,
            final Map<String, List<LineRange>> coveredRangesPerFile,
            final Map<String, List<LineRange>> missedRangesPerFile) {
        var lineBuilder = new CoverageBuilder().withMetric(Metric.LINE);
        var instructionBuilder = new CoverageBuilder().withMetric(Metric.INSTRUCTION);
        for (FileNode file : files) {
            var coveredInstructions = coveredInstructionsPerFile.getOrDefault(file.getId(), 0);
            var missedInstructions = missedInstructionsPerFile.getOrDefault(file.getId(), 0);
            file.addValue(instructionBuilder
                    .withCovered(coveredInstructions)
                    .withMissed(missedInstructions)
                    .build());

            var coveredLines = getLines(coveredRangesPerFile, file);
            var missedLines = getLines(missedRangesPerFile, file);
            missedLines.removeAll(coveredLines);

            file.addValue(lineBuilder
                    .withCovered(coveredLines.size())
                    .withMissed(missedLines.size())
                    .build());

            coveredLines.forEach(line -> addCounters(file, line, 1, 0));
            missedLines.forEach(line -> addCounters(file, line, 0, 1));
        }
    }

    private Set<Integer> getLines(final Map<String, List<LineRange>> coveredRangesPerFile, final FileNode file) {
        return coveredRangesPerFile.getOrDefault(file.getId(), List.of()).stream()
                .map(LineRange::getLines)
                .flatMap(Collection::stream)
                .collect(Collectors.toSet());
    }

    private void merge(final Map<String, List<LineRange>> map, final String key, final LineRange value) {
        map.merge(key, new ArrayList<>(List.of(value)), (oldValue, newValue) -> {
            oldValue.addAll(newValue);
            return oldValue;
        });
    }

    private int asInt(final Matcher matcher, final String group) {
        try {
            return Integer.parseInt(matcher.group(group));
        } catch (NumberFormatException exception) {
            return 0;
        }
    }

    /**
     * A block of a Go coverage profile. A block counts as covered if any test binary executed it.
     *
     * @param fileId the ID of the file that contains the block
     * @param range the lines of the block
     * @param statements the number of statements in the block
     * @param covered determines whether the block has been executed
     */
    private record Block(String fileId, LineRange range, int statements, boolean covered) {
        Block merge(final Block other) {
            return new Block(fileId, range, statements, covered || other.covered);
        }
    }

    /**
     * The import path of a Go source file.
     *
     * @param path the complete import path of the file
     * @param projectName the name of the project
     * @param moduleName the name of the module
     * @param packageName the name of the package, might be empty
     * @param fileName the name of the file
     */
    private record ImportPath(String path, String projectName, String moduleName, String packageName, String fileName) {
        private static final int MINIMUM_SEGMENTS_WITH_MODULE = 4;

        /**
         * Splits the import path of a file. Long paths have the structure {@code [host/]project/module/package/file},
         * in short paths the first segment is used for the project and the module.
         *
         * @param importPath the import path of the file
         * @return the segments of the import path
         */
        static ImportPath parse(final String importPath) {
            var path = importPath.replace('\\', '/');
            var segments = List.of(StringUtils.split(path, SLASH));
            var file = segments.size() - 1;
            if (file < 1) {
                return new ImportPath(path, EMPTY, EMPTY, StringUtils.EMPTY, path);
            }
            if (segments.size() < MINIMUM_SEGMENTS_WITH_MODULE) {
                var name = segments.get(0);
                return new ImportPath(path, name, name, join(segments, 1, file), segments.get(file));
            }
            var module = segments.get(0).contains(".") ? 2 : 1;
            return new ImportPath(
                    path,
                    join(segments, 0, module),
                    segments.get(module),
                    join(segments, module + 1, file),
                    segments.get(file));
        }

        private static String join(final List<String> segments, final int start, final int end) {
            return String.join(SLASH, segments.subList(start, end));
        }
    }
}
