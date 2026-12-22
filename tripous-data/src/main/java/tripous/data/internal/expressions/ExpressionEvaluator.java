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

import java.util.ArrayDeque;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Function;

import static tripous.data.internal.expressions.ExpressionNode.*;
import static tripous.data.internal.expressions.ExpressionTokenKind.*;

/** Evaluates parsed expressions against a row value source without changing the source. */
final class ExpressionEvaluator {
    private final Function<ColumnNode, Object> readColumn;
    private final DataValueComparer comparer;

    //  ● Private methods
    /** Decodes a literal only when its branch is reached. */
    private static Object literal(ExpressionToken token) {
        return switch (token.kind()) {
            case Null -> null;
            case False -> false;
            case True -> true;
            case StringLiteral -> token.text();
            default -> ExpressionNumbers.literal(token);
        };
    }
    /** Applies a prefix operation, propagating unknown values. */
    private static Object unary(UnaryNode node, Object value) {
        if (value == null) {
            return null;
        }
        return switch (node.token().kind()) {
            case Not -> !ExpressionConversions.condition(value);
            case Minus -> ExpressionNumbers.negate(ExpressionNumbers.require(value));
            case Plus -> ExpressionNumbers.require(value);
            default -> throw new IllegalArgumentException("Invalid unary operator");
        };
    }
    /** Implements SQL three-valued logic and skips a right operand that cannot affect the result. */
    private Boolean logical(BinaryNode node, Boolean left) {
        boolean decisive = node.token().kind() == Or;
        if (left != null && left == decisive) {
            return decisive;
        }
        Boolean right = ExpressionConversions.condition(evaluate(node.right()));
        if (right != null && right == decisive) {
            return decisive;
        }
        if (left == null || right == null) {
            return null;
        }
        return !decisive;
    }
    /** Applies arithmetic, concatenation or comparison after the left operand has been evaluated. */
    private Object binary(BinaryNode node, Object left) {
        var op = node.token().kind();
        if (op == And || op == Or) {
            return logical(node, ExpressionConversions.condition(left));
        }
        Object right = evaluate(node.right());
        if (left == null || right == null) {
            return null;
        }
        if (op == Plus && (left instanceof String || right instanceof String)) {
            return ExpressionConversions.text(left) + ExpressionConversions.text(right);
        }
        return switch (op) {
            case Equal -> ExpressionConversions.compare(left, right, comparer) == 0;
            case NotEqual -> ExpressionConversions.compare(left, right, comparer) != 0;
            case Less -> ExpressionConversions.compare(left, right, comparer) < 0;
            case LessOrEqual -> ExpressionConversions.compare(left, right, comparer) <= 0;
            case Greater -> ExpressionConversions.compare(left, right, comparer) > 0;
            case GreaterOrEqual -> ExpressionConversions.compare(left, right, comparer) >= 0;
            default -> ExpressionNumbers.calculate(op, ExpressionNumbers.require(left), ExpressionNumbers.require(right));
        };
    }
    /** Checks a text pattern, including a pattern supplied by another column. */
    private boolean like(Object value, ExpressionNode pattern) {
        if (!(value instanceof String text) || !(evaluate(pattern) instanceof String source)) {
            throw new IllegalArgumentException("LIKE requires text and a non-null text pattern");
        }
        return LikePattern.parse(source).matches(text, comparer);
    }
    /** System.Data ignores null list elements for a non-null operand. */
    private boolean in(Object value, PredicateNode node) {
        for (var item : node.arguments()) {
            Object candidate = evaluate(item);
            if (candidate != null && ExpressionConversions.compare(value, candidate, comparer) == 0) {
                return true;
            }
        }
        return false;
    }
    /** Uses inclusive bounds and three-valued AND with a single read of the tested value. */
    private Boolean between(Object value, PredicateNode node) {
        Object lower = evaluate(node.arguments().getFirst());
        if (lower != null && ExpressionConversions.compare(value, lower, comparer) < 0) {
            return false;
        }
        Object upper = evaluate(node.arguments().getLast());
        if (upper != null && ExpressionConversions.compare(value, upper, comparer) > 0) {
            return false;
        }
        return lower == null || upper == null ? null : Boolean.TRUE;
    }
    /** Negates only known predicate results. */
    private Boolean predicate(PredicateNode node, Object value) {
        if (value == null) {
            return null;
        }
        Boolean result = switch (node.token().kind()) {
            case Like -> like(value, node.arguments().getFirst());
            case In -> in(value, node);
            case Between -> between(value, node);
            default -> throw new IllegalArgumentException("Invalid predicate");
        };
        return result == null ? null : result != node.negated();
    }
    /** Evaluates long left-associated chains on an explicit stack instead of the Java call stack. */
    private Object chain(ExpressionNode node) {
        var pending = new ArrayDeque<ExpressionNode>();
        while (node instanceof BinaryNode || node instanceof NullTestNode || node instanceof PredicateNode) {
            pending.push(node);
            node = switch (node) {
                case BinaryNode binary -> binary.left();
                case PredicateNode predicate -> predicate.operand();
                default -> ((NullTestNode) node).operand();
            };
        }
        Object value = evaluate(node);
        while (!pending.isEmpty()) {
            var operation = pending.pop();
            try {
                if (operation instanceof NullTestNode test) {
                    value = (value == null) != test.negated();
                } else if (operation instanceof PredicateNode test) {
                    value = predicate(test, value);
                } else {
                    value = binary((BinaryNode) operation, value);
                }
            } catch (ArithmeticException | IllegalArgumentException ex) {
                throw new ExpressionEvaluationException(operation.token(), ex);
            }
        }
        return value;
    }
    /** Uses one-based positions and clips the requested length as in DataColumn.Substring. */
    private static String substring(String text, Object index, Object count) {
        if (index == null || count == null) {
            return null;
        }
        if (!(index instanceof Integer start) || !(count instanceof Integer length) || start < 1 || length < 0) {
            throw new IllegalArgumentException("SUBSTRING requires a positive integer index and nonnegative integer length");
        }
        if (length == 0) {
            return "";
        }
        int offset = start - 1;
        if (offset > text.length()) {
            return null;
        }
        return text.substring(offset, offset + Math.min(length, text.length() - offset));
    }
    /** Evaluates only the selected branch of IIF and only a needed ISNULL fallback. */
    private Object function(FunctionNode call) {
        var args = call.arguments();
        Object first = evaluate(args.getFirst());
        if (call.function() == ExpressionFunction.Iif) {
            boolean select = Boolean.TRUE.equals(ExpressionConversions.condition(first));
            return evaluate(args.get(select ? 1 : 2));
        }
        if (call.function() == ExpressionFunction.IsNull) {
            return first == null ? evaluate(args.get(1)) : first;
        }
        if (first == null) {
            return null;
        }
        if (!(first instanceof String text)) {
            throw new IllegalArgumentException("Expected a string argument");
        }
        return switch (call.function()) {
            case Len -> text.length();
            case Trim -> text.strip();
            case Substring -> substring(text, evaluate(args.get(1)), evaluate(args.get(2)));
            default -> throw new IllegalArgumentException("Invalid string function");
        };
    }

