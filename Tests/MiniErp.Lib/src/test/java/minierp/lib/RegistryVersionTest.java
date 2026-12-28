/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.function.IntFunction;
import java.util.function.ToIntFunction;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Checks the Mini ERP descriptor versions and the stored enum codes. */
class RegistryVersionTest {
    //  ● Stored codes
    /** Verifies both directions of the mapping, including rejection of unknown codes. */
    private static <E extends Enum<E>> void checkCodes(E[] members, ToIntFunction<E> code,
                                                       IntFunction<E> resolve, String names) {
        String[] expected = names.split(" ");
        assertEquals(expected.length, members.length);
        for (int i = 0; i < expected.length; i++) {
            var member = resolve.apply(i);
            assertEquals(expected[i], member.name());
            assertEquals(i, code.applyAsInt(member));
        }
        assertThrows(IllegalArgumentException.class, () -> resolve.apply(-1));
        assertThrows(IllegalArgumentException.class, () -> resolve.apply(expected.length));
    }
    /** Preserves the five stored mappings used by the initial descriptors. */
    @Test
    void storedValues() {
        checkCodes(AddressType.values(), AddressType::value, AddressType::fromValue, "None Main Billing Shipping Other");
        checkCodes(ProductAttributeType.values(), ProductAttributeType::value, ProductAttributeType::fromValue,
                "None Text Integer Decimal Option");
        checkCodes(ProductType.values(), ProductType::value, ProductType::fromValue, "None Goods Service RawMaterial");
        checkCodes(ProjectStatus.values(), ProjectStatus::value, ProjectStatus::fromValue,
                "None Draft Active Suspended Completed Cancelled");
        checkCodes(WarehouseType.values(), WarehouseType::value, WarehouseType::fromValue,
                "None Main Store Transit Production Scrap Virtual");
    }

    //  ● Versions
    /** Checks version dispatch through the common registration contract. */
    @Test
    void versionNumbers() {
        RegistryVersion first = new RegistryVersion1();
        RegistryVersion second = new RegistryVersion2();
        assertEquals(-1, new RegistryVersion().versionNumber());
        assertEquals(1, first.versionNumber());
        assertEquals(2, second.versionNumber());
    }
}
