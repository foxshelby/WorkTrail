package com.worktrail.api.events;

import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Deterministic JSON serializer for hash input.
 *
 * <p>Object keys are sorted lexicographically, whitespace is omitted, strings
 * are JSON-escaped, and numbers must be safe integers. Floating point numbers
 * are rejected because they have no single canonical representation across
 * JavaScript and Java.</p>
 */
public final class CanonicalJson {

    private static final BigInteger MAX_SAFE_INTEGER = BigInteger.valueOf(9_007_199_254_740_991L);
    private static final int MAX_DEPTH = 64;
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private CanonicalJson() {
    }

    public static String canonicalize(JsonNode node) {
        StringBuilder builder = new StringBuilder();
        write(node, builder, 0);
        return builder.toString();
    }

    private static void write(JsonNode node, StringBuilder builder, int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("payload exceeds maximum nesting depth of " + MAX_DEPTH);
        }
        if (node == null || node.isNull()) {
            builder.append("null");
            return;
        }
        if (node.isObject()) {
            List<String> fieldNames = new ArrayList<>();
            node.fieldNames().forEachRemaining(fieldNames::add);
            Collections.sort(fieldNames);
            builder.append('{');
            for (int index = 0; index < fieldNames.size(); index++) {
                if (index > 0) {
                    builder.append(',');
                }
                String fieldName = fieldNames.get(index);
                writeString(fieldName, builder);
                builder.append(':');
                write(node.get(fieldName), builder, depth + 1);
            }
            builder.append('}');
            return;
        }
        if (node.isArray()) {
            builder.append('[');
            for (int index = 0; index < node.size(); index++) {
                if (index > 0) {
                    builder.append(',');
                }
                write(node.get(index), builder, depth + 1);
            }
            builder.append(']');
            return;
        }
        if (node.isTextual()) {
            writeString(node.textValue(), builder);
            return;
        }
        if (node.isBoolean()) {
            builder.append(node.booleanValue());
            return;
        }
        if (node.isIntegralNumber()) {
            writeInteger(node, builder);
            return;
        }
        if (node.isFloatingPointNumber()) {
            throw new IllegalArgumentException(
                    "floating point numbers are not allowed in canonical payloads; use integers or strings");
        }
        throw new IllegalArgumentException("unsupported JSON node type: " + node.getNodeType());
    }

    private static void writeInteger(JsonNode node, StringBuilder builder) {
        if (node.isBigInteger()) {
            BigInteger value = node.bigIntegerValue();
            if (value.abs().compareTo(MAX_SAFE_INTEGER) > 0) {
                throw new IllegalArgumentException("integer exceeds JavaScript safe integer range");
            }
            builder.append(value);
            return;
        }
        long value = node.longValue();
        if (value > MAX_SAFE_INTEGER.longValue() || value < -MAX_SAFE_INTEGER.longValue()) {
            throw new IllegalArgumentException("integer exceeds JavaScript safe integer range");
        }
        builder.append(value);
    }

    private static void writeString(String value, StringBuilder builder) {
        builder.append('"');
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '"' -> builder.append("\\\"");
                case '\\' -> builder.append("\\\\");
                case '\b' -> builder.append("\\b");
                case '\f' -> builder.append("\\f");
                case '\n' -> builder.append("\\n");
                case '\r' -> builder.append("\\r");
                case '\t' -> builder.append("\\t");
                default -> {
                    if (character < 0x20) {
                        builder.append("\\u")
                                .append(HEX[(character >> 12) & 0xF])
                                .append(HEX[(character >> 8) & 0xF])
                                .append(HEX[(character >> 4) & 0xF])
                                .append(HEX[character & 0xF]);
                    } else {
                        builder.append(character);
                    }
                }
            }
        }
        builder.append('"');
    }
}
