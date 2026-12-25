/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import javafx.scene.Scene;
import javafx.scene.control.SplitPane;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import jfx.incubator.scene.control.richtext.CodeArea;
import jfx.incubator.scene.control.richtext.TextPos;
import org.junit.jupiter.api.Test;
import tripous.desktop.fx.HighlightMode;
import tripous.desktop.fx.Highlighters;
import tripous.desktop.fx.SqlConsoleControl;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Checks the actual rendered document rather than a separate copy of the syntax rules. */
class HighlightersTest extends FxTest {
    //  ● Fixture
    /** Reads the foreground of a visible token after JavaFX layout. */
    private static Color color(CodeArea editor, String token) {
        editor.snapshot(null, null);
        return editor.lookupAll("*").stream().filter(Text.class::isInstance).map(Text.class::cast)
                .filter(text -> token.equals(text.getText())).map(text -> (Color) text.getFill())
                .findFirst().orElseThrow(() -> new AssertionError("Missing token " + token));
    }
    /** Runs an inspection in a visible console with a predictable starting palette. */
    private static void inspect(java.util.function.BiConsumer<SqlConsoleControl, CodeArea> check) throws Exception {
        onFx(() -> {
            var previous = Ui.supportedThemes();
            var stage = new Stage();
            try {
                Ui.setSupportedThemes(Ui.standardThemes());
                Ui.applyTheme(Ui.LIGHT_THEME);
                var console = new SqlConsoleControl();
                stage.setScene(new Scene(console, 850, 580));
                stage.show();
                check.accept(console, (CodeArea) ((SplitPane) console.getCenter()).getItems().getFirst());
            } finally {
                stage.close();
                Ui.setSupportedThemes(previous);
                Ui.applyTheme(Ui.DEFAULT_THEME);
            }
            return null;
        });
    }

    //  ● Modes
    /** Covers the shared identifiers, aliases and plain text fallback. */
    @Test
    void extensions() {
        var extensions = "unknown cs JS htm boo atg css hpp java psd1 php pyw SQL vb nuspec md json".split(" ");
        assertEquals(extensions.length, HighlightMode.values().length);
        for (int i = 0; i < extensions.length; i++) {
            var mode = HighlightMode.fromValue(i);
            assertEquals(i, mode.value());
            assertSame(mode, Highlighters.findByExtension(extensions[i]));
            assertSame(mode, Highlighters.findByExtension("." + extensions[i]));
            assertEquals(mode == HighlightMode.SQL || mode == HighlightMode.Markdown, Highlighters.supports(mode));
        }
        assertSame(HighlightMode.None, Highlighters.findByExtension(null));
        assertSame(HighlightMode.XML, Highlighters.findByExtension(".csproj"));
        assertThrows(IllegalArgumentException.class, () -> HighlightMode.fromValue(17));
    }
    /** Changing palettes preserves edits, selection and undo history. */
    @Test
    void themes() throws Exception {
        inspect((console, editor) -> {
            assertSame(HighlightMode.SQL, console.highlightMode());
            String sql = "SeLeCt 'Αθήνα''s', :id, [[Filter]], 12.5 -- WHERE";
            console.showSqlText(sql);
            assertEquals(Color.web("#0050A4"), color(editor, "SeLeCt"));
            assertEquals(Color.web("#A31515"), color(editor, "'Αθήνα''s'"));
            assertEquals(Color.web("#795E26"), color(editor, ":id"));
            assertEquals(Color.web("#7A5C00"), color(editor, "[[Filter]]"));
            assertEquals(Color.web("#098658"), color(editor, "12.5"));
            assertEquals(Color.web("#008000"), color(editor, "-- WHERE"));
            editor.replaceText(editor.getDocumentEnd(), editor.getDocumentEnd(), "!", true);
            editor.select(TextPos.ZERO, TextPos.ofLeading(0, 6));
            var selection = editor.getSelection();
            for (var theme : new String[]{"Dark", "Slate", "Forest", "Coffee", "Light"}) {
                Ui.applyTheme(theme);
                assertEquals(Color.web(theme.equals("Light") ? "#0050A4" : "#8AB4F8"), color(editor, "SeLeCt"), theme);
                assertEquals(selection, editor.getSelection());
                assertEquals(sql + "!", editor.getText());
            }
            editor.undo();
            assertEquals(sql, editor.getText());
            editor.redo();
            assertEquals(sql + "!", editor.getText());
        });
    }
    /** Recalculates the following lines when a block delimiter changes. */
    @Test
    void multilineSql() throws Exception {
        inspect((console, editor) -> {
            console.showSqlText("/* open\nSELECT\n*/ FROM Orders");
            assertEquals(Color.web("#008000"), color(editor, "SELECT"));
            assertEquals(Color.web("#0050A4"), color(editor, "FROM"));
            editor.replaceText(TextPos.ZERO, TextPos.ofLeading(0, 2), "--", true);
            assertEquals(Color.web("#0050A4"), color(editor, "SELECT"));
            editor.undo();
            assertEquals(Color.web("#008000"), color(editor, "SELECT"));
            console.showSqlText("N'open\nWHERE\nend'");
            assertEquals(Color.web("#A31515"), color(editor, "WHERE"));
            assertFalse(editor.undoableProperty().get());
        });
    }
    /** Switching modes immediately recolors the same document. */
    @Test
    void markdown() throws Exception {
        inspect((console, editor) -> {
            console.setHighlightMode(HighlightMode.Markdown);
            String text = "# Title\n> Quote\n- **bold** [link](url) `code`";
            console.showSqlText(text);
            assertEquals(Color.web("#7A3E9D"), color(editor, "# Title"));
            assertEquals(Color.web("#5A6773"), color(editor, "> Quote"));
            assertEquals(Color.web("#333333"), color(editor, "**bold**"));
            assertEquals(Color.web("#005A9E"), color(editor, "[link](url)"));
            assertEquals(Color.web("#A31515"), color(editor, "`code`"));
            for (var mode : new HighlightMode[]{HighlightMode.None, HighlightMode.Java}) {
                console.setHighlightMode(mode);
                assertSame(mode, console.highlightMode());
                assertEquals(Color.web("#182B40"), color(editor, "# Title"));
                assertEquals(text, editor.getText());
            }
        });
    }
}
