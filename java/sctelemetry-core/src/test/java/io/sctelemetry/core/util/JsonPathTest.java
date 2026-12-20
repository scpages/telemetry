package io.sctelemetry.core.util;

import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JsonPathTest {

    private static final String NOT_FOUND = "-";

    @Test
    void simpleKey() {
        var obj = JsonParser.parseString("{\"speed\": 123}");
        assertEquals(123, JsonPath.getByPath(obj, "speed").getAsInt());
    }

    @Test
    void nestedPath() {
        var obj = JsonParser.parseString("{\"telemetry\":{\"actor\":{\"state\":\"flying\"}}}");
        assertEquals("flying", JsonPath.getByPath(obj, "telemetry.actor.state").getAsString());
    }

    @Test
    void arrayIndexAccess() {
        var obj = JsonParser.parseString("{\"items\":[10,20,30]}");
        assertEquals(20, JsonPath.getByPath(obj, "items.1").getAsInt());
    }

    @Test
    void arrayIndexOutOfBounds() {
        var obj = JsonParser.parseString("{\"items\":[10,20]}");
        assertTrue(JsonPath.getByPath(obj, "items.5").isJsonNull());
    }

    @Test
    void missingKey() {
        var obj = JsonParser.parseString("{\"a\":1}");
        assertEquals(NOT_FOUND, JsonPath.getByPath(obj, "b").getAsString());
    }

    @Test
    void missingIntermediateKey() {
        var obj = JsonParser.parseString("{\"a\":{\"b\":1}}");
        assertEquals(NOT_FOUND, JsonPath.getByPath(obj, "a.x.c").getAsString());
    }

    @Test
    void nonNumericKeyOnArray() {
        var obj = JsonParser.parseString("[1,2,3]");
        assertEquals(NOT_FOUND, JsonPath.getByPath(obj, "foo").getAsString());
    }

    @Test
    void nullElement() {
        assertEquals(NOT_FOUND, JsonPath.getByPath(null, "a").getAsString());
    }

    @Test
    void nullPath() {
        var obj = JsonParser.parseString("{\"a\":1}");
        assertEquals(NOT_FOUND, JsonPath.getByPath(obj, null).getAsString());
    }

    @Test
    void blankPath() {
        var obj = JsonParser.parseString("{\"a\":1}");
        assertEquals(NOT_FOUND, JsonPath.getByPath(obj, "  ").getAsString());
    }

    @Test
    void primitiveAtRoot() {
        var prim = new JsonPrimitive(42);
        assertEquals(NOT_FOUND, JsonPath.getByPath(prim, "anything").getAsString());
    }

    @Test
    void deeplyNested() {
        var obj = JsonParser.parseString("{\"a\":{\"b\":{\"c\":{\"d\":\"deep\"}}}}");
        assertEquals("deep", JsonPath.getByPath(obj, "a.b.c.d").getAsString());
    }
}
