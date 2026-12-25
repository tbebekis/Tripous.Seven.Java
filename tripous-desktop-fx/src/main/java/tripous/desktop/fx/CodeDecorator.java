/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javafx.scene.paint.Color;
import jfx.incubator.scene.control.richtext.SyntaxDecorator;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.CodeTextModel;
import jfx.incubator.scene.control.richtext.model.RichParagraph;
import jfx.incubator.scene.control.richtext.model.StyleAttributeMap;

/** Decorates visible paragraphs without changing the source text or SQL execution. */
final class CodeDecorator implements SyntaxDecorator {
    private static final String keywords = "ADD|ALL|ALTER|AND|ANY|AS|ASC|BEGIN|BETWEEN|BY|CASE|CAST|CHECK|COLUMN|COMMIT|"
            + "CONSTRAINT|CREATE|CROSS|DATABASE|DEFAULT|DELETE|DESC|DISTINCT|DROP|ELSE|END|EXCEPT|"
            + "EXEC|EXISTS|FOREIGN|FROM|FULL|GROUP|HAVING|IN|INDEX|INNER|INSERT|INTERSECT|INTO|IS|"
            + "JOIN|KEY|LEFT|LIKE|LIMIT|NOT|NULL|ON|OR|ORDER|OUTER|PRIMARY|PROCEDURE|REFERENCES|"
            + "RIGHT|ROLLBACK|SELECT|SET|TABLE|THEN|TOP|TRAN|TRANSACTION|UNION|UNIQUE|UPDATE|VALUES|"
            + "VIEW|WHEN|WHERE|WITH";
    private static final Pattern sql = Pattern.compile(
            "(--.*)|(/\\*)|(N?')|(\\[\\[[^\\]]+]])|([:@][a-z_][a-z0-9_]*)"
            + "|(\\b(?:" + keywords + ")\\b)|(\\b\\d+(?:\\.\\d+)?\\b)|([<>!=+*/%&|^~.,;()\\[\\]-])",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern markdown = Pattern.compile(
            "(^#{1,6}\\s+.*$)|(!?\\[[^]]+]\\([^)]+\\))|(`[^`]+`)|(^>.*$)"
            + "|((?:\\*\\*|__).+?(?:\\*\\*|__)|(?<!\\S)(?:\\*[^*_]+\\*|_[^*_]+_))"
            + "|(^\\s*(?:(?:[-*+]|\\d+\\.)\\s+|[-*_]{3,}\\s*$))");

    private enum State { Plain, Comment, StringLiteral }

    private final HighlightMode mode;
    private final StyleAttributeMap plain;
    private final StyleAttributeMap[] colors;
    private final List<State> starts = new ArrayList<>(List.of(State.Plain));

    //  ● Formatting
    /** Builds a style for one token category. */
    private static StyleAttributeMap style(String color, boolean bold, boolean italic) {
        return StyleAttributeMap.builder().setTextColor(Color.web(color)).setBold(bold).setItalic(italic).build();
    }
    /** Maps each capturing group to its corresponding style in the SQL pattern. */
    private static StyleAttributeMap[] sqlColors(boolean dark) {
        var comment = style(dark ? "#7FB069" : "#008000", false, true);
        return new StyleAttributeMap[]{comment, comment,
                style(dark ? "#CE9178" : "#A31515", false, false),
                style(dark ? "#D7BA7D" : "#7A5C00", true, false),
                style(dark ? "#DCDCAA" : "#795E26", false, false),
                style(dark ? "#8AB4F8" : "#0050A4", true, false),
                style(dark ? "#B5CEA8" : "#098658", false, false),
                style(dark ? "#C8C8C8" : "#5F6368", false, false)};
    }
    /** Maps the Markdown groups to headings, links, code, quotes, emphasis and list markers. */
    private static StyleAttributeMap[] markdownColors(boolean dark) {
        return new StyleAttributeMap[]{
                style(dark ? "#C586C0" : "#7A3E9D", true, false),
                style(dark ? "#7EA7D8" : "#005A9E", true, false),
                style(dark ? "#CE9178" : "#A31515", false, false),
                style(dark ? "#9DA7B1" : "#5A6773", false, true),
                style(dark ? "#D2D7DE" : "#333333", true, false),
                style(dark ? "#8A929C" : "#6B7280", false, false)};
    }
    /** Finds the matched alternative in a token pattern. */
    private static int group(Matcher match) {
        int index = 1;
        while (match.start(index) < 0) {
            index++;
        }
        return index;
    }
    /** Finds the closing quote, skipping escaped pairs and allowing multiline strings. */
    private static int stringEnd(String text, int start) {
        int index = text.indexOf('\'', start);
        while (index >= 0 && text.startsWith("''", index)) {
            index = text.indexOf('\'', index + 2);
        }
        return index;
    }
    /** Scans a paragraph for display or just for the state at the following line. */
    private State scan(String text, State state, RichParagraph.Builder output) {
        var match = (mode == HighlightMode.SQL ? sql : markdown).matcher(text);
        int offset = 0;
        while (offset < text.length()) {
            int start = offset;
            int end;
            int token;
            if (state == State.Plain) {
                if (!match.find(offset)) {
                    break;
                }
                start = match.start();
                end = match.end();
                token = group(match);
                if (mode == HighlightMode.SQL) {
                    if (token == 2) {
                        state = State.Comment;
                    } else if (token == 3) {
                        state = State.StringLiteral;
                    }
                }
            } else {
                token = state == State.Comment ? 2 : 3;
                end = offset;
            }
            if (state != State.Plain) {
                boolean comment = state == State.Comment;
                int close = comment ? text.indexOf("*/", end) : stringEnd(text, end);
                end = close < 0 ? text.length() : close + (comment ? 2 : 1);
                if (close >= 0) {
                    state = State.Plain;
                }
            }
            if (output != null) {
                if (start > offset) {
                    output.addSegment(text.substring(offset, start), plain);
                }
                output.addSegment(text.substring(start, end), colors[token - 1]);
            }
            offset = end;
        }
        if (output != null && offset < text.length()) {
            output.addSegment(text.substring(offset), plain);
        }
        return state;
    }

    //  ● Construction
    /** Selects contrasting colors for the current foreground. */
    CodeDecorator(HighlightMode mode, Color foreground) {
        this.mode = mode;
        plain = StyleAttributeMap.builder().setTextColor(foreground).build();
        boolean dark = foreground.getBrightness() > 0.6;
        colors = switch (mode) {
            case SQL -> sqlColors(dark);
            case Markdown -> markdownColors(dark);
            default -> new StyleAttributeMap[0];
        };
    }

    //  ● SyntaxDecorator
    /** Invalidates cached SQL line starts after the first changed paragraph. */
    @Override
    public void handleChange(CodeTextModel model, TextPos start, TextPos end, int top, int added, int bottom) {
        if (start.index() + 1 < starts.size()) {
            starts.subList(start.index() + 1, starts.size()).clear();
        }
    }
    /** Computes multiline state lazily when scrolling to a previously unseen paragraph. */
    @Override
    public RichParagraph createRichParagraph(CodeTextModel model, int index) {
        var text = model.getPlainText(index);
        var output = RichParagraph.builder();
        if (!Highlighters.supports(mode)) {
            return output.addSegment(text, plain).build();
        }
        if (mode == HighlightMode.SQL) {
            while (starts.size() <= index) {
                starts.add(scan(model.getPlainText(starts.size() - 1), starts.getLast(), null));
            }
            var next = scan(text, starts.get(index), output);
            if (starts.size() == index + 1) {
                starts.add(next);
            }
        } else {
            scan(text, State.Plain, output);
        }
        return output.build();
    }
}
