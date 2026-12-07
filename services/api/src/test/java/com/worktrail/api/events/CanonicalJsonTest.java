package com.worktrail.api.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CanonicalJsonTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void sortsObjectKeysAndRemovesWhitespace() throws Exception {
        assertEquals(
                "{\"a\":1,\"b\":{\"c\":true,\"d\":[1,2,\"x\"]}}",
                CanonicalJson.canonicalize(mapper.readTree("{\"b\":{\"d\":[1,2,\"x\"],\"c\":true},\"a\":1}")));
    }

    @Test
    void escapesStrings() throws Exception {
        assertEquals(
                "{\"x\":\"a\\\"b\\\\c\\nd\\te\"}",
                CanonicalJson.canonicalize(mapper.readTree("{\"x\":\"a\\\"b\\\\c\\nd\\te\"}")));
    }

    @Test
    void keepsUnicodeAsUtf8Characters() throws Exception {
        assertEquals("{\"x\":\"留痕\"}", CanonicalJson.canonicalize(mapper.readTree("{\"x\":\"留痕\"}")));
    }

    @Test
    void rejectsFloatingPointNumbers() throws Exception {
        assertThrows(IllegalArgumentException.class,
                () -> CanonicalJson.canonicalize(mapper.readTree("{\"x\":1.5}")));
        assertThrows(IllegalArgumentException.class,
                () -> CanonicalJson.canonicalize(mapper.readTree("{\"x\":1.0}")));
    }

    @Test
    void rejectsUnsafeIntegers() throws Exception {
        assertThrows(IllegalArgumentException.class,
                () -> CanonicalJson.canonicalize(mapper.readTree("{\"x\":9007199254740992}")));
        assertEquals("{\"x\":9007199254740991}",
                CanonicalJson.canonicalize(mapper.readTree("{\"x\":9007199254740991}")));
    }

    @Test
    void handlesNullAndBooleans() throws Exception {
        assertEquals("{\"a\":null,\"b\":false,\"c\":true}",
                CanonicalJson.canonicalize(mapper.readTree("{\"c\":true,\"b\":false,\"a\":null}")));
    }
}
