/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.internal.json;

import tools.jackson.databind.BeanDescription;
import tools.jackson.databind.DeserializationConfig;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.ValueInstantiator;
import tools.jackson.databind.module.SimpleValueInstantiators;
import tripous.DefList;
import tripous.IDef;

/** Supplies the declared element class when Jackson creates a generic descriptor list. */
final class DefListInstantiators extends SimpleValueInstantiators {
    //  ● Construction
    /** Leaves specialized list constructors and unrelated collections to Jackson. */
    @Override
    public ValueInstantiator findValueInstantiator(DeserializationConfig config, BeanDescription.Supplier description) {
        if (description.getBeanClass() != DefList.class) {
            return null;
        }
        var type = description.getType().getContentType().getRawClass().asSubclass(IDef.class);
        return new ValueInstantiator.Base(DefList.class) {
            /** Allows an empty JSON array to create a typed list. */
            @Override
            public boolean canCreateUsingDefault() {
                return true;
            }
            /** Constructs the list before reading its first element. */
            @Override
            public Object createUsingDefault(DeserializationContext context) {
                return new DefList<>(type);
            }
        };
    }
}
