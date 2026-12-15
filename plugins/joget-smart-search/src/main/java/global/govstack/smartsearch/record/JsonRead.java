package global.govstack.smartsearch.record;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A JSON text read into maps, lists, strings, numbers, booleans and null (8.3.1): what the element
 * needs to read a stored form definition as it is written, with no platform class between the text
 * and what is read - the platform's own readers are where a hash variable is filled. A text that is
 * not JSON is refused with {@link IllegalArgumentException}.
 */
public final class JsonRead {

    private final String s;
    private int at;

    private JsonRead(String s) {
        this.s = s;
    }

    /** The value a JSON text holds: a Map, a List, a String, a Double or Long, a Boolean, or null. */
    public static Object parse(String text) {
        if (text == null) {
            throw new IllegalArgumentException("no JSON text");
        }
        JsonRead r = new JsonRead(text);
        r.blanks();
        Object v = r.value(0);
        r.blanks();
        if (r.at != r.s.length()) {
            throw r.bad("text after the value");
        }
        return v;
    }

    private IllegalArgumentException bad(String what) {
        return new IllegalArgumentException("not JSON: " + what + " at character " + (at + 1));
    }

    private void blanks() {
        while (at < s.length() && " \t\r\n".indexOf(s.charAt(at)) >= 0) {
            at++;
        }
    }

    private Object value(int depth) {
        if (depth > 512) {
            throw bad("nested too deep");
        }
        if (at >= s.length()) {
            throw bad("the text ends");
        }
        char c = s.charAt(at);
        if (c == '{') {
            return object(depth);
        }
        if (c == '[') {
            return array(depth);
        }
        if (c == '"') {
            return string();
        }
        if (s.startsWith("true", at)) {
            at += 4;
            return Boolean.TRUE;
        }
        if (s.startsWith("false", at)) {
            at += 5;
            return Boolean.FALSE;
        }
        if (s.startsWith("null", at)) {
            at += 4;
            return null;
        }
        return number();
    }

    private Map<String, Object> object(int depth) {
        Map<String, Object> m = new LinkedHashMap<>();
        at++;
        blanks();
        if (at < s.length() && s.charAt(at) == '}') {
            at++;
            return m;
        }
        while (true) {
            blanks();
            if (at >= s.length() || s.charAt(at) != '"') {
                throw bad("a name expected");
            }
            String name = string();
            blanks();
            if (at >= s.length() || s.charAt(at) != ':') {
                throw bad("':' expected");
            }
            at++;
            blanks();
            m.put(name, value(depth + 1));
            blanks();
            if (at < s.length() && s.charAt(at) == ',') {
                at++;
            } else if (at < s.length() && s.charAt(at) == '}') {
                at++;
                return m;
            } else {
                throw bad("',' or '}' expected");
            }
        }
    }

    private List<Object> array(int depth) {
        List<Object> l = new ArrayList<>();
        at++;
        blanks();
        if (at < s.length() && s.charAt(at) == ']') {
            at++;
            return l;
        }
        while (true) {
            blanks();
            l.add(value(depth + 1));
            blanks();
            if (at < s.length() && s.charAt(at) == ',') {
                at++;
            } else if (at < s.length() && s.charAt(at) == ']') {
                at++;
                return l;
            } else {
                throw bad("',' or ']' expected");
            }
        }
    }

    private String string() {
        StringBuilder sb = new StringBuilder();
        at++;
        while (true) {
            if (at >= s.length()) {
                throw bad("a string is not closed");
            }
            char c = s.charAt(at++);
            if (c == '"') {
                return sb.toString();
            }
            if (c != '\\') {
                sb.append(c);
                continue;
            }
            if (at >= s.length()) {
                throw bad("a string is not closed");
            }
            char e = s.charAt(at++);
            switch (e) {
                case '"': sb.append('"'); break;
                case '\\': sb.append('\\'); break;
                case '/': sb.append('/'); break;
                case 'b': sb.append('\b'); break;
                case 'f': sb.append('\f'); break;
                case 'n': sb.append('\n'); break;
                case 'r': sb.append('\r'); break;
                case 't': sb.append('\t'); break;
                case 'u':
                    if (at + 4 > s.length()) {
                        throw bad("a \\u escape is cut short");
                    }
                    try {
                        sb.append((char) Integer.parseInt(s.substring(at, at + 4), 16));
                    } catch (NumberFormatException x) {
                        throw bad("a \\u escape is not four hexadecimal digits");
                    }
                    at += 4;
                    break;
                default:
                    throw bad("an escape the text does not know");
            }
        }
    }

    private Object number() {
        int from = at;
        while (at < s.length() && "+-0123456789.eE".indexOf(s.charAt(at)) >= 0) {
            at++;
        }
        String n = s.substring(from, at);
        if (n.isEmpty()) {
            throw bad("a value expected");
        }
        try {
            if (n.indexOf('.') < 0 && n.indexOf('e') < 0 && n.indexOf('E') < 0 && n.length() < 18) {
                return Long.parseLong(n);
            }
            return Double.parseDouble(n);
        } catch (NumberFormatException x) {
            at = from;
            throw bad("a number is not read");
        }
    }
}
