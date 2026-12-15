package global.govstack.smartsearch.record;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The reader the element reads a stored form definition with (8.3.1): a JSON text gives its values
 * as they are written, every escape of a string read back to its character, and a text that is not
 * JSON is refused.
 */
public class JsonReadTest {

    @Test
    public void aTextIsReadIntoItsValuesAsTheyAreWritten() {
        Object v = JsonRead.parse(" {\"a\": \"x\", \"b\": [1, 2.5, true, false, null, {\"c\": []}], \"d\": {}, \"e\": -3e2} ");
        Map<?, ?> m = (Map<?, ?>) v;
        assertEquals("x", m.get("a"));
        assertEquals(Arrays.asList("a", "b", "d", "e"), Arrays.asList(m.keySet().toArray()));
        List<?> b = (List<?>) m.get("b");
        assertEquals(1L, b.get(0));
        assertEquals(2.5, b.get(1));
        assertEquals(Boolean.TRUE, b.get(2));
        assertEquals(Boolean.FALSE, b.get(3));
        assertNull(b.get(4));
        assertTrue(((List<?>) ((Map<?, ?>) b.get(5)).get("c")).isEmpty());
        assertTrue(((Map<?, ?>) m.get("d")).isEmpty());
        assertEquals(-300.0, m.get("e"));
        assertEquals("only", JsonRead.parse("\"only\""));
    }

    @Test
    public void everyEscapeOfAStringIsReadBackToItsCharacter() {
        String statement = "SELECT 'a ''b''' AS \"n\"\n\tFROM t\r\n WHERE x <> '\\' / \u00e9";
        String json = "\"SELECT \\u0027a \\u0027\\u0027b\\u0027\\u0027\\u0027 AS \\\"n\\\"\\n\\tFROM t\\r\\n WHERE x <> '\\\\' \\/ \\u00E9\"";
        assertEquals(statement, JsonRead.parse(json));
        assertEquals("\b\f", JsonRead.parse("\"\\b\\f\""));
        // a hash variable in a text is a text: nothing is filled
        assertEquals("#requestParam.state#", JsonRead.parse("\"#requestParam.state#\""));
    }

    @Test
    public void aTextThatIsNotJsonIsRefused() {
        for (String bad : new String[]{null, "", "{", "{\"a\"}", "{\"a\": }", "{\"a\": 1,}", "[1 2]", "[1,", "\"open",
                "\"bad \\x escape\"", "\"\\u12\"", "\"\\uZZZZ\"", "{a: 1}", "{'a': 1}", "tru", "1 2", "{} {}", "--"}) {
            try {
                Object v = JsonRead.parse(bad);
                fail("read " + bad + " as " + v);
            } catch (IllegalArgumentException expected) {
                assertNotNull(expected.getMessage());
            }
        }
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 600; i++) {
            deep.append('[');
        }
        try {
            JsonRead.parse(deep.toString());
            fail("read a text nested 600 deep");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("nested too deep"));
        }
    }
}
