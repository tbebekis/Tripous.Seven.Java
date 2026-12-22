/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.internal.expressions;

import tripous.data.internal.DataValueComparer;
import tripous.data.DataColumn;
import tripous.data.DataFieldType;
import tripous.data.DataTable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

import static tripous.data.internal.expressions.ExpressionNode.*;

/** A parsed expression with a replaceable, table-specific binding and a declared result type. */
public final class DataExpression {
    private final String expression;
    private final DataFieldType resultType;
    private final ExpressionNode root;
    private final List<ColumnNode> references;
    private Binding binding;

    /** Holds one complete resolution of the syntax tree, published only after all checks pass. */
    private record Binding(DataTable tbl, DataColumn<?> colTarget, IdentityHashMap<ColumnNode, DataColumn<?>> columns,
                           List<DataColumn<?>> dependencies) {
        /** Detects removal or replacement even when the new column has the same name and type. */
        private boolean valid() {
            for (var col : dependencies) {
                if (col.table() != tbl) {
                    return false;
                }
            }
            return colTarget == null || colTarget.table() == tbl;
        }
    }

    //  ● Private methods
    /** Collects every name in source order, including both branches of conditional calls. */
    private static List<ColumnNode> collectReferences(ExpressionNode root) {
        var result = new ArrayList<ColumnNode>();
        var pending = new ArrayDeque<ExpressionNode>();
        pending.push(root);
        while (!pending.isEmpty()) {
            switch (pending.pop()) {
                case ConstantNode ignored -> {
                }
                case DateNode ignored -> {
                }
                case PredicateNode predicate -> {
                    for (var argument : predicate.arguments().reversed()) {
                        pending.push(argument);
                    }
                    pending.push(predicate.operand());
                }
                case ColumnNode column -> result.add(column);
                case UnaryNode unary -> pending.push(unary.operand());
                case NullTestNode test -> pending.push(test.operand());
                case BinaryNode binary -> {
                    pending.push(binary.right());
                    pending.push(binary.left());
                }
                case FunctionNode call -> {
                    for (var argument : call.arguments().reversed()) {
                        pending.push(argument);
                    }
                }
            }
        }
        return List.copyOf(result);
    }
    /** Resolves a reference against the actual schema before any row is read. */
    private static DataColumn<?> resolve(DataTable tbl, DataColumn<?> colTarget, ColumnNode node) {
        String name = node.token().text();
        var col = tbl.findColumn(name);
        if (col == null) {
            throw new ExpressionEvaluationException(node.token(),
                    new IllegalArgumentException("Unknown expression column: " + name));
        }
        if (col == colTarget) {
            throw new ExpressionEvaluationException(node.token(),
                    new IllegalArgumentException("Column cannot reference itself: " + name));
        }
        return col;
    }

    //  ● Construction
    /** Parses once, independently of any table or row. */
    public DataExpression(String expression, DataFieldType resultType) {
        this.expression = Objects.requireNonNull(expression, "expression");
        this.resultType = Objects.requireNonNull(resultType, "resultType");
        if (resultType == DataFieldType.None) {
            throw new IllegalArgumentException("An expression requires a result type.");
        }
        root = ExpressionParser.parse(expression);
        references = collectReferences(root);
    }
    /** Shares immutable syntax without retaining the source table's binding. */
    private DataExpression(DataExpression source) {
        expression = source.expression;
        resultType = source.resultType;
        root = source.root;
        references = source.references;
    }
    /** Creates an independent expression for binding to another table. */
    public DataExpression unboundCopy() {
        return new DataExpression(this);
    }

    //  ● Binding
    /** Returns the exact input text, including whitespace and original spelling. */
    public String expression() {
        return expression;
    }
    /** Returns the logical type used for the final conversion. */
    public DataFieldType resultType() {
        return resultType;
    }
    /** Binds a standalone expression without a destination column. */
    void bind(DataTable tbl) {
        bind(tbl, null);
    }
    /** Resolves all names and rejects direct self-reference. A failed bind preserves the previous binding. */
    void bind(DataTable tbl, DataColumn<?> colTarget) {
        Objects.requireNonNull(tbl, "tbl");
        if (colTarget != null) {
            if (!tbl.containsColumn(colTarget)) {
                throw new IllegalArgumentException("The destination column must belong to the expression table.");
            }
            if (colTarget.type() != resultType.getJavaType()) {
                throw new IllegalArgumentException("Expression result type does not match column: " + colTarget.name());
            }
        }
        var columns = new IdentityHashMap<ColumnNode, DataColumn<?>>();
        var seen = Collections.newSetFromMap(new IdentityHashMap<DataColumn<?>, Boolean>());
        var dependencies = new ArrayList<DataColumn<?>>();
        for (var node : references) {
            var col = resolve(tbl, colTarget, node);
            columns.put(node, col);
            if (seen.add(col)) {
                dependencies.add(col);
            }
        }
        binding = new Binding(tbl, colTarget, columns, List.copyOf(dependencies));
    }
    /** Returns whether the expression has a binding whose source columns still belong to the table. */
    boolean isBound() {
        return binding != null && binding.valid();
    }
    /** Returns the last successfully bound direct dependencies in order of first appearance. */
    List<DataColumn<?>> dependencies() {
        return binding == null ? List.of() : binding.dependencies();
    }
    /** Tests direct dependency by column identity, independently of names and ordinals. */
    boolean dependsOn(DataColumn<?> col) {
        for (var dependency : dependencies()) {
            if (dependency == col) {
                return true;
            }
        }
        return false;
    }

    //  ● Evaluation
    /** Reads current, original or proposed values through the caller's column reader. */
    Object evaluate(Function<DataColumn<?>, Object> valueReader) {
        if (binding == null) {
            throw new IllegalStateException("Expression is not bound.");
        }
        var tbl = binding.tbl();
        return evaluate(valueReader, new DataValueComparer(tbl.locale(), tbl.caseSensitive()));
    }
    /** Evaluates with the table's active or proposed comparison settings. */
    Object evaluate(Function<DataColumn<?>, Object> valueReader, DataValueComparer comparer) {
        var current = binding;
        if (current == null || !current.valid()) {
            throw new IllegalStateException("The expression requires a valid table binding.");
        }
        return new ExpressionEvaluator(current.columns(), valueReader, comparer).evaluate(root, resultType);
    }
}
