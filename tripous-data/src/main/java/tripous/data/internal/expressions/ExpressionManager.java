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
import tripous.data.DataTable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/** An immutable calculation plan for one table. Evaluations never write to the source row. */
public final class ExpressionManager {
    private final DataTable tbl;
    private final Map<DataColumn<?>, DataExpression> expressions;
    private final Map<DataColumn<?>, List<DataColumn<?>>> dependents;
    private final List<DataColumn<?>> order;

    //  ● Private methods
    /** Rejects foreign or removed columns even when a local column has the same name. */
    private void checkColumn(DataColumn<?> col) {
        if (!tbl.containsColumn(col)) {
            throw new IllegalArgumentException("Expected a column of the expression table.");
        }
    }
    /** Builds reverse edges in schema order, including edges from ordinary input columns. */
    private Map<DataColumn<?>, List<DataColumn<?>>> indexDependents() {
        var index = new LinkedHashMap<DataColumn<?>, List<DataColumn<?>>>();
        for (var col : tbl.columns()) {
            var expression = expressions.get(col);
            if (expression != null) {
                for (var source : expression.dependencies()) {
                    index.computeIfAbsent(source, key -> new ArrayList<>()).add(col);
                }
            }
        }
        index.replaceAll((source, targets) -> List.copyOf(targets));
        return Map.copyOf(index);
    }
    /** Uses Kahn's algorithm. Only computed inputs contribute to the pending count. */
    private List<DataColumn<?>> sortColumns() {
        var pending = new LinkedHashMap<DataColumn<?>, Integer>();
        var ready = new ArrayDeque<DataColumn<?>>();
        for (var col : tbl.columns()) {
            var expression = expressions.get(col);
            if (expression != null) {
                int count = 0;
                for (var source : expression.dependencies()) {
                    if (isComputed(source)) {
                        count++;
                    }
                }
                if (count == 0) {
                    ready.add(col);
                } else {
                    pending.put(col, count);
                }
            }
        }
        var sorted = new ArrayList<DataColumn<?>>(expressions.size());
        while (!ready.isEmpty()) {
            var col = ready.remove();
            sorted.add(col);
            for (var target : getDependents(col)) {
                if (pending.merge(target, -1, Integer::sum) == 0) {
                    pending.remove(target);
                    ready.add(target);
                }
            }
        }
        if (!pending.isEmpty()) {
            throw cycle(pending.keySet());
        }
        return List.copyOf(sorted);
    }
    /** Follows unresolved inputs until one repeats, trimming the path leading into the cycle. */
    private ExpressionCycleException cycle(Set<DataColumn<?>> pending) {
        var positions = new LinkedHashMap<DataColumn<?>, Integer>();
        var path = new ArrayList<String>();
        DataColumn<?> col = pending.iterator().next();
        while (true) {
            Integer first = positions.putIfAbsent(col, path.size());
            path.add(col.name());
            if (first != null) {
                return new ExpressionCycleException(path.subList(first, path.size()));
            }
            col = expressions.get(col).dependencies().stream().filter(pending::contains).findFirst().orElseThrow();
        }
    }
    /** Evaluates in dependency order, distinguishing an already computed null from an absent value. */
    private Map<DataColumn<?>, Object> evaluate(Collection<DataColumn<?>> targets, DataValueComparer comparer,
                                               Function<DataColumn<?>, Object> reader) {
        Objects.requireNonNull(reader, "reader");
        var staged = new LinkedHashMap<DataColumn<?>, Object>();
        Function<DataColumn<?>, Object> read = col -> staged.containsKey(col) ? staged.get(col) : reader.apply(col);
        for (var col : targets) {
            try {
                staged.put(col, expressions.get(col).evaluate(read, comparer));
            } catch (ExpressionEvaluationException ex) {
                ex.data().put("column", col.name());
                throw ex;
            }
        }
        return Collections.unmodifiableMap(staged);
    }

    //  ● Construction
    /** Starts with no computed columns. */
    public ExpressionManager(DataTable tbl) {
        this(tbl, Map.of());
    }
    /** Checks a complete candidate plan without modifying any existing plan or binding. */
    private ExpressionManager(DataTable tbl, Map<DataColumn<?>, DataExpression> expressions) {
        this.tbl = Objects.requireNonNull(tbl, "tbl");
        this.expressions = Map.copyOf(expressions);
        for (var expression : expressions.values()) {
            if (!expression.isBound()) {
                throw new IllegalStateException("The expression plan contains a stale column binding.");
            }
        }
        dependents = indexDependents();
        order = sortColumns();
    }

