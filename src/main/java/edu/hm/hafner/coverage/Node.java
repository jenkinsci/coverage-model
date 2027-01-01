package edu.hm.hafner.coverage;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import edu.hm.hafner.util.Ensure;
import edu.hm.hafner.util.TreeString;
import edu.umd.cs.findbugs.annotations.CheckForNull;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableSet;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.RegExUtils;
import org.apache.commons.lang3.tuple.ImmutablePair;

/**
 * A hierarchical decomposition of coverage results.
 *
 * @author Ullrich Hafner
 */
@SuppressWarnings({"PMD.GodClass", "PMD.ExcessivePublicCount", "PMD.CyclomaticComplexity", "PMD.CouplingBetweenObjects"
})
public abstract class Node implements Serializable {
    @Serial
    private static final long serialVersionUID = -6608885640271135273L;

    private static final ValueCalculator VALUE_CALCULATOR = new ValueCalculator();

    static final String EMPTY_NAME = "-";
    static final String ROOT = "^";

    private /* almost final */ String name;

    @SuppressWarnings("serial")
    private final List<Node> children = new ArrayList<>();

    @SuppressWarnings("serial")
    private final List<Value> values = new ArrayList<>();

    @CheckForNull
    private Node parent;

    /**
     * Creates a new node with the given name.
     *
     * @param name the human-readable name of the node
     */
    protected Node(final String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

    /**
     * Returns the unique ID of this node. This ID must be unique for the direct children in this node. Other nodes in
     * the tree hierarchy may reuse the same ID.
     *
     * @return the unique ID of this node
     */
    public String getId() {
        return getName();
    }

    void setName(final String name) { // Should only be used during the deserialization of old reports
        this.name = name;
    }

    /**
     * Returns the name of the parent element or {@link #ROOT} if there is no such element.
     *
     * @return the name of the parent element
     */
    public String getParentName() {
        if (parent == null) {
            return ROOT;
        }
        var type = parent.getMetric();

        List<String> parentsOfSameType = new ArrayList<>();
        for (var node = parent; node != null && node.getMetric() == type; node = node.parent) {
            parentsOfSameType.addFirst(node.getName());
        }
        return String.join(".", parentsOfSameType);
    }

    /**
     * Returns the type of this node as a container metric, e.g., {@link Metric#FILE} for a file. This metric also
     * defines the coverage of the nodes of this type, e.g., the number of covered files.
     *
     * @return the container metric of this node
     */
    public abstract Metric getMetric();

    /**
     * Returns the available metrics for the whole tree starting with this node.
     *
     * @return the elements in this tree
     */
    public NavigableSet<Metric> getMetrics() {
        NavigableSet<Metric> elements = children.stream()
                .map(Node::getMetrics)
                .flatMap(Collection::stream)
                .collect(Collectors.toCollection(TreeSet::new));

        getMetricsOfValues().forEach(elements::add);
        if (elements.stream().anyMatch(Metric::isCoverage)) {
            elements.add(getMetric());
        }
        if (elements.contains(Metric.LINE)) {
            // These metrics depend on the existence of other metrics
            elements.add(Metric.LOC);
        }
        return elements;
    }

    /**
     * Returns whether results for the specified metric are available within the tree spanned by this node.
     *
     * @param searchMetric the metric to look for
     * @return {@code true} if results for the specified metric are available, {@code false} otherwise
     */
    public boolean containsMetric(final Metric searchMetric) {
        return getMetrics().contains(searchMetric);
    }

    /**
     * Returns a collection of source folders that contain the source code files of all {@link FileNode file nodes}.
     *
     * @return a collection of source folders
     */
    public Set<String> getSourceFolders() {
        return children.stream()
                .map(Node::getSourceFolders)
                .flatMap(Collection::parallelStream)
                .collect(Collectors.toSet());
    }

    /**
     * Returns whether this node has children or not.
     *
     * @return {@code true} if this node has children, {@code false} otherwise
     */
    public boolean hasChildren() {
        return !children.isEmpty();
    }

    public List<Node> getChildren() {
        return new ArrayList<>(children);
    }

    /**
     * Appends the specified child element to the list of children.
     *
     * @param child the child to add
     */
    public void addChild(final Node child) {
        if (hasChild(child.getMetric(), child.getId())) {
            throw new IllegalArgumentException("There is already the same child %s with the name %s in %s"
                    .formatted(child, child.getName(), this));
        }

        children.add(child);
        child.setParent(this);
    }

    @SuppressWarnings("PMD.NullAssignment") // remove link to parent
    protected void removeChild(final Node child) {
        Ensure.that(children.contains(child)).isTrue("The node %s is not a child of this node %s", child, this);

        children.remove(child);
        child.parent = null;
    }

    /**
     * Returns whether this node has a child with the specified name.
     *
     * @param childName the name of the child to look for
     * @return {@code true} if this node has a child with the specified name, {@code false} otherwise
     */
    public boolean hasChild(final String childName) {
        return children.stream().map(Node::getId).anyMatch(childName::equals);
    }

    /**
     * Returns whether this node has a child with the specified metric and name. Children with the same name but a
     * different metric (e.g., a module and a package that both use the empty name) are not considered as duplicates.
     *
     * @param childMetric the metric of the child to look for
     * @param childName the name of the child to look for
     * @return {@code true} if this node has a child with the specified metric and name, {@code false} otherwise
     */
    public boolean hasChild(final Metric childMetric, final String childName) {
        return children.stream()
                .filter(child -> child.getMetric() == childMetric)
                .map(Node::getId)
                .anyMatch(childName::equals);
    }

    /**
     * Adds alls given nodes as children to the current node.
     *
     * @param nodes nodes to add
     */
    public void addAllChildren(final Collection<? extends Node> nodes) {
        nodes.forEach(this::addChild);
    }

    /**
     * Adds alls given nodes as children to the current node.
     *
     * @param nodes nodes to add
     */
    public void addAllChildren(final Node... nodes) {
        addAllChildren(List.of(nodes));
    }

    /**
     * Returns the parent node.
     *
     * @return the parent, if existent
     * @throws NoSuchElementException if no parent exists
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "This class is about walking through a tree of nodes.")
    public Node getParent() {
        if (parent == null) {
            throw new NoSuchElementException("Parent is not set");
        }
        return parent;
    }

    /**
     * Returns whether this node is the root of the tree.
     *
     * @return {@code true} if this node is the root of the tree, {@code false} otherwise
     */
    public boolean isRoot() {
        return parent == null;
    }

    /**
     * Returns whether this node has a parent node.
     *
     * @return {@code true} if this node has a parent node, {@code false} if it is the root of the hierarchy
     */
    public boolean hasParent() {
        return !isRoot();
    }

    private void setParent(final Node parent) {
        this.parent = Objects.requireNonNull(parent);
    }

    public List<Value> getValues() {
        return List.copyOf(values);
    }

    /**
     * Appends the specified value to the list of values.
     *
     * @param value the value to add
     */
    public void addValue(final Value value) {
        var existing = Value.findValue(value.getMetric(), values);
        if (existing.isPresent()) {
            throw new IllegalArgumentException("There is already a leaf %s with the metric %s in %s"
                    .formatted(existing.get(), value.getMetric(), this));
        }
        replaceValue(value);
    }

    /**
     * Replaces an existing value of the specified metric with the specified value. If no value with the specified
     * metric exists, then the value is added.
     *
     * @param value the value to replace
     */
    public void replaceValue(final Value value) {
        values.stream()
                .filter(v -> v.getMetric() == value.getMetric())
                .findAny()
                .ifPresent(values::remove);
        values.add(value);
    }

    protected void addAllValues(final Collection<? extends Value> additionalValues) {
        additionalValues.forEach(this::addValue);
    }

    /**
     * Returns the available metrics for the whole tree starting with this node.
     *
     * @return the elements in this tree
     */
    public NavigableSet<Metric> getValueMetrics() {
        NavigableSet<Metric> elements = children.stream()
                .map(Node::getValueMetrics)
                .flatMap(Collection::stream)
                .collect(Collectors.toCollection(TreeSet::new));

        getMetricsOfValues().forEach(elements::add);
        return elements;
    }

    private Stream<Metric> getMetricsOfValues() {
        return values.stream().map(Value::getMetric);
    }

    /**
     * Returns the value for the specified metric. The value is aggregated for the whole subtree this node is the root
     * of using the {@link Metric#getDefaultAggregation() default aggregation} of the metric.
     *
     * @param searchMetric the metric to get the value for
     * @return the value for the specified metric or an empty result if no value has been defined
     */
    public Optional<Value> getValue(final Metric searchMetric) {
        return getValue(searchMetric, searchMetric.getDefaultAggregation());
    }

    /**
     * Returns the value for the specified metric using the specified aggregation type. The value is computed for the
     * whole subtree this node is the root of. The {@link MetricAggregation#OVERALL overall} value combines all values
     * of the subtree. The {@link MetricAggregation#MAXIMUM maximum} and {@link MetricAggregation#MINIMUM minimum}
     * select the largest or smallest value of the elements that provide the metric (see
     * {@link Metric#getTargetNodes(Node)}). If a subtree contains no such elements, then the value that is stored in
     * the root of that subtree is used instead (e.g., the complexity of a file if a parser reports the complexity for
     * files only). Empty coverage values are ignored. Container metrics (e.g., the file coverage) provide only an
     * overall value.
     *
     * @param searchMetric the metric to get the value for
     * @param aggregation the aggregation type to use
     * @return the value for the specified metric or an empty result if no value has been defined
     */
    public Optional<Value> getValue(final Metric searchMetric, final MetricAggregation aggregation) {
        return VALUE_CALCULATOR.getValue(this, searchMetric, aggregation);
    }

    /**
     * Returns the value for the specified metric. The value is aggregated for the whole subtree this node is the root
     * of.
     *
     * @param searchMetric the metric to get the value for
     * @param defaultValue the default value to return if no value has been defined for the specified metric
     * @param <T> the concrete type of the value
     * @return coverage ratio
     */
    @SuppressWarnings("unchecked")
    public <T extends Value> T getTypedValue(final Metric searchMetric, final T defaultValue) {
        var possiblyValue = getValue(searchMetric);

        //noinspection unchecked
        return possiblyValue
                .map(value -> (T) defaultValue.getClass().cast(value))
                .orElse(defaultValue);
    }

    /**
     * Aggregates all values that are part of the subtree that is spanned by this node. Each metric is aggregated using
     * its {@link Metric#getDefaultAggregation() default aggregation}.
     *
     * @return aggregation of values below this tree
     */
    public List<Value> aggregateValues() {
        return computeValues(this::getValue);
    }

    /**
     * Aggregates all values that are part of the subtree that is spanned by this node using the specified aggregation.
     * See {@link #getValue(Metric, MetricAggregation)} for details on how the values are aggregated. Metrics without a
     * value are omitted.
     *
     * @param aggregation the aggregation type to use
     * @return aggregation of values below this tree
     * @see #aggregateValues()
     * @see #getValue(Metric, MetricAggregation)
     */
    public List<Value> aggregateValues(final MetricAggregation aggregation) {
        return computeValues(searchMetric -> getValue(searchMetric, aggregation));
    }

    private List<Value> computeValues(final Function<Metric, Optional<Value>> valueProvider) {
        return getMetrics().stream()
                .sorted()
                .map(valueProvider)
                .flatMap(Optional::stream)
                .collect(Collectors.toList());
    }

    /**
     * Computes the delta of all metrics between this node and the specified reference node. Each metric is aggregated
     * using its {@link Metric#getDefaultAggregation() default aggregation}. See {@link #computeDelta(Node,
     * MetricAggregation)} for details.
     *
     * @param reference the reference node
     * @return the delta for each available metric
     */
    public List<Difference> computeDelta(final Node reference) {
        return computeDelta(reference, MetricAggregation.getDefault());
    }

    /**
     * Computes the delta of all metrics between this node and the specified reference node using the specified
     * aggregation, e.g., the difference between the maximum cyclomatic complexity of the methods of both trees. Each
     * delta value is computed by the value specific {@link Value#subtract(Value)} method. If the reference node does
     * not contain a specific metric, then no delta is computed and the metric is omitted in the result.
     *
     * @param reference the reference node
     * @param aggregation the aggregation that is used to compute the values of both nodes
     * @return the delta for each available metric, sorted by metric
     * @see #aggregateValues(MetricAggregation)
     */
    public List<Difference> computeDelta(final Node reference, final MetricAggregation aggregation) {
        var referenceValues = reference.aggregateValues(aggregation);
        return aggregateValues(aggregation).stream()
                .flatMap(value -> Value.findValue(value.getMetric(), referenceValues).map(value::subtract).stream())
                .collect(Collectors.toList());
    }

    /**
     * Returns recursively all nodes for the specified metric type.
     *
     * @param searchMetric the metric to look for
     * @return all nodes for the given metric
     */
    public List<Node> getAll(final Metric searchMetric) {
        List<Node> childNodes = children.stream()
                .map(child -> child.getAll(searchMetric))
                .flatMap(List::stream)
                .collect(Collectors.toList());
        if (getMetric() == searchMetric) {
            childNodes.add(this);
        }
        return childNodes;
    }

    private <T extends Node> List<T> getAll(final Metric searchMetric, final Function<Node, T> cast) {
        return getAll(searchMetric).stream().map(cast).collect(Collectors.toList());
    }

    public List<FileNode> getAllFileNodes() {
        return getAll(Metric.FILE, FileNode.class::cast);
    }

    public List<ClassNode> getAllClassNodes() {
        return getAll(Metric.CLASS, ClassNode.class::cast);
    }

    public List<MethodNode> getAllMethodNodes() {
        return getAll(Metric.METHOD, MethodNode.class::cast);
    }

    /**
     * Finds the metric with the given name starting from this node.
     *
     * @param searchMetric the metric to search for
     * @param searchName the name of the node
     * @return the result if found
     */
    public Optional<Node> find(final Metric searchMetric, final String searchName) {
        if (matches(searchMetric, searchName)) {
            return Optional.of(this);
        }
        return children.stream()
                .map(child -> child.find(searchMetric, searchName))
                .flatMap(Optional::stream)
                .findAny();
    }

    /**
     * Searches for a package within this node that has the given name.
     *
     * @param searchName the name of the package
     * @return the first matching package or an empty result, if no such package exists
     */
    public Optional<PackageNode> findPackage(final String searchName) {
        return find(Metric.PACKAGE, searchName).map(PackageNode.class::cast);
    }

    /**
     * Searches for a file within this node that has the given relative path.
     *
     * @param searchPath the path of the file
     * @return the first matching file or an empty result, if no such file exists
     */
    public Optional<FileNode> findFile(final String searchPath) {
        return find(Metric.FILE, searchPath).map(FileNode.class::cast);
    }

    private Optional<FileNode> findFile(final String fileName, final String relativePath) {
        return getAllFileNodes().stream()
                .filter(fileNode -> (fileNode.getName().equals(fileName)
                                || fileNode.getFileName().equals(fileName))
                        && fileNode.getRelativePath().equals(relativePath))
                .findAny();
    }

    /**
     * Searches for a class within this node that has the given name.
     *
     * @param searchName the name of the class
     * @return the first matching class or an empty result, if no such class exists
     */
    public Optional<ClassNode> findClass(final String searchName) {
        return find(Metric.CLASS, PackageNode.normalizePackageName(searchName)).map(ClassNode.class::cast);
    }

    /**
     * Searches for a method within this node that has the given name and signature. If the signature is empty because
     * the tool does not report it, then the result is not unique for overloaded methods.
     *
     * @param searchName the name of the method
     * @param searchSignature the signature of the method
     * @return the first matching method or an empty result, if no such method exists
     */
    public Optional<MethodNode> findMethod(final String searchName, final String searchSignature) {
        return getAll(Metric.METHOD).stream()
                .map(MethodNode.class::cast)
                .filter(node -> node.getMethodName().equals(searchName)
                        && node.getSignature().equals(searchSignature))
                .findAny();
    }

    public List<Mutation> getMutations() {
        return getChildren().stream()
                .map(Node::getMutations)
                .flatMap(Collection::stream)
                .collect(Collectors.toList());
    }

    public List<TestCase> getTestCases() {
        return getChildren().stream()
                .map(Node::getTestCases)
                .flatMap(Collection::stream)
                .collect(Collectors.toList());
    }

    /**
     * Returns the file names that are contained within the subtree of this node.
     *
     * @return the file names
     */
    public Set<String> getFiles() {
        return children.stream().map(Node::getFiles).flatMap(Collection::stream).collect(Collectors.toSet());
    }

    /**
     * Finds the metric with the given hash code starting from this node.
     *
     * @param searchMetric the metric to search for
     * @param searchNameHashCode the hash code of the node name
     * @return the result if found
     */
    public Optional<Node> findByHashCode(final Metric searchMetric, final int searchNameHashCode) {
        if (matches(searchMetric, searchNameHashCode)) {
            return Optional.of(this);
        }
        return children.stream()
                .map(child -> child.findByHashCode(searchMetric, searchNameHashCode))
                .flatMap(Optional::stream)
                .findAny();
    }

    /**
     * Returns whether this node matches the specified metric and name.
     *
     * @param searchMetric the metric to search for
     * @param searchName the name of the node
     * @return the result if found
     */
    public boolean matches(final Metric searchMetric, final String searchName) {
        return getMetric() == searchMetric && getId().equals(searchName);
    }

    /**
     * Returns whether this node matches the specified metric and name.
     *
     * @param searchMetric the metric to search for
     * @param searchNameHashCode the hash code of the node name
     * @return the result if found
     */
    public boolean matches(final Metric searchMetric, final int searchNameHashCode) {
        return getMetric() == searchMetric && getId().hashCode() == searchNameHashCode;
    }

    /**
     * Creates a deep copy of the tree with this as a root node.
     *
     * @return the root node of the copied tree
     */
    public Node copyTree() {
        return copyTree(null);
    }

    /**
     * Creates a deep copy of the tree with the specified {@link Node} as root.
     *
     * @param copiedParent The root node
     * @return the copied tree
     */
    public Node copyTree(@CheckForNull final Node copiedParent) {
        return copyTree(copiedParent, f -> true);
    }

    /**
     * Creates a deep copy of the tree with the specified {@link Node} as root.
     *
     * @param copiedParent The root node
     * @param filter the filter to apply to the tree
     * @return the copied tree
     */
    public Node copyTree(@CheckForNull final Node copiedParent, final Function<Node, Boolean> filter) {
        var copy = copyNode();

        if (copiedParent != null) {
            copy.setParent(copiedParent);
        }
        getChildren().stream()
                .filter(filter::apply)
                .map(node -> node.copyTree(this, filter))
                .forEach(copy::addChild);

        return copy;
    }

    /**
     * Creates a deep copy of the tree that contains only the file nodes that have the specified file names. All other
     * file nodes will be removed from the tree.
     *
     * @param fileNames the file names of the files to copy
     * @return the copied tree
     */
    public Node filterByFileNames(final Collection<String> fileNames) {
        return copyTree(null, node -> node.filterByRelativePath(fileNames));
    }

    protected boolean filterByRelativePath(final Collection<String> fileNames) {
        return true;
    }

    /**
     * Creates a copy of this instance that has no children and no parent yet. This method will copy all stored values
     * of this node. This method delegates to the instance local {@link #copy()} method to copy all properties
     * introduced by subclasses.
     *
     * @return the copied node
     */
    public final Node copyNode() {
        var copy = copy();
        getValues().forEach(copy::addValue);
        return copy;
    }

    /**
     * Creates a copy of this instance that has no children and no parent yet. Node properties from the parent class
     * {@link Node} must not be copied. All other immutable properties need to be copied one by one.
     *
     * @return the copied node
     */
    public abstract Node copy();

    /**
     * Merges the test cases of the specified test classes into the corresponding production classes of this coverage
     * tree. The mapping is done by evaluating the name of the test class. If the name of the test class cannot be
     * mapped to a target class, then the tests of this test class are ignored.
     *
     * @param testClassNodes the test classes containing the test cases
     * @return the test classes that have not been merged into this coverage tree
     */
    public Set<ClassNode> mergeTests(final Collection<ClassNode> testClassNodes) {
        var totalTests = testClassNodes.stream()
                .map(testClass -> testClass.getValue(Metric.TESTS))
                .flatMap(Optional::stream)
                .reduce(Value::add)
                .map(Value::asInteger)
                .orElse(0);
        addValue(new Value(Metric.TESTS, totalTests));

        return testClassNodes.stream()
                .map(this::mapTestClass)
                .flatMap(Optional::stream)
                .collect(Collectors.toSet());
    }

    private Optional<ClassNode> mapTestClass(final ClassNode testClassNode) {
        Optional<ClassNode> targetClass =
                findPackage(testClassNode.getPackageName()).map(Node::getAllClassNodes).stream()
                        .flatMap(Collection::stream)
                        .filter(classNode -> classNode.getName().endsWith(createTargetClassName(testClassNode)))
                        .findFirst();
        if (targetClass.isPresent()) {
            targetClass.get().addTestCases(testClassNode.getTestCases());

            return Optional.empty();
        }
        return Optional.of(testClassNode);
    }

    private String createTargetClassName(final ClassNode testClassNode) {
        return RegExUtils.removeAll(testClassNode.getName(), "I?Tests?$");
    }

    /**
     * Creates a new tree of merged {@link Node nodes} if all nodes have the same name and metric. If the nodes have
     * different names or metrics, then these nodes will be attached to a new {@link ContainerNode} node.
     *
     * <p>Modules without a name (see {@link ModuleNode#isUnnamed()}) are merged into the named modules: parsers that do
     * not support module names (e.g., PIT) would otherwise create a separate module next to the module of another
     * parser (e.g., JaCoCo), so that every file would be contained twice. If there is exactly one named module, the
     * unnamed modules are merged completely into this module. If there are several named modules, each package (or
     * other child) of the unnamed modules is merged into the named module that contains the same package. Packages that
     * cannot be assigned to exactly one module remain in an unnamed module.
     *
     * @param nodes the nodes to merge
     * @return a new tree with the merged {@link Node nodes}
     */
    public static Node merge(final List<? extends Node> nodes) {
        var container = new ContainerNode("Container"); // non-compatible nodes will be added to a new container node

        if (nodes.isEmpty()) {
            return container; // Null object
        }
        if (nodes.size() == 1) {
            return nodes.getFirst(); // No merge required
        }

        var mergedModules = mergeUnnamedModules(nodes);
        if (mergedModules.size() == 1) {
            return mergedModules.getFirst();
        }

        Map<ImmutablePair<String, Metric>, ? extends List<Node>> grouped = mergedModules.stream()
                .collect(Collectors.groupingBy(n -> new ImmutablePair<>(n.getName(), n.getMetric())));

        if (grouped.size() == 1) {
            return mergedModules.stream()
                    .reduce(Node::merge)
                    .orElseThrow(() -> new NoSuchElementException("No node found"));
        }

        for (List<Node> matching : grouped.values()) {
            container.addChild(merge(matching));
        }
        return container;
    }

    private static List<Node> mergeUnnamedModules(final List<? extends Node> nodes) {
        List<ModuleNode> unnamed = new ArrayList<>();
        for (Node node : nodes) {
            if (node instanceof ModuleNode module && module.isUnnamed()) {
                unnamed.add(module);
            }
        }
        var named = nodes.stream()
                .filter(node -> node.getMetric() == Metric.MODULE && !isUnnamedModule(node))
                .toList();
        if (unnamed.isEmpty() || named.isEmpty()) {
            return List.copyOf(nodes);
        }

        // copies of the named modules, modules with the same name are merged first
        Map<String, ModuleNode> modules = new LinkedHashMap<>();
        named.stream()
                .collect(Collectors.groupingBy(Node::getName, LinkedHashMap::new, Collectors.toList()))
                .forEach((name, sameName) ->
                        modules.put(name, (ModuleNode) merge(sameName).copyTree()));

        var remaining = new ModuleNode(ModuleNode.UNNAMED);
        for (ModuleNode module : unnamed) {
            for (Node child : module.getChildren()) {
                Node target = findTargetModule(child, modules.values()).orElse(remaining);
                target.mergeChild(child);
            }
            if (modules.size() == 1) {
                var single = modules.values().iterator().next();
                Node target = single; // private methods of Node are not visible for a ModuleNode reference
                target.mergeValues(module);
                module.getSourceFolders().forEach(single::addSource);
            }
        }

        List<Node> result = new ArrayList<>(modules.values());
        if (remaining.hasChildren()) {
            result.add(remaining);
        }
        nodes.stream().filter(node -> node.getMetric() != Metric.MODULE).forEach(result::add);
        return List.copyOf(result);
    }

    private static boolean isUnnamedModule(final Node node) {
        return node instanceof ModuleNode module && module.isUnnamed();
    }

    // The single named module, or the only named module that contains a child with the same ID
    private static Optional<ModuleNode> findTargetModule(final Node child, final Collection<ModuleNode> modules) {
        if (modules.size() == 1) {
            return Optional.of(modules.iterator().next());
        }
        var candidates = modules.stream()
                .filter(module ->
                        module.getChildren().stream().anyMatch(c -> c.getId().equals(child.getId())))
                .toList();
        if (candidates.size() == 1) {
            return Optional.of(candidates.getFirst());
        }
        return Optional.empty();
    }

    private void mergeChild(final Node otherChild) {
        var existingChild = getChildren().stream()
                .filter(c -> c.getId().equals(otherChild.getId()))
                .findFirst();
        if (existingChild.isPresent()) {
            existingChild.get().mergeNode(otherChild);
        } else {
            addChild(otherChild.copyTree());
        }
    }

    /**
     * Creates a new tree of {@link Node nodes} that will contain the merged nodes of the trees that are starting at
     * this and the specified {@link Node}. To merge these two trees, this node and the specified {@code other} root
     * node have to use the same {@link Metric} and name.
     *
     * @param other the other tree to merge (represented by the root node)
     * @return a new tree with the merged {@link Node nodes}
     * @throws IllegalArgumentException if this root node is not compatible to the {@code other} root node
     */
    @SuppressWarnings({"ReferenceEquality", "PMD.CompareObjectsWithEquals"})
    public Node merge(final Node other) {
        if (other == this) {
            return this; // nothing to do
        }

        ensureSameMetric(other);

        if (getName().equals(other.getName())) {
            var combinedReport = copyTree();
            combinedReport.mergeNode(other);
            return combinedReport;
        } else {
            throw new IllegalArgumentException(
                    "Cannot merge nodes with different names: %s - %s".formatted(this, other));
        }
    }

    private void ensureSameMetric(final Node other) {
        if (getMetric() != other.getMetric()) {
            throw new IllegalArgumentException(
                    "Cannot merge nodes of different metrics: %s - %s".formatted(this, other));
        }
    }

    protected void mergeNode(final Node other) {
        ensureSameMetric(other);

        mergeValues(other);

        other.getChildren().forEach(this::mergeChild);
    }

    /**
     * Merges the directly stored values of {@code other} into this node. For metrics present in both nodes, the worse
     * value according to {@link Metric#getTendency()} is retained; metrics present only in {@code other} are copied
     * unchanged. This ensures that merged reports reflect the worst-case quality across multiple targets.
     *
     * @param other the node whose values should be merged into this node
     */
    private void mergeValues(final Node other) {
        for (Value otherValue : other.getValues()) {
            var currentMetric = otherValue.getMetric();

            var existingValue = getValue(currentMetric);
            if (existingValue.isPresent()) {
                if (currentMetric.getTendency() == Metric.MetricTendency.SMALLER_IS_BETTER) {
                    replaceValue(existingValue.get().max(otherValue));
                } else {
                    replaceValue(existingValue.get().min(otherValue));
                }
            } else {
                addValue(otherValue);
            }
        }
    }

    void removeValues() {
        values.clear();
    }

    void removeChildren() {
        children.clear();
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        var node = (Node) o;
        return Objects.equals(name, node.name)
                && Objects.equals(children, node.children)
                && Objects.equals(values, node.values);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, children, values);
    }

