/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.internal.expressions;

import java.time.temporal.TemporalAccessor;
import java.util.List;

/** Immutable syntax tree. Names and literals are resolved after parsing. */
sealed interface ExpressionNode {
    /** Returns the token that identifies the node for diagnostics. */
    ExpressionToken token();

    /** A literal with its original numeric spelling or decoded string value. */
    record ConstantNode(ExpressionToken token) implements ExpressionNode {
    }

    /** A date or timestamp validated once when parsing the expression. */
    record DateNode(ExpressionToken token, TemporalAccessor value) implements ExpressionNode {
    }

    /** A reference to a local column, including bracketed names. */
    record ColumnNode(ExpressionToken token) implements ExpressionNode {
    }

    /** A prefix sign or logical negation. */
    record UnaryNode(ExpressionToken token, ExpressionNode operand) implements ExpressionNode {
    }

    /** An arithmetic, comparison or logical operation. */
    record BinaryNode(ExpressionToken token, ExpressionNode left, ExpressionNode right) implements ExpressionNode {
    }

    /** A LIKE pattern, IN list or inclusive BETWEEN range applied to one operand. */
    record PredicateNode(ExpressionToken token, ExpressionNode operand, boolean negated,
                         List<ExpressionNode> arguments) implements ExpressionNode {
        //  ● Construction
        /** Preserves argument order independently of the parser. */
        public PredicateNode {
            arguments = List.copyOf(arguments);
        }
    }

    /** An IS NULL or IS NOT NULL test, distinct from comparison with NULL. */
    record NullTestNode(ExpressionToken token, ExpressionNode operand, boolean negated) implements ExpressionNode {
    }

    /** A supported function with its arguments in source order. */
    record FunctionNode(ExpressionToken token, ExpressionFunction function,
                        List<ExpressionNode> arguments) implements ExpressionNode {
        //  ● Construction
        /** Keeps the tree independent of the parser's mutable argument list. */
        public FunctionNode {
            arguments = List.copyOf(arguments);
        }
    }
}
