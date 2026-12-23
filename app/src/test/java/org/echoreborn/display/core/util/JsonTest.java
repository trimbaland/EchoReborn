package org.echoreborn.display.core.util;

import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class JsonTest {

    @Test public void parsesNestedStructures() {
        Object v = Json.parse("{\"a\":[1,2.5,\"x\",true,false,null],\"b\":{\"c\":\"d\"},\"e\":-3e2}");
        Map<String, Object> m = Json.obj(v);
        List<Object> a = Json.arr(m.get("a"));
        assertEquals(1L, a.get(0));
        assertEquals(2.5, (Double) a.get(1), 1e-9);
        assertEquals("x", a.get(2));
        assertEquals(Boolean.TRUE, a.get(3));
        assertNull(a.get(5));
        assertEquals("d", Json.path(v, "b", "c"));
        assertEquals(-300.0, ((Number) m.get("e")).doubleValue(), 1e-9);
        assertNull(Json.path(v, "b", "missing", "x"));
    }

    @Test public void escapesAndUnicodeRoundTrip() {
        String s = "Plátanos \"y\" ñ\n\ttab \\ €";
        String json = Json.write(Json.o("t", s, "n", 12, "d", 1.5, "l", Json.a("a", 2)));
        assertEquals(s, Json.path(Json.parse(json), "t"));
        assertEquals("{\"t\":\"x\\u0001\"}", Json.write(Json.o("t", "x\u0001")));
        assertEquals("é", Json.parse("\"\\u00e9\""));
    }

    @Test public void writesOrderedObjects() {
        assertEquals("{\"z\":1,\"a\":[true,null]}", Json.write(Json.o("z", 1, "a", Json.a(true, null))));
    }

    @Test(expected = IllegalArgumentException.class) public void rejectsGarbage() {
        Json.parse("{\"a\":1,}x");
    }

    @Test public void absurdNestingIsRefusedNotFatal() {
        StringBuilder deep = new StringBuilder(); for (int i = 0; i < 200_000; i++) deep.append('[');
        try { Json.parse(deep.toString()); org.junit.Assert.fail(); } catch (IllegalArgumentException expected) { /* refused */ }
        Json.parse("[[[[{\"a\":[[1]]}]]]]");
        StringBuilder wide = new StringBuilder("["); for (int i = 0; i < 500; i++) wide.append("[],"); Json.parse(wide.append("[]]").toString());
    }
}
