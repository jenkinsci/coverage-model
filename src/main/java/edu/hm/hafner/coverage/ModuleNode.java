package edu.hm.hafner.coverage;

import java.io.Serial;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;

/**
 * A {@link Node} which represents a module of a project.
 *
 * @author Melissa Bauer
 */
public final class ModuleNode extends Node {
    @Serial
    private static final long serialVersionUID = 2393265115219226404L;

    /** The name of modules without a name, e.g., the results of parsers that do not support module names (PIT). */
    public static final String UNNAMED = "-";

    @SuppressWarnings("serial")
    private final List<String> sources = new ArrayList<>();

    /**
     * Creates a new module node with the given name.
     *
     * @param name the name of the module
     */
    public ModuleNode(final String name) {
        super(name);
    }

    @Override
    public Metric getMetric() {
        return Metric.MODULE;
    }

    /**
     * Returns whether this module has no name. Parsers that do not support module names (e.g., PIT or Cobertura) use
     * the name {@value #UNNAMED} for the root of their results. Such modules are merged into the named modules of other
     * results (see {@link Node#merge(List)}).
     *
     * @return {@code true} if this module has no name, {@code false} otherwise
     */
    public boolean isUnnamed() {
        return StringUtils.isBlank(getName()) || UNNAMED.equals(getName());
    }

    @Override
    public ModuleNode copy() {
        var moduleNode = new ModuleNode(getName());
        getSourceFolders().forEach(moduleNode::addSource);
        return moduleNode;
    }

    @Override
    public Set<String> getSourceFolders() {
        return new HashSet<>(sources);
    }

    /**
     * Appends the specified source to the list of sources.
     *
     * @param source the source to add
     */
    public void addSource(final String source) {
        sources.add(source);
    }

    /**
     * Splits flat packages into a package hierarchy. Changes the internal tree structure of package nodes in place.
     *
     * <p>Examples:
     *
     * <ul>
     *   <li>A package name {@code "edu"} will produce a single node with the name {@code "edu"}.
     *   <li>A package name {@code "edu.hm.hafner"} will produce three package nodes, that are linked together, starting
     *       with the {@code "edu"} package ({@code "edu" -> "hm" -> "hafner"}).
     * </ul>
     */
    public void splitPackages() {
        var allPackages = getChildren().stream()
                .filter(child -> child.getMetric() == Metric.PACKAGE)
                .toList();
        allPackages.forEach(this::removeChild);
        for (Node packageNode : allPackages) {
            var packageParts = StringUtils.split(packageNode.getName(), "./\\");
            if (packageParts.length > 1) {
                ArrayUtils.reverse(packageParts);
                Optional<PackageNode> splitPackages = Arrays.stream(packageParts)
                        .map(subPackage -> createPackageNode(subPackage, packageNode.getValues()))
                        .reduce(PackageNode::appendPackage);
                var localRoot = splitPackages.get();
                Node localTail = localRoot;
                while (localTail.hasChildren()) {
                    localTail = localTail.getChildren().getFirst();
                }
                localTail.addAllChildren(packageNode.getChildren()); // move the children to the new tail
                mergeSinglePackage(localRoot);
            } else {
                mergeSinglePackage(packageNode);
            }
        }
    }

    private void mergeSinglePackage(final Node packageNode) {
        for (Node existing : getChildren()) {
            if (isEqual(packageNode, existing)) {
                // replace the existing node with the merged nodes
                removeChild(existing);
                var merged = existing.merge(packageNode);
                addChild(merged);

                return;
            }
        }

        addChild(packageNode); // fallback: if the package does not yet exist add it as new package node
    }

    private static boolean isEqual(final Node packageNode, final Node existing) {
        return existing.getMetric() == packageNode.getMetric()
                && existing.getName().equals(packageNode.getName());
    }

    private PackageNode createPackageNode(final String subPackage, final List<Value> existingValues) {
        var packageNode = new PackageNode(subPackage);
        packageNode.addAllValues(existingValues);
        return packageNode;
    }

    @Override
    public boolean isAggregation() {
        return true;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        if (!super.equals(o)) {
            return false;
        }
        var that = (ModuleNode) o;
        return Objects.equals(sources, that.sources);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), sources);
    }

    @Override
    public String toString() {
        return String.format(
                Locale.ENGLISH,
                "[%s] %s <%d> %s",
                getMetric(),
                getName(),
                getChildren().size(),
                getSourceFolders());
    }
}