    @Override
    public String toString() {
        return getValue(Metric.LINE)
                .map(lineCoverage -> String.format(
                        Locale.ENGLISH,
                        "[%s] %s <%d, %s>",
                        getMetric(),
                        getName(),
                        getChildren().size(),
                        lineCoverage))
                .orElse(String.format(Locale.ENGLISH, "[%s] %s <%d>", getMetric(), getName(), children.size()));
    }

    public boolean isEmpty() {
        return getChildren().isEmpty() && getValues().isEmpty();
    }

    /**
     * Creates a new coverage tree that represents the modified lines coverage. This new tree will contain only those
     * elements that contain modified lines.
     *
     * @param changes the changes of the change set
     * @return the filtered tree
     */
    public Node filterByModifiedLines(final ChangeSet changes) {
        return filterTreeByModifiedLines(changes).orElse(copy());
    }

    protected Optional<Node> filterTreeByModifiedLines(final ChangeSet changes) {
        return filterTreeByMapping(node -> node.filterTreeByModifiedLines(changes));
    }

    /**
     * Creates a new coverage tree that represents the modified files coverage. This new tree will contain only those
     * elements that have modified files. The difference against the modified line coverage is that the modified files
     * coverage tree represents the total coverage of all files with coverage relevant changes, not only the coverage of
     * the modified lines.
     *
     * @param changes the changes of the change set
     * @return the filtered tree
     */
    public Node filterByModifiedFiles(final ChangeSet changes) {
        return filterTreeByModifiedFiles(changes).orElse(copy());
    }

