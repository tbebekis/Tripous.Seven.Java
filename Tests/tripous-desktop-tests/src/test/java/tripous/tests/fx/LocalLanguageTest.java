/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.nio.file.Path;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Locale;
import java.util.UUID;

import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.text.TextAlignment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.Sys;
import tripous.Texts;
import tripous.data.Config;
import tripous.data.ConfigScope;
import tripous.data.ConfigValueKind;
import tripous.data.DataFieldType;
import tripous.data.DataRegistry;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.Schemas;
import tripous.data.SqlStore;
import tripous.data.SysStrResLocalizer;
import tripous.data.SystemSchema;
import tripous.desktop.fx.LogBox;
import tripous.desktop.fx.TripousFxExtensions;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies desktop input helpers and the separation of display and formatting locales. */
class LocalLanguageTest extends FxTest {
    //  ● Controls
    /** Preserves zero and uses the caller's fallback for all failed conversions. */
    @Test
    void parsesIntegers() throws Exception {
        onFx(() -> {
            var edt = new TextField(" -42 ");
            assertEquals(-42, TripousFxExtensions.asInt(edt, 8));
            edt.setText("0");
            assertEquals(0, TripousFxExtensions.asInt(edt, 8));
            for (String invalid : new String[] {" ", "abc", "2147483648", "1.5"}) {
                edt.setText(invalid);
                assertEquals(8, TripousFxExtensions.asInt(edt, 8));
                assertEquals(0, TripousFxExtensions.asInt(edt));
            }
            assertEquals(8, TripousFxExtensions.asInt(null, 8));
            return null;
        });
    }
    /** Pasted nonbreaking spaces are ignored at the edges of values and individual lines. */
    @Test
    void trimsPastedValues() throws Exception {
        onFx(() -> {
            var edtNumber = new TextField("\u00A0123\u202F");
            assertEquals(123, TripousFxExtensions.asInt(edtNumber, -1));
            var edtLines = new TextArea("A\u00A0B\u2007\n\u00A0\n\u202FC");
            assertArrayEquals(new String[] {"A\u00A0B", "C"}, TripousFxExtensions.getTextAsLines(edtLines));
            var cbo = new ComboBox<String>();
            cbo.setValue("\u2007One\u00A0");
            assertEquals("One", TripousFxExtensions.getText(cbo));
            cbo.setEditable(true);
            cbo.getEditor().setText("\u202FTwo\u2007");
            assertEquals("Two", TripousFxExtensions.getText(cbo));
            return null;
        });
    }
    /** Reads current editor text, nonempty lines and determinate check values. */
    @Test
    void readsControls() throws Exception {
        onFx(() -> {
            var edt = new TextArea(" first \r\n   \n second  ");
            assertArrayEquals(new String[] {"first", "second"}, TripousFxExtensions.getTextAsLines(edt));
            var cbo = new ComboBox<String>();
            cbo.setValue(" old ");
            assertEquals("old", TripousFxExtensions.getText(cbo));
            cbo.setEditable(true);
            cbo.getEditor().setText(" pending ");
            assertEquals("pending", TripousFxExtensions.getText(cbo));
            var ch = new CheckBox();
            ch.setSelected(true);
            assertTrue(TripousFxExtensions.getValue(ch));
            ch.setIndeterminate(true);
            assertFalse(TripousFxExtensions.getValue(ch));
            assertFalse(TripousFxExtensions.getValue(null));
            return null;
        });
    }
    /** Checks both logical and Java types. */
    @Test
    void alignsTypes() {
        assertEquals(TextAlignment.CENTER, TripousFxExtensions.getTextAlignment(LocalDate.class));
        assertEquals(TextAlignment.CENTER, TripousFxExtensions.getTextAlignment(boolean.class));
        assertEquals(TextAlignment.CENTER, TripousFxExtensions.getTextAlignment(DataFieldType.Decimal));
        assertEquals(TextAlignment.LEFT, TripousFxExtensions.getTextAlignment(String.class));
    }

