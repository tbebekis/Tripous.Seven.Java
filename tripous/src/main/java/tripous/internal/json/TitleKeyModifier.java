/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.internal.json;

import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.BeanDescription;
import tools.jackson.databind.SerializationConfig;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ser.BeanPropertyWriter;
import tools.jackson.databind.ser.ValueSerializerModifier;
import tripous.BaseDef;
import tripous.internal.ExplicitTitleKeys;

import java.util.List;

/** Preserves ordinary descriptor output outside packets that require explicit title keys. */
final class TitleKeyModifier extends ValueSerializerModifier {
    //  ● Serialization
    /** Retains the configured property name, casing and inclusion rules of the original writer. */
    @Override
    public List<BeanPropertyWriter> changeProperties(SerializationConfig config, BeanDescription.Supplier description,
                                                     List<BeanPropertyWriter> properties) {
        var rule = description.getBeanClass().getAnnotation(ExplicitTitleKeys.class);
        if (rule != null && BaseDef.class.isAssignableFrom(description.getBeanClass())) {
            properties.replaceAll(property -> property.getMember().getName().equals("titleKey")
                    ? new TitleKeyWriter(property, rule.value()) : property);
        }
        return properties;
    }

    /** Applies the packet rule without changing the source descriptor. */
    private static final class TitleKeyWriter extends BeanPropertyWriter {
        private final Class<?> packetType;

        //  ● Construction
        /** Copies the original writer's configuration. */
        TitleKeyWriter(BeanPropertyWriter source, Class<?> packetType) {
            super(source);
            this.packetType = packetType;
        }

        //  ● Serialization
        /** Omits a fallback key even when the caller includes null properties. */
        @Override
        public void serializeAsProperty(Object bean, JsonGenerator generator, SerializationContext context) throws Exception {
            if (((BaseDef) bean).isTitleKeyEmpty()) {
                for (var parent = generator.streamWriteContext().getParent(); parent != null; parent = parent.getParent()) {
                    if (packetType.isInstance(parent.currentValue())) {
                        return;
                    }
                }
            }
            super.serializeAsProperty(bean, generator, context);
        }
    }
}
