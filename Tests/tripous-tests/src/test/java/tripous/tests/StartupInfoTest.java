/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.Json;
import tripous.StartupInfo;
import tripous.StartupStep;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the startup decision and the contract shared with C# hosts. */
class StartupInfoTest {
    //  ● Resolution
    /** Connection setup takes precedence even for an authenticated client. */
    @Test
    void connectionSetupFirst() {
        for (Boolean users : new Boolean[]{null, false, true}) {
            for (boolean signedIn : new boolean[]{false, true}) {
                var info = StartupInfo.resolve(true, users, signedIn);
                assertEquals(StartupStep.RequiresConnectionSetup, info.step());
                assertFalse(info.canSetUpDatabase());
                assertFalse(info.canCreateFirstAccount());
                assertNull(info.defaultDatabasePath());
                assertNull(info.supportedCultures());
            }
        }
    }
    /** The account state must be known and nonempty before sign-in matters. */
    @Test
    void accountsBeforeSignIn() {
        for (boolean signedIn : new boolean[]{false, true}) {
            assertEquals(StartupStep.PreparingDatabase, StartupInfo.resolve(false, null, signedIn).step());
            var first = StartupInfo.resolve(false, false, signedIn);
            assertEquals(StartupStep.RequiresFirstRun, first.step());
            assertFalse(first.canCreateFirstAccount());
        }
        assertEquals(StartupStep.RequiresLogin, StartupInfo.resolve(false, true, false).step());
        assertEquals(StartupStep.Ready, StartupInfo.resolve(false, true, true).step());
    }

    //  ● Value semantics
    /** Mutations through input and output arrays cannot change language order or equality. */
    @Test
    void copiesCultures() {
        String[] codes = {"el-GR", "en-US"};
        var info = StartupInfo.resolve(false, true, false, codes);
        var copy = new StartupInfo(info.step(), info.supportedCultures());
        codes[0] = "fr-FR";
        info.supportedCultures()[1] = "de-DE";
        assertArrayEquals(new String[]{"el-GR", "en-US"}, info.supportedCultures());
        assertEquals(copy, info);
        assertEquals(copy.hashCode(), info.hashCode());
        assertNotEquals(info, info.withSupportedCultures(new String[]{"en-US", "el-GR"}));
        assertNull(info.withSupportedCultures(null).supportedCultures());
    }
    /** Each host can tailor setup details independently of the resolved instance. */
    @Test
    void hostCopies() {
        var original = new StartupInfo(StartupStep.RequiresConnectionSetup);
        var setup = original.withCanSetUpDatabase(true).withDefaultDatabasePath("/data/demo.db");
        assertFalse(original.canSetUpDatabase());
        assertNull(original.defaultDatabasePath());
        assertEquals(new StartupInfo(original.step(), null, false, true, "/data/demo.db"), setup);
        var first = setup.withCanSetUpDatabase(false).withDefaultDatabasePath(null)
                .withStep(StartupStep.RequiresFirstRun).withCanCreateFirstAccount(true);
        assertEquals(new StartupInfo(StartupStep.RequiresFirstRun, null, true, false, null), first);
        assertTrue(setup.canSetUpDatabase());
    }

    //  ● JSON
    /** Reads the twelve resolution combinations and three host examples generated with Tripous.Seven. */
    @Test
    void matchesCSharp() throws IOException {
        String text;
        try (var stream = getClass().getResourceAsStream("/csharp/startup-info.json")) {
            assertNotNull(stream);
            text = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        var expected = new ArrayList<StartupInfo>();
        for (boolean setup : new boolean[]{false, true}) {
            for (Boolean users : new Boolean[]{null, false, true}) {
                for (boolean signedIn : new boolean[]{false, true}) {
                    expected.add(StartupInfo.resolve(setup, users, signedIn, new String[]{"el-GR", "en-US"}));
                }
            }
        }
        expected.add(new StartupInfo(StartupStep.RequiresConnectionSetup, null, false, true, "/data/demo.db"));
        expected.add(new StartupInfo(StartupStep.RequiresFirstRun).withCanCreateFirstAccount(true));
        expected.add(new StartupInfo(StartupStep.Ready, new String[0]));
        assertArrayEquals(expected.toArray(StartupInfo[]::new), Json.deserialize(text, StartupInfo[].class));
        assertEquals(Json.deserialize(text, List.class), Json.deserialize(Json.serialize(expected), List.class));
    }
    /** A missing step uses the zero code while an explicit null is invalid. */
    @Test
    void omittedAndInvalidValues() {
        assertEquals(new StartupInfo(StartupStep.RequiresConnectionSetup), Json.deserialize("{}", StartupInfo.class));
        assertEquals(new StartupInfo(StartupStep.Ready), Json.deserialize("{\"Step\":\"Ready\"}", StartupInfo.class));
        for (String text : List.of("{\"Step\":null}", "{\"Step\":5}", "{\"Step\":\"Missing\"}",
                "{\"CanSetUpDatabase\":null}", "{\"CanCreateFirstAccount\":1}")) {
            assertThrows(RuntimeException.class, () -> Json.deserialize(text, StartupInfo.class), text);
        }
    }
    /** Verifies each C# code independently of Java declaration positions. */
    @Test
    void stableStepCodes() {
        var steps = List.of(StartupStep.RequiresConnectionSetup, StartupStep.PreparingDatabase,
                StartupStep.RequiresFirstRun, StartupStep.RequiresLogin, StartupStep.Ready);
        for (int code = 0; code < steps.size(); code++) {
            var step = steps.get(code);
            assertEquals(code, step.value());
            assertEquals(step, Json.deserialize("{\"Step\":" + code + "}", StartupInfo.class).step());
            assertEquals(step, Json.deserialize("{\"Step\":\"" + code + "\"}", StartupInfo.class).step());
            assertEquals("\"" + step.name() + "\"", Json.serialize(step));
        }
    }
}
