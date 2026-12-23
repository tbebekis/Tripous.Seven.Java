/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.Passwords;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies generated character sets and validation rules without reporting generated values. */
class PasswordsTest {
    //  ● Test helpers
    /** Collects the categories present and rejects any character outside the generation alphabet. */
    private static int categories(String text) {
        int mask = 0;
        for (char ch : text.toCharArray()) {
            if (ch >= 'A' && ch <= 'Z') {
                mask |= 1;
            } else if (ch >= 'a' && ch <= 'z') {
                mask |= 2;
            } else if (ch >= '0' && ch <= '9') {
                mask |= 4;
            } else if (Passwords.SPECIAL_CHARS.indexOf(ch) >= 0) {
                mask |= 8;
            } else {
                fail("Unexpected character category");
            }
        }
        return mask;
    }

    //  ● Generation
    /** The default generator always satisfies the default validator. */
    @Test
    void defaultsAgree() {
        for (int i = 0; i < 64; i++) {
            String generated = Passwords.generatePassword();
            assertEquals(12, generated.length());
            assertEquals(15, categories(generated));
            assertTrue(Passwords.isValid(generated));
        }
    }
    /** Every enabled category appears and disabled categories never appear. */
    @Test
    void allCategorySelections() {
        for (int mask = 1; mask <= 15; mask++) {
            boolean upper = (mask & 1) != 0;
            boolean lower = (mask & 2) != 0;
            boolean digit = (mask & 4) != 0;
            boolean special = (mask & 8) != 0;
            for (int length : new int[]{-1, 0, 1, 3, 8, 12, 24}) {
                String text = Passwords.generatePassword(length, upper, lower, digit, special);
                assertEquals(Math.max(length, Integer.bitCount(mask)), text.length());
                assertEquals(mask, categories(text));
                if (length >= 8) {
                    assertTrue(Passwords.isValid(text, length, length, lower, upper, digit, special));
                }
            }
        }
        assertThrows(IllegalArgumentException.class, () ->
                Passwords.generatePassword(12, false, false, false, false));
    }
    /** Trailing generation options default to true, including special characters. */
    @Test
    void generationOverloads() {
        assertEquals(15, categories(Passwords.generatePassword(8)));
        assertEquals(14, categories(Passwords.generatePassword(8, false)));
        assertEquals(12, categories(Passwords.generatePassword(8, false, false)));
        assertEquals(8, categories(Passwords.generatePassword(8, false, false, false)));
        String text = Passwords.generatePassword(12, true, true, true, false);
        assertFalse(Passwords.isValid(text));
        assertTrue(Passwords.isValid(text, 8, 12, true, true, true, false));
    }

    //  ● Validation
    /** Normalizes both bounds before checking for reversed limits. */
    @Test
    void lengthLimits() {
        assertFalse(Passwords.isValid("Ab1!x", 0, 0));
        assertTrue(Passwords.isValid("Ab1!xy", 0, 0));
        assertTrue(Passwords.isValid("Ab1!xyzz", 0, 0));
        assertFalse(Passwords.isValid("Ab1!xyzzy", 0, 0));
        assertFalse(Passwords.isValid("Ab1!xyz", 15, 9));
        assertTrue(Passwords.isValid("Ab1!xyzz", 15, 9));
        assertTrue(Passwords.isValid("Ab1!abcdefgh", 15, 9));
        assertFalse(Passwords.isValid("Ab1!abcdefghi", 15, 9));
        assertFalse(Passwords.isValid("Ab1!xyzz", 9));
    }
    /** Validation switches relax requirements without excluding extra characters. */
    @Test
    void validationOverloads() {
        assertFalse(Passwords.isValid("ABCDEFG1!"));
        assertTrue(Passwords.isValid("ABCDEFG1!", 8, 12, false));
        assertFalse(Passwords.isValid("abcdefg1!", 8, 12, false));
        assertTrue(Passwords.isValid("abcdefg1!", 8, 12, true, false));
        assertTrue(Passwords.isValid("Abcdefg!", 8, 12, true, true, false));
        assertTrue(Passwords.isValid("Abcdef1!", 8, 12, false, false, false, false));
        assertFalse(Passwords.isValid(null));
    }
    /** Only the shared special character set satisfies the special character requirement. */
    @Test
    void specialCharacters() {
        assertEquals("!@#$%^*()-_=+[]{}|?", Passwords.SPECIAL_CHARS);
        for (char ch : Passwords.SPECIAL_CHARS.toCharArray()) {
            assertTrue(Passwords.isValid("Abcdef1" + ch));
        }
        assertFalse(Passwords.isValid("Abcdef1&"));
        assertFalse(Passwords.isValid("Abcdef1<"));
    }
    /** Checks Unicode letters, decimal digits and whitespace under .NET character semantics. */
    @Test
    void unicodeAndWhitespace() {
        assertTrue(Passwords.isValid("Αβγδεζ١!"));
        assertFalse(Passwords.isValid("ABCDEF1!ª"));
        assertFalse(Passwords.isValid("        ", 8, 12, false, false, false, false));
        assertFalse(Passwords.isValid("\u00a0\u0085\t\r\n   ", 8, 12, false, false, false, false));
        assertTrue(Passwords.isValid(" Abcde1!"));
    }
}