    protected Optional<Node> filterTreeByModifiedFiles(final ChangeSet changes) {
        return filterTreeByMapping(node -> node.filterTreeByModifiedFiles(changes));
    }

    /**
     * Creates a new coverage tree that shows indirect coverage changes. This new tree will contain only those elements
     * that have elements with a modified coverage but with no modified code lines.
     *
     * @param changes the changes of the change set
     * @return the filtered tree
     */
    public Node filterByIndirectChanges(final ChangeSet changes) {
        return filterTreeByIndirectChanges(changes).orElse(copy());
    }

    protected Optional<Node> filterTreeByIndirectChanges(final ChangeSet changes) {
        return filterTreeByMapping(node -> node.filterTreeByIndirectChanges(changes));
    }

    /**
     * Filters a coverage tree by the given mapping function.
     *
     * @param mappingFunction The mapping function to be used
     * @return the root of the pruned coverage tree
     */
    private Optional<Node> filterTreeByMapping(final Function<Node, Optional<Node>> mappingFunction) {
        var prunedChildren = getChildren().stream()
                .map(mappingFunction)
                .flatMap(Optional::stream)
                .collect(Collectors.toList());
        if (prunedChildren.isEmpty()) {
            return Optional.empty();
        }

        var copy = copy();
        copy.addAllChildren(prunedChildren);
        return Optional.of(copy);
    }

