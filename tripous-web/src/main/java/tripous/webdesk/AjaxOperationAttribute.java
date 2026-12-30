/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webdesk;

import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Declares one of the browser operation names handled by a concrete class. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Repeatable(AjaxOperationAttribute.Names.class)
public @interface AjaxOperationAttribute {
    /** Returns the operation name as sent by the browser. */
    String value();

    /** Holds repeated declarations on one operation type. */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @interface Names {
        /** Returns the declared names in source order. */
        AjaxOperationAttribute[] value();
    }
}
