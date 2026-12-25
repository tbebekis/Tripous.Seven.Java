/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javafx.scene.control.TextField;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.AppUser;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.DataRegistry;
import tripous.data.Db;
import tripous.data.DbConnectionInfo;
import tripous.data.DbSchemas;
import tripous.data.IDataModule;
import tripous.data.ModuleDef;
import tripous.data.Schemas;
import tripous.data.SystemDefs;
import tripous.data.SystemSchema;
import tripous.desktop.fx.DataForm;
import tripous.desktop.fx.DataFormAction;
import tripous.desktop.fx.DataFormContext;
import tripous.desktop.fx.DataFormState;
import tripous.desktop.fx.DesktopNote;
import tripous.desktop.fx.DesktopRegistry;
import tripous.desktop.fx.FormDef;
import tripous.desktop.fx.SysAppUsersForm;
import tripous.desktop.fx.SysLanguagesForm;
import tripous.desktop.fx.SystemFormDefs;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies registration and language editor restrictions through the public desktop API. */
class SystemFormDefsTest extends FxTest {
    private final List<FormDef> forms = new ArrayList<>();

    //  ● Fixture
    /** Removes only definitions created by this test. */
    @AfterEach
    void cleanup() {
        for (var form : forms) {
            DesktopRegistry.forms().remove(form);
        }
    }
    /** Checks the fixed form settings independently of the supplied module name. */
    private void checkForm(FormDef form, String name, String group, boolean readOnly, Class<? extends DataForm> type)
            throws Exception {
        forms.add(form);
        assertSame(form, DesktopRegistry.forms().get(name));
        assertEquals(name, form.name());
        assertEquals(group, form.group());
        assertEquals(readOnly, form.isReadOnly());
        assertEquals("CustomModule", form.module());
        // FormDef pluralizes the supplied title key in both desktop implementations.
        assertEquals("Custom titles", form.titleKey());
        assertEquals(UserLevel.Service, form.securityLevel());
        assertEquals(type.getName(), form.className());
        assertEquals(type, onFx(() -> DesktopRegistry.createDataForm(name).getClass()));
    }
    /** Finds the actual text editor created from language metadata. */
    private static TextField editor(DataForm form, String name) {
        return (TextField) form.itemPage().context().topTableUiInfo().fieldList().stream()
                .filter(info -> name.equals(info.fieldName())).findFirst().orElseThrow().control();
    }
    /** Exercises both the local mode and the mode inferred from a supplied source. */
    private void checkLanguages(ModuleDef definition, boolean remote) throws Exception {
        var admin = new UserContext(AppUser.builder().id("Admin").userLevel(UserLevel.Admin).build());
        try (var module = definition.create(admin)) {
            var source = (IDataModule) Proxy.newProxyInstance(IDataModule.class.getClassLoader(),
                    new Class<?>[] { IDataModule.class }, (proxy, method, args) -> method.invoke(module, args));
            var opening = DataFormContext.createWithDataSource("SysLang", remote ? source : module)
                    .setStartAction(DataFormAction.Insert);
            onFx(() -> {
                var before = List.copyOf(Window.getWindows());
                var form = assertInstanceOf(SysLanguagesForm.class, opening.createForm());
                try {
                    form.setup(opening).toCompletableFuture().join();
                    assertEquals(DataFormState.Insert, form.formState());
                    var edtCode = editor(form, "Code");
                    var edtName = editor(form, "Name");
                    assertTrue(edtCode.isEditable());
                    edtCode.setText(remote ? "FR" : "EL");
                    edtName.setText(remote ? "French" : "Greek");
                    form.execute(DataFormAction.Save).toCompletableFuture().join();
                    assertEquals(DataFormState.Edit, form.formState());
                    assertFalse(edtCode.isEditable());
                    assertTrue(edtName.isEditable());
                    form.execute(DataFormAction.List).toCompletableFuture().join();
                    form.execute(DataFormAction.Edit).toCompletableFuture().join();
                    assertEquals(remote ? "FR" : "EL", edtCode.getText());
                    assertFalse(edtCode.isEditable());
                    opening.setForceReadOnly(true);
                    form.updateUi();
                    assertFalse(edtCode.isEditable());
                    assertFalse(edtName.isEditable());
                    opening.setForceReadOnly(false);
                    form.updateUi();
                    assertFalse(edtCode.isEditable());
                    assertTrue(edtName.isEditable());
                    form.execute(DataFormAction.Insert).toCompletableFuture().join();
                    assertEquals(DataFormState.Insert, form.formState());
                    assertTrue(edtCode.isEditable());
                } finally {
                    form.closeForm();
                    for (var window : List.copyOf(Window.getWindows())) {
                        if (window instanceof DesktopNote note && !before.contains(note)) {
                            note.close();
                        }
                    }
                }
                return null;
            });
        }
    }

    //  ● Registration
    /** Verifies the two navigation groups, the read-only forms and the registered classes. */
    @Test
    void registersSystemForms() throws Exception {
        var module = new ModuleDef();
        module.setName("CustomModule");
        module.setTitleKey("Custom title");
        module.setSecurityLevel(UserLevel.Service);
        assertThrows(NullPointerException.class, () -> SystemFormDefs.registerLanguages(null));
        checkForm(SystemFormDefs.registerSysLog(module), "SysLog", "System", true, DataForm.class);
        checkForm(SystemFormDefs.registerAppUsers(module), "SysAppUsers", "System", false, SysAppUsersForm.class);
        checkForm(SystemFormDefs.registerLanguages(module), "SysLang", "System", false, SysLanguagesForm.class);
        checkForm(SystemFormDefs.registerCompany(module), "SysCompany", "System", false, DataForm.class);
        checkForm(SystemFormDefs.registerSysConfig(module), "SysConfig", "Setup", true, DataForm.class);
        checkForm(SystemFormDefs.registerNumberSeries(module), "SysNumberSeries", "Setup", false, DataForm.class);
        assertThrows(IllegalStateException.class, () -> SystemFormDefs.registerLanguages(module));
    }
    /** Uses a private SQLite system schema for both language openings. */
    @Test
    void protectsLanguageCode(@TempDir Path directory) throws Exception {
        var info = new DbConnectionInfo();
        info.setName("Languages" + UUID.randomUUID());
        info.setConnectionString("Database=" + directory.resolve("languages.db"));
        Db.connections().add(info);
        try {
            SystemSchema.register(info.name()).execute();
            var module = SystemDefs.registerLanguagesModule(info.name());
            try {
                forms.add(SystemFormDefs.registerLanguages(module));
                checkLanguages(module, false);
                checkLanguages(module, true);
            } finally {
                DataRegistry.modules().remove(module);
            }
        } finally {
            Schemas.list().remove(Schemas.find("System", info.name()));
            DbSchemas.remove(info.name());
            Db.connections().remove(info.name());
        }
    }
}