    /**
     * Creates a new method node with the given method name and signature. Then the newly created node is added to this
     * list of children.
     *
     * @param methodName the method name
     * @param signature the signature of the method
     * @return the created and linked node
     */
    public MethodNode createMethodNode(final String methodName, final String signature) {
        return addChildNode(new MethodNode(methodName, signature));
    }

    /**
     * Creates a new method node with the given name and signature and adds it to the list of children. If there is
     * already a method with the same name and signature, then the new method gets a different {@link #getId() ID}. The
     * name and signature are not changed.
     *
     * @param methodName the method name
     * @param signature the signature of the method
     * @return the created method node
     */
    public MethodNode createUniqueMethodNode(final String methodName, final String signature) {
        var index = 0;
        var methodNode = new MethodNode(methodName, signature);
        while (hasChild(Metric.METHOD, methodNode.getId())) {
            index++;
            methodNode = new MethodNode(methodName, signature, 0, index);
        }
        addChild(methodNode);
        return methodNode;
    }

    /**
     * Creates a new class node with the given name. Then the newly created node is added to this list of children.
     *
     * @param className the class name
     * @return the created and linked node
     */
    public ClassNode createClassNode(final String className) {
        return addChildNode(new ClassNode(className));
    }

    /**
     * Creates a new file node with the given file name and path. Then the newly created node is added to this list of
     * children.
     *
     * @param fileName the file name
     * @param relativePath the relative path of the file
     * @return the created and linked node
     */
    public FileNode createFileNode(final String fileName, final TreeString relativePath) {
        return addChildNode(new FileNode(FilenameUtils.getName(fileName), relativePath));
    }

