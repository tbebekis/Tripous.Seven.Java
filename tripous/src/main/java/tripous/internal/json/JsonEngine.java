/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.internal.json;

import com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility;
import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.type.LogicalType;
import tripous.JsonOptions;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Internal mapper with an immutable configuration for concurrent use. */
public final class JsonEngine {
    private final JsonOptions options;
    private final JsonMapper mapper;
    private final TripousNames names;

    //  ● Input
    /** Accepts a leading UTF-8 byte order mark from C# configuration files. */
    private static String text(String input) {
        return input.startsWith("\uFEFF") ? input.substring(1) : input;
    }

    //  ● Construction
    /** Builds a mapper using only the supplied option snapshot. */
    public JsonEngine(JsonOptions source) {
        options = new JsonOptions(source);
        names = new TripousNames(options);
        var builder = JsonMapper.builder()
                .changeDefaultVisibility(v -> v.with(Visibility.NONE))
                .disable(MapperFeature.INFER_PROPERTY_MUTATORS)
                .enable(MapperFeature.USE_GETTERS_AS_SETTERS, MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)
                .enable(EnumFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                .disable(EnumFeature.WRITE_ENUMS_USING_TO_STRING, EnumFeature.READ_ENUMS_USING_TO_STRING)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .withCoercionConfig(LogicalType.Boolean, c -> c
                        .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                        .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                        .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                        .setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail))
                .configure(MapperFeature.ACCEPT_CASE_INSENSITIVE_PROPERTIES, options.caseInsensitiveProperties())
                .configure(JsonReadFeature.ALLOW_JAVA_COMMENTS, options.allowComments())
                .configure(JsonReadFeature.ALLOW_TRAILING_COMMA, options.allowTrailingCommas())
                .configure(SerializationFeature.INDENT_OUTPUT, options.formatted())
                .annotationIntrospector(names);
        if (options.ignoreNullValues()) {
            builder.changeDefaultPropertyInclusion(v -> v.withValueInclusion(JsonInclude.Include.NON_NULL));
        }
        if (!options.allowReadingNumbersFromStrings()) {
            for (var type : new LogicalType[] { LogicalType.Integer, LogicalType.Float }) {
                builder.withCoercionConfig(type, c -> c.setCoercion(CoercionInputShape.String, CoercionAction.Fail));
            }
        }
        var module = new SimpleModule();
        module.setSerializerModifier(new TitleKeyModifier());
        module.setValueInstantiators(new DefListInstantiators());
        if (options.decimals() > 0) {
            var writer = new DecimalWriter(options.decimals());
            module.addSerializer(BigDecimal.class, writer);
            module.addSerializer(Double.class, writer);
            module.addSerializer(double.class, writer);
        }
        builder.addModule(module);
        mapper = builder.build();
    }

    //  ● Operations
    /** Recognizes failures reported by the configured JSON library. */
    public static boolean isJsonException(Throwable failure) {
        return failure instanceof JacksonException;
    }
    /** Copies options without exposing mapper configuration. */
    public JsonOptions options() {
        return new JsonOptions(options);
    }
    /** Writes a JSON document. */
    public String serialize(Object value) {
        return mapper.writeValueAsString(value);
    }
    /** Creates a new root, retaining constructor defaults for absent properties. */
    public <T> T deserialize(String input, Class<T> type) {
        return mapper.readValue(text(input), type);
    }
    /** Prepares updates before modifying the supplied instance. */
    public void populate(Object target, String input) {
        new JsonPopulator(mapper, names, options.caseInsensitiveProperties()).apply(target, mapper.readTree(text(input)));
    }

    /** Implements the C# fixed-point output convention. */
    private static final class DecimalWriter extends ValueSerializer<Number> {
        private final int decimals;

        //  ● Construction
        /** Stores the requested scale. */
        private DecimalWriter(int decimals) {
            this.decimals = decimals;
        }

        //  ● Serialization
        /** Uses decimal rounding for BigDecimal and the exact binary value for double. */
        @Override
        public void serialize(Number value, JsonGenerator output, SerializationContext context) {
            BigDecimal rounded = value instanceof BigDecimal decimal
                    ? decimal.setScale(decimals, RoundingMode.HALF_UP)
                    : new BigDecimal(value.doubleValue()).setScale(decimals, RoundingMode.HALF_EVEN);
            output.writeNumber(rounded.toPlainString());
        }
    }
}
