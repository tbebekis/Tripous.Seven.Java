/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import tripous.data.SqlParam;
import tripous.data.SqlParams;

import static org.junit.jupiter.api.Assertions.*;

/** Tests the public SQL input collection. */
class SqlParamsTest {
    //  ● Parameters
    /** Values retain their identity and cannot be removed through either view. */
    @Test
    void exposesLiveReadOnlyView() {
        var params = new SqlParams();
        var view = params.items();
        assertSame(params, params.add("Name", "Maria").add("Notes", null));
        assertEquals(2, params.count());
        assertEquals(new SqlParam("Name", "Maria"), params.get(0));
        assertNull(view.get(1).value());
        var iterator = params.iterator();
        assertSame(view.getFirst(), iterator.next());
        assertThrows(UnsupportedOperationException.class, iterator::remove);
        assertThrows(UnsupportedOperationException.class, view::clear);
        assertFalse(view.toString().contains("Maria"));
    }
    /** Invalid additions leave existing values intact. */
    @Test
    void rejectsBlankAndRepeatedNames() {
        var params = new SqlParams().add("Name", "Maria");
        for (var name : new String[]{null, "", "  ", "name", "NAME"}) {
            assertThrows(IllegalArgumentException.class, () -> params.add(name, "Nikos"));
        }
        assertEquals(1, params.count());
    }
}