    /**
     * Creates a new package node with the given name. Then the newly created node is added to this list of children.
     *
     * @param packageName the package name
     * @return the created and linked node
     */
    public PackageNode createPackageNode(final String packageName) {
        return addChildNode(new PackageNode(packageName));
    }

    @CanIgnoreReturnValue
    private <T extends Node> T addChildNode(final T child) {
        addChild(child);
        return child;
    }

    /**
     * Searches for the specified class node. If the class node is not found, then a new class node will be created and
     * linked to this node.
     *
     * @param className the class name
     * @return the created and linked class node
     * @see #createClassNode(String)
     */
    public ClassNode findOrCreateClassNode(final String className) {
        return findClass(className).orElseGet(() -> createClassNode(className));
    }

    /**
     * Searches for the specified file node. If the file node is not found, then a new file node will be created and
     * linked to this node.
     *
     * @param fileName the file name
     * @param relativePath the relative path of the file
     * @return the existing or created file node
     * @see #createFileNode(String, TreeString)
     */
    public FileNode findOrCreateFileNode(final String fileName, final TreeString relativePath) {
        return findFile(fileName, relativePath.toString()).orElseGet(() -> createFileNode(fileName, relativePath));
    }

    /**
     * Searches for the specified package node. If the package node is not found, then a new package node will be
     * created and linked to this module node.
     *
     * @param packageName the package name
     * @return the existing or created package node
     * @see #createPackageNode(String)
     */
    public PackageNode findOrCreatePackageNode(final String packageName) {
        var normalizedPackageName = PackageNode.normalizePackageName(packageName);

        return findPackage(normalizedPackageName).orElseGet(() -> createPackageNode(normalizedPackageName));
    }

    /**
     * Returns whether this node is an aggregation of other nodes. Aggregation nodes do not store values, they rather
     * aggregate the values of their children.
     *
     * @return {@code true} if this node is an aggregation node, {@code false} otherwise
     */
    public abstract boolean isAggregation();
}