    //  ● Construction
    /** Reads current values through a resolver that distinguishes missing names from null columns. */
    ExpressionEvaluator(Function<String, Object> readColumn) {
        comparer = new DataValueComparer(Locale.ROOT, false);
        Objects.requireNonNull(readColumn, "readColumn");
        this.readColumn = node -> readColumn.apply(node.token().text());
    }
    /** Reads bound columns directly without repeating the name lookup during evaluation. */
    ExpressionEvaluator(Map<ColumnNode, DataColumn<?>> columns, Function<DataColumn<?>, Object> valueReader,
                        DataValueComparer comparer) {
        this.comparer = comparer;
        Objects.requireNonNull(valueReader, "valueReader");
        readColumn = node -> {
            var col = columns.get(node);
            if (col == null) {
                throw new IllegalStateException("Missing column binding: " + node.token().text());
            }
            return valueReader.apply(col);
        };
    }
    /** Captures a case-insensitive snapshot of named values for standalone evaluation. */
    ExpressionEvaluator(Map<String, ?> values) {
        comparer = new DataValueComparer(Locale.ROOT, false);
        var columns = new TreeMap<String, Object>(String.CASE_INSENSITIVE_ORDER);
        values.forEach((name, value) -> {
            if (columns.containsKey(name)) {
                throw new IllegalArgumentException("Duplicate expression column: " + name);
            }
            columns.put(name, value);
        });
        readColumn = node -> {
            String name = node.token().text();
            if (!columns.containsKey(name)) {
                throw new IllegalArgumentException("Unknown expression column: " + name);
            }
            return columns.get(name);
        };
    }

    //  ● Evaluation
    /** Evaluates a subtree, preserving the innermost source location on failure. */
    Object evaluate(ExpressionNode node) {
        try {
            return switch (node) {
                case ConstantNode value -> literal(value.token());
                case DateNode date -> date.value();
                case PredicateNode test -> chain(test);
                // Promote narrow columns once at the read boundary, including direct flag conditions.
                case ColumnNode column -> {
                    Object value = readColumn.apply(column);
                    yield switch (value) {
                        case Byte b -> b.intValue();
                        case Short s -> s.intValue();
                        case Double d -> ExpressionNumbers.finite(d);
                        case null, default -> value;
                    };
                }
                case UnaryNode sign -> unary(sign, evaluate(sign.operand()));
                case BinaryNode binary -> chain(binary);
                case NullTestNode test -> chain(test);
                case FunctionNode call -> function(call);
            };
        } catch (ArithmeticException | IllegalArgumentException ex) {
            throw new ExpressionEvaluationException(node.token(), ex);
        }
    }
    /** Evaluates first and converts only the final value to the requested storage type. */
    Object evaluate(ExpressionNode node, DataFieldType target) {
        Object value = evaluate(node);
        try {
            return ExpressionConversions.convert(value, target);
        } catch (ArithmeticException | IllegalArgumentException ex) {
            throw new ExpressionEvaluationException(node.token(), ex);
        }
    }
}
