package edu.hm.hafner.coverage;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.Serial;
import java.util.NavigableSet;
import java.util.Objects;
import org.apache.commons.lang3.Strings;

/**
 * A {@link Node} for a specific method.
 *
 * @author Florian Orendi
 */
public final class MethodNode extends Node {
    @Serial
    private static final long serialVersionUID = -5765205034179396434L;

    private static final String LINE_SEPARATOR = "#";
    private static final String INDEX_SEPARATOR = "-";

    private final String signature;
    private /* almost final */ String methodName; // @since 0.25.0
    /** The line number where the code of method begins (not including the method head). */
    private final int lineNumber;
    /** Distinguishes methods with the same name and signature, 0 for the first one (and in old serializations). */
    private final int index;

    /**
     * Creates a new method node with the given name. The line number will be set to 0.
     *
     * @param name The human-readable name of the node
     * @param signature The signature of the method
     */
    public MethodNode(final String name, final String signature) {
        this(name, signature, 0);
    }

    /**
     * Creates a new item node with the given name.
     *
     * @param name The human-readable name of the node
     * @param signature The signature of the method
     * @param lineNumber The line number where the method begins (not including the method head)
     */
    public MethodNode(final String name, final String signature, final int lineNumber) {
        this(name, signature, lineNumber, 0);
    }

    /**
     * Creates a new item node with the given name.
     *
     * @param name The human-readable name of the node
     * @param signature The signature of the method
     * @param lineNumber The line number where the method begins (not including the method head)
     * @param index The index of the method within all methods that have the same name and signature
     */
    MethodNode(final String name, final String signature, final int lineNumber, final int index) {
        super(name + signature);

        this.signature = signature;
        this.methodName = name;
        this.lineNumber = lineNumber;
        this.index = index;
    }

    @Override
    public Metric getMetric() {
        return Metric.METHOD;
    }

    @Override
    public NavigableSet<Metric> getMetrics() {
        var metrics = super.getMetrics();
        if (getValue(Metric.CRAP).isPresent()) { // depends on the values of other metrics
            metrics.add(Metric.CRAP);
        }
        return metrics;
    }

    @Serial
    @SuppressFBWarnings(value = "RCN", justification = "Value might be null in old serializations")
    private Object readResolve() {
        if (methodName == null) { // serialization of old versions
            methodName = getName();
            setName(methodName + signature);
        }
        if (hasLineInId()) { // in old serializations, the line is part of the name
            methodName = Strings.CS.removeEnd(methodName, getLineSuffix());
            setName(methodName);
        }

        return this;
    }

    /**
     * Returns the unique ID of this node. Some tools do not report the signature of a method. Then the line number is
     * part of the ID so that overloaded methods can be distinguished. Some tools report several methods with the same
     * name and signature. Then the index of the method is part of the ID.
     *
     * @return the unique ID of this node
     */
    @Override
    public String getId() {
        var id = index > 0 ? methodName + INDEX_SEPARATOR + index + signature : getName();

        return hasLineInId() ? id + getLineSuffix() : id;
    }

    private boolean hasLineInId() {
        return signature.isEmpty() && hasValidLineNumber();
    }

    private String getLineSuffix() {
        return LINE_SEPARATOR + lineNumber;
    }

    @Override
    public boolean matches(final Metric searchMetric, final String searchName) {
        return getMetric() == searchMetric
                && (getId().equals(searchName) || getName().equals(searchName));
    }

    @Override
    public boolean matches(final Metric searchMetric, final int searchNameHashCode) {
        return getMetric() == searchMetric
                && (getId().hashCode() == searchNameHashCode || getName().hashCode() == searchNameHashCode);
    }

    @Override
    public Node copy() {
        return new MethodNode(getMethodName(), getSignature(), getLineNumber(), index);
    }

    /**
     * Checks whether the line number is valid.
     *
     * @return {@code true} if the line number is valid, else {@code false}
     */
    public boolean hasValidLineNumber() {
        return lineNumber > 0;
    }

    public int getLineNumber() {
        return lineNumber;
    }

    public String getSignature() {
        return signature;
    }

    public String getMethodName() {
        return methodName;
    }

    @Override
    public boolean isAggregation() {
        return false;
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
        var that = (MethodNode) o;
        return lineNumber == that.lineNumber
                && index == that.index
                && Objects.equals(signature, that.signature)
                && Objects.equals(methodName, that.methodName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), signature, methodName, lineNumber, index);
    }

    @Override
    public String toString() {
        return "[%s] %s <%s>".formatted(getMetric(), getName(), getLineNumber());
    }
}
