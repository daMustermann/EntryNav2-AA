package dev.entrynav2.miniaa;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A small JSON reader for the GitHub releases reply: objects, arrays, strings, numbers, booleans and null. */
final class MiniJson {
    private static final int MAX_DEPTH = 40;

    private MiniJson() {}

    static Object parse(String text) throws IOException {
        if (text == null) {
            throw new IOException("Empty JSON");
        }
        final Reader reader = new Reader(text);
        final Object value = reader.value(0);
        reader.skipSpace();
        if (reader.position != text.length()) {
            throw new IOException("Unexpected text after JSON");
        }
        return value;
    }

    private static final class Reader {
        private final String text;
        private int position;

        Reader(String text) {
            this.text = text;
        }

        void skipSpace() {
            while (position < text.length()) {
                final char c = text.charAt(position);
                if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
                    position++;
                } else {
                    break;
                }
            }
        }

        Object value(int depth) throws IOException {
            if (depth > MAX_DEPTH) {
                throw new IOException("JSON is nested too deeply");
            }
            skipSpace();
            if (position >= text.length()) {
                throw new IOException("Unexpected end of JSON");
            }
            final char c = text.charAt(position);
            switch (c) {
                case '{':
                    return object(depth);
                case '[':
                    return array(depth);
                case '"':
                    return string();
                case 't':
                    expect("true");
                    return Boolean.TRUE;
                case 'f':
                    expect("false");
                    return Boolean.FALSE;
                case 'n':
                    expect("null");
                    return null;
                default:
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        return number();
                    }
                    throw new IOException("Unexpected JSON character");
            }
        }

        private Map<String, Object> object(int depth) throws IOException {
            final Map<String, Object> map = new LinkedHashMap<>();
            position++;
            skipSpace();
            if (peek() == '}') {
                position++;
                return map;
            }
            while (true) {
                skipSpace();
                if (peek() != '"') {
                    throw new IOException("Expected a JSON name");
                }
                final String key = string();
                skipSpace();
                if (peek() != ':') {
                    throw new IOException("Expected a colon in JSON");
                }
                position++;
                map.put(key, value(depth + 1));
                skipSpace();
                final char next = peek();
                position++;
                if (next == ',') {
                    continue;
                }
                if (next == '}') {
                    return map;
                }
                throw new IOException("Expected a comma or closing brace in JSON");
            }
        }

        private List<Object> array(int depth) throws IOException {
            final List<Object> list = new ArrayList<>();
            position++;
            skipSpace();
            if (peek() == ']') {
                position++;
                return list;
            }
            while (true) {
                list.add(value(depth + 1));
                skipSpace();
                final char next = peek();
                position++;
                if (next == ',') {
                    continue;
                }
                if (next == ']') {
                    return list;
                }
                throw new IOException("Expected a comma or closing bracket in JSON");
            }
        }

        private String string() throws IOException {
            final StringBuilder out = new StringBuilder();
            position++;
            while (true) {
                if (position >= text.length()) {
                    throw new IOException("Unexpected end of JSON string");
                }
                final char c = text.charAt(position++);
                if (c == '"') {
                    return out.toString();
                }
                if (c != '\\') {
                    out.append(c);
                    continue;
                }
                if (position >= text.length()) {
                    throw new IOException("Unexpected end of JSON escape");
                }
                final char escape = text.charAt(position++);
                switch (escape) {
                    case '"':
                        out.append('"');
                        break;
                    case '\\':
                        out.append('\\');
                        break;
                    case '/':
                        out.append('/');
                        break;
                    case 'b':
                        out.append('\b');
                        break;
                    case 'f':
                        out.append('\f');
                        break;
                    case 'n':
                        out.append('\n');
                        break;
                    case 'r':
                        out.append('\r');
                        break;
                    case 't':
                        out.append('\t');
                        break;
                    case 'u':
                        if (position + 4 > text.length()) {
                            throw new IOException("Short JSON unicode escape");
                        }
                        try {
                            out.append((char) Integer.parseInt(text.substring(position, position + 4), 16));
                        } catch (NumberFormatException e) {
                            throw new IOException("Bad JSON unicode escape");
                        }
                        position += 4;
                        break;
                    default:
                        throw new IOException("Bad JSON escape");
                }
            }
        }

        private Object number() throws IOException {
            final int start = position;
            if (peek() == '-') {
                position++;
            }
            boolean fraction = false;
            while (position < text.length()) {
                final char c = text.charAt(position);
                if (c >= '0' && c <= '9') {
                    position++;
                } else if (c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') {
                    fraction = fraction || c == '.' || c == 'e' || c == 'E';
                    position++;
                } else {
                    break;
                }
            }
            final String token = text.substring(start, position);
            try {
                if (fraction) {
                    return Double.valueOf(token);
                }
                return Long.valueOf(token);
            } catch (NumberFormatException e) {
                throw new IOException("Bad JSON number");
            }
        }

        private char peek() throws IOException {
            if (position >= text.length()) {
                throw new IOException("Unexpected end of JSON");
            }
            return text.charAt(position);
        }

        private void expect(String word) throws IOException {
            if (!text.startsWith(word, position)) {
                throw new IOException("Unexpected JSON value");
            }
            position += word.length();
        }
    }
}