    //  ● Localization
    /** Verifies the default UI callback against a live log box. */
    @Test
    void logsUiMessages() throws Exception {
        var edtLog = onFx(() -> {
            Ui.settings();
            var edt = new TextArea();
            LogBox.initialize(edt);
            return edt;
        });
        try {
            Sys.uiLog("Language diagnostic");
            assertTrue(onFx(edtLog::getText).contains("Language diagnostic"));
        } finally {
            onFx(() -> {
                LogBox.shutdown();
                return null;
            });
        }
    }
    /** Persists a culture, reloads it and changes translations independently of US number formatting. */
    @Test
    void loadsLanguageAndAppliesChanges(@TempDir Path folder) throws Exception {
        Ui.settings();
        var display = Locale.getDefault(Locale.Category.DISPLAY);
        var format = Locale.getDefault(Locale.Category.FORMAT);
        var previousLog = Sys.uiLogProc();
        var previousTexts = Texts.current();
        var messages = new ArrayList<String>();
        var connection = new DbConnectionInfo();
        String name = "Language." + UUID.randomUUID();
        String previous = DbConfig.defaultConnectionName();
        connection.setName(name);
        connection.setConnectionString("Database=" + folder.resolve("language.db") + ";foreign_keys=true");
        Db.connections().add(connection);
        DbConfig.setDefaultConnectionName(name);
        try {
            SystemSchema.register(name).execute();
            var store = new SqlStore(connection);
            store.execSql("INSERT INTO " + DbConfig.sysLangTableName()
                    + " (Id, Code, Name, CultureName, IsDefault, IsActive) VALUES "
                    + "('en','en','English','en-US',1,1),('el','el','Greek','el-GR',0,1)");
            store.execSql("INSERT INTO " + DbConfig.sysStrResTableName()
                    + " (Id, LanguageId, ResKey, ResValue) VALUES "
                    + "('a','en','Greeting','Hello'),('b','el','Greeting','Χαίρετε')");
            Texts.setCurrent(new SysStrResLocalizer(store));
            Sys.setUiLogProc(messages::add);
            Locale.setDefault(Locale.Category.FORMAT, Locale.US);
            Locale.setDefault(Locale.Category.DISPLAY, Locale.US);
            Ui.initializeLocalLanguage();
            var definition = DataRegistry.configProperties().get(Ui.LANGUAGE);
            assertEquals(EnumSet.of(ConfigScope.System), definition.scopes());
            assertEquals("Appearance", definition.groupName());
            assertEquals(ConfigValueKind.String, definition.kind());
            assertEquals("Hello", Texts.L("Greeting"));
            Config.setApplicationValue(Ui.LANGUAGE, "el-GR");
            assertEquals("Χαίρετε", Texts.L("Greeting"));
            assertEquals("1,234.5", NumberFormat.getInstance().format(1234.5));
            DataRegistry.configProperties().remove(definition);
            Locale.setDefault(Locale.Category.DISPLAY, Locale.US);
            Ui.initializeLocalLanguage();
            assertEquals("Χαίρετε", Texts.L("Greeting"));
            Config.setApplicationValue(Ui.LANGUAGE, "bad_tag");
            assertTrue(messages.getLast().contains("bad_tag"));
            assertEquals("Χαίρετε", Texts.L("Greeting"));
            Config.setApplicationValue(Ui.LANGUAGE, "");
            assertEquals(display, Locale.getDefault(Locale.Category.DISPLAY));
            assertEquals(Locale.US, Locale.getDefault(Locale.Category.FORMAT));
        } finally {
            Locale.setDefault(Locale.Category.DISPLAY, display);
            Locale.setDefault(Locale.Category.FORMAT, format);
            Sys.setUiLogProc(previousLog);
            Texts.setCurrent(previousTexts);
            var definition = DataRegistry.configProperties().find(Ui.LANGUAGE);
            if (definition != null) {
                DataRegistry.configProperties().remove(definition);
            }
            Schemas.list().remove(Schemas.find("System", name));
            DbConfig.setDefaultConnectionName(previous);
            Db.connections().remove(name);
        }
    }
}
