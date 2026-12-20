/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Portable DDL placeholders shared with Tripous for C#. */
public final class SqlTypeTokens {
    //  ● Constants
    /** Constraint only. The column type and nullability are declared separately. */
    public static final String CPRIMARY_KEY = "@PRIMARY_KEY";
    /** Optional identity modifier after an explicit integer type, independent of the key constraint. */
    public static final String CAUTO_INC = "@AUTO_INC";
    public static final String CVARCHAR = "@VARCHAR";
    public static final String CNVARCHAR = "@NVARCHAR";
    public static final String CINT64 = "@INT64";
    public static final String CFLOAT = "@FLOAT";
    public static final String CDECIMAL = "@DECIMAL";
    public static final String CDECIMAL_ = "@DECIMAL_";
    public static final String CDATE = "@DATE";
    public static final String CDATE_TIME = "@DATE_TIME";
    public static final String CBOOL = "@BOOL";
    public static final String CBLOB = "@BLOB";
    public static final String CBLOB_TEXT = "@BLOB_TEXT";
    public static final String CNBLOB_TEXT = "@NBLOB_TEXT";
    public static final String CNOT_NULL = "@NOT_NULL";
    public static final String CNULL = "@NULL";

    //  ● Construction
    /** Prevents instantiation. */
    private SqlTypeTokens() {
    }
}