    //  ● Configuration
    /** Resolves all formulas against a complete schema before building a single dependency graph. */
    public static ExpressionManager bindSchema(DataTable tbl, Function<DataColumn<?>, DataExpression> definition) {
        var bound = new LinkedHashMap<DataColumn<?>, DataExpression>();
        for (var col : tbl.columns()) {
            var formula = definition.apply(col);
            if (formula != null) {
                var candidate = formula.unboundCopy();
                candidate.bind(tbl, col);
                bound.put(col, candidate);
            }
        }
        return new ExpressionManager(tbl, bound);
    }
    /** Binds a private copy and returns a replacement plan only if the graph is acyclic. */
    public ExpressionManager withExpression(DataColumn<?> col, DataExpression expression) {
        checkColumn(col);
        var candidate = expression.unboundCopy();
        candidate.bind(tbl, col);
        var next = new LinkedHashMap<>(expressions);
        next.put(col, candidate);
        return new ExpressionManager(tbl, next);
    }
    /** Makes the target a normal input again while preserving expressions that reference it. */
    public ExpressionManager withoutExpression(DataColumn<?> col) {
        checkColumn(col);
        if (!isComputed(col)) {
            return this;
        }
        var next = new LinkedHashMap<>(expressions);
        next.remove(col);
        return new ExpressionManager(tbl, next);
    }

    //  ● Dependencies
    /** Reports whether the plan contains any expressions. */
    public boolean hasExpressions() {
        return !expressions.isEmpty();
    }
    /** Reports whether the specified column is calculated by this plan. */
    boolean isComputed(DataColumn<?> col) {
        return expressions.containsKey(col);
    }
    /** Reports whether removing the column would break a calculation. */
    public boolean hasDependents(DataColumn<?> col) {
        return dependents.containsKey(col);
    }
    /** Returns the direct consumers of a column in schema order. */
    List<DataColumn<?>> getDependents(DataColumn<?> col) {
        return dependents.getOrDefault(col, List.of());
    }
    /** Returns a stable order in which every computed dependency precedes its consumers. */
    List<DataColumn<?>> evaluationOrder() {
        return order;
    }

    //  ● Evaluation
    /** Computes every target, including constants, and returns staged results in evaluation order. */
    public Map<DataColumn<?>, Object> evaluateAll(Function<DataColumn<?>, Object> reader) {
        return evaluateAll(reader, new DataValueComparer(tbl.locale(), tbl.caseSensitive()));
    }
    /** Computes both existing and proposed row versions with the supplied text rules. */
    public Map<DataColumn<?>, Object> evaluateAll(Function<DataColumn<?>, Object> reader, DataValueComparer comparer) {
        return evaluate(order, comparer, reader);
    }
    /** Computes the downstream columns of a single changed input. */
    Map<DataColumn<?>, Object> evaluateAffected(DataColumn<?> col, Function<DataColumn<?>, Object> reader) {
        return evaluateAffected(List.of(col), reader);
    }
    /** Visits the union of downstream columns once, even when several paths reach the same target. */
    public Map<DataColumn<?>, Object> evaluateAffected(Collection<? extends DataColumn<?>> changed,
                                                      Function<DataColumn<?>, Object> reader) {
        return evaluateAffected(changed, reader, new DataValueComparer(tbl.locale(), tbl.caseSensitive()));
    }
    /** Reuses the table comparer for an incremental calculation. */
    public Map<DataColumn<?>, Object> evaluateAffected(Collection<? extends DataColumn<?>> changed,
                                                      Function<DataColumn<?>, Object> reader, DataValueComparer comparer) {
        var pending = new ArrayDeque<DataColumn<?>>();
        var affected = new HashSet<DataColumn<?>>();
        for (var col : changed) {
            checkColumn(col);
            pending.add(col);
        }
        while (!pending.isEmpty()) {
            for (var target : getDependents(pending.remove())) {
                if (affected.add(target)) {
                    pending.add(target);
                }
            }
        }
        if (affected.isEmpty()) {
            return Map.of();
        }
        return evaluate(order.stream().filter(affected::contains).toList(), comparer, reader);
    }
}
