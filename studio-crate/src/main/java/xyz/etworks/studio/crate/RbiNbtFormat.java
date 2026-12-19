package xyz.etworks.studio.crate;

import java.util.*;

/** Human-readable, lossless RBIScript-like representation for NBT compound roots. */
public final class RbiNbtFormat {
    public record Document(String id, NbtCodec.Tag root) {}

    /** Thrown for malformed rbinbt text; carries the 1-based line and column of the problem. */
    public static final class SyntaxException extends IllegalArgumentException {
        private final int line;
        private final int column;
        private final int offset;

        SyntaxException(String problem, int line, int column, int offset) {
            super(problem + " at line " + line + ", column " + column + " (offset " + offset + ")");
            this.line = line;
            this.column = column;
            this.offset = offset;
        }

        public int line() { return line; }
        public int column() { return column; }
        public int offset() { return offset; }
    }

    public String write(String id, NbtCodec.Tag root) {
        if (root.type() != NbtCodec.Type.COMPOUND) {
            throw new IllegalArgumentException("rbinbt document root must be a compound");
        }
        StringBuilder out = new StringBuilder("rbinbt ").append(quote(id)).append(" {\n");
        for (NbtCodec.Tag child : root.children()) emit(child, out, 1);
        return out.append("}\n").toString();
    }

    public Document parse(String source) {
        if (source == null) throw new SyntaxException("No rbinbt text", 1, 1, 0);
        // Accept files saved by Windows editors (UTF-8 BOM) without a confusing "Expected rbinbt".
        Parser parser = new Parser(source.startsWith("\uFEFF") ? source.substring(1) : source);
        parser.word("rbinbt");
        String id = parser.string();
        parser.symbol('{');
        List<NbtCodec.Tag> children = new ArrayList<>();
        while (!parser.take('}')) children.add(parser.tag());
        parser.end();
        return new Document(id, NbtCodec.Tag.compound("", children.toArray(NbtCodec.Tag[]::new)));
    }

    private static void emit(NbtCodec.Tag tag, StringBuilder out, int depth) {
        out.append("  ".repeat(depth)).append(quote(tag.name())).append(": ").append(typeName(tag.type())).append(" = ");
        emitValue(tag, out, depth);
        out.append(";\n");
    }

    private static void emitValue(NbtCodec.Tag tag, StringBuilder out, int depth) {
        switch (tag.type()) {
            case COMPOUND -> {
                out.append("{\n");
                for (var child : tag.children()) emit(child, out, depth + 1);
                out.append("  ".repeat(depth)).append('}');
            }
            case LIST -> {
                out.append('[');
                List<NbtCodec.Tag> items = tag.children();
                for (int i = 0; i < items.size(); i++) {
                    if (i > 0) out.append(", ");
                    emitValue(items.get(i), out, depth);
                }
                out.append(']');
            }
            case BYTE_ARRAY -> {
                out.append("B;[");
                byte[] a = (byte[]) tag.value();
                for (int i = 0; i < a.length; i++) {
                    if (i > 0) out.append(", ");
                    out.append(a[i]).append('b');
                }
                out.append(']');
            }
            case INT_ARRAY -> {
                out.append("I;[");
                int[] a = (int[]) tag.value();
                for (int i = 0; i < a.length; i++) {
                    if (i > 0) out.append(", ");
                    out.append(a[i]);
                }
                out.append(']');
            }
            case LONG_ARRAY -> {
                out.append("L;[");
                long[] a = (long[]) tag.value();
                for (int i = 0; i < a.length; i++) {
                    if (i > 0) out.append(", ");
                    out.append(a[i]).append('L');
                }
                out.append(']');
            }
            default -> out.append(scalarValue(tag));
        }
    }

    private static String scalarValue(NbtCodec.Tag tag) {
        return switch (tag.type()) {
            case BYTE -> tag.value() + "b";
            case SHORT -> tag.value() + "s";
            case INT -> tag.value() + "i";
            case LONG -> tag.value() + "L";
            case FLOAT -> tag.value() + "f";
            case DOUBLE -> tag.value() + "d";
            case STRING -> quote((String) tag.value());
            case END -> "end";
            default -> "";
        };
    }

    private static String typeName(NbtCodec.Type type) {
        return switch (type) {
            case BYTE -> "byte";
            case SHORT -> "short";
            case INT -> "int";
            case LONG -> "long";
            case FLOAT -> "float";
            case DOUBLE -> "double";
            case STRING -> "string";
            case LIST -> "list";
            case COMPOUND -> "compound";
            case BYTE_ARRAY -> "byte_array";
            case INT_ARRAY -> "int_array";
            case LONG_ARRAY -> "long_array";
            case END -> "end";
        };
    }

    private static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\"";
    }

    private static final class Parser {
        private final String s;
        private int p;

        Parser(String source) { s = Objects.requireNonNull(source); }
        void ws() { while (p < s.length() && Character.isWhitespace(s.charAt(p))) p++; }
        boolean take(char c) { ws(); if (p < s.length() && s.charAt(p) == c) { p++; return true; } return false; }
        char peek() { ws(); return p < s.length() ? s.charAt(p) : '\0'; }
        void symbol(char c) { if (!take(c)) fail("Expected '" + c + "'"); }
        void word(String w) {
            ws();
            if (!s.startsWith(w, p)) fail("Expected '" + w + "' at the start of the document");
            p += w.length();
        }

        String string() {
            ws();
            symbol('"');
            StringBuilder b = new StringBuilder();
            while (p < s.length()) {
                char c = s.charAt(p++);
                if (c == '"') return b.toString();
                if (c == '\\') {
                    if (p == s.length()) fail("Incomplete escape");
                    char e = s.charAt(p++);
                    b.append(switch (e) {
                        case 'n' -> '\n';
                        case 'r' -> '\r';
                        case 't' -> '\t';
                        default -> e;
                    });
                } else {
                    b.append(c);
                }
            }
            fail("Unclosed string");
            return "";
        }

        NbtCodec.Tag tag() {
            String name = string();
            symbol(':');
            int typeAt = p;
            String type = identifier();
            symbol('=');
            NbtCodec.Type t = guard(typeAt, () -> type(type));
            int valueAt = p;
            Object value = parseTypedValue(t);
            symbol(';');
            return guard(valueAt, () -> new NbtCodec.Tag(name, t, value));
        }

        private Object parseTypedValue(NbtCodec.Type t) {
            return switch (t) {
                case COMPOUND -> {
                    symbol('{');
                    List<NbtCodec.Tag> tags = new ArrayList<>();
                    while (!take('}')) tags.add(tag());
                    yield tags;
                }
                case BYTE_ARRAY, INT_ARRAY, LONG_ARRAY -> {
                    String prefix = identifier();
                    String expected = t == NbtCodec.Type.BYTE_ARRAY ? "B" : t == NbtCodec.Type.INT_ARRAY ? "I" : "L";
                    if (!prefix.equals(expected)) fail("Array tag type must use " + expected + ";");
                    symbol(';');
                    symbol('[');
                    List<String> nums = items();
                    if (t == NbtCodec.Type.BYTE_ARRAY) {
                        byte[] a = new byte[nums.size()];
                        for (int i = 0; i < a.length; i++) { String n = nums.get(i); a[i] = guard(p, () -> number(n, 'b')).byteValue(); }
                        yield a;
                    } else if (t == NbtCodec.Type.INT_ARRAY) {
                        int[] a = new int[nums.size()];
                        for (int i = 0; i < a.length; i++) { String n = nums.get(i); a[i] = guard(p, () -> number(n, 'i')).intValue(); }
                        yield a;
                    } else {
                        long[] a = new long[nums.size()];
                        for (int i = 0; i < a.length; i++) { String n = nums.get(i); a[i] = guard(p, () -> number(n, 'L')).longValue(); }
                        yield a;
                    }
                }
                case LIST -> {
                    symbol('[');
                    List<NbtCodec.Tag> list = new ArrayList<>();
                    if (!take(']')) {
                        do {
                            list.add(parseListElement());
                        } while (take(','));
                        symbol(']');
                    }
                    yield list;
                }
                case STRING -> string();
                case END -> null;
                default -> {
                    int at = p;
                    String raw = token();
                    yield guard(at, () -> number(raw, suffix(t)));
                }
            };
        }

        private NbtCodec.Tag parseListElement() {
            char next = peek();
            if (next == '"') {
                return new NbtCodec.Tag("", NbtCodec.Type.STRING, string());
            }
            if (next == '{') {
                symbol('{');
                List<NbtCodec.Tag> tags = new ArrayList<>();
                while (!take('}')) tags.add(tag());
                return new NbtCodec.Tag("", NbtCodec.Type.COMPOUND, tags);
            }
            if (next == '[') {
                return new NbtCodec.Tag("", NbtCodec.Type.LIST, parseTypedValue(NbtCodec.Type.LIST));
            }
            if (next == 'B' || next == 'I' || next == 'L') {
                int saved = p;
                String pref = identifier();
                if ((pref.equals("B") || pref.equals("I") || pref.equals("L")) && peek() == ';') {
                    p = saved;
                    NbtCodec.Type arrType = pref.equals("B") ? NbtCodec.Type.BYTE_ARRAY
                        : pref.equals("I") ? NbtCodec.Type.INT_ARRAY : NbtCodec.Type.LONG_ARRAY;
                    return new NbtCodec.Tag("", arrType, parseTypedValue(arrType));
                }
                p = saved;
            }
            int at = p;
            String raw = token();
            return guard(at, () -> {
                NbtCodec.Type et = suffixType(raw);
                return new NbtCodec.Tag("", et, number(raw, suffix(et)));
            });
        }

        List<String> items() {
            List<String> a = new ArrayList<>();
            if (take(']')) return a;
            do { a.add(token()); } while (take(','));
            symbol(']');
            return a;
        }

        String token() {
            ws();
            int start = p;
            while (p < s.length() && !Character.isWhitespace(s.charAt(p)) && ",];}".indexOf(s.charAt(p)) < 0) p++;
            if (start == p) fail("Expected value");
            return s.substring(start, p);
        }

        String identifier() {
            ws();
            int a = p;
            while (p < s.length() && (Character.isLetterOrDigit(s.charAt(p)) || s.charAt(p) == '_')) p++;
            if (a == p) fail("Expected identifier");
            return s.substring(a, p);
        }

        void end() { ws(); if (p != s.length()) fail("Unexpected trailing input"); }
        /** Re-throws value errors from the static helpers with the line/column of {@code at}. */
        <T> T guard(int at, java.util.function.Supplier<T> work) {
            try {
                return work.get();
            } catch (SyntaxException positioned) {
                throw positioned;
            } catch (IllegalArgumentException | NullPointerException | ClassCastException invalid) {
                p = at;
                fail(invalid.getMessage() == null ? "Invalid value" : invalid.getMessage());
                return null;
            }
        }

        void fail(String m) {
            int line = 1, column = 1;
            for (int i = 0; i < Math.min(p, s.length()); i++) {
                if (s.charAt(i) == '\n') { line++; column = 1; } else column++;
            }
            throw new SyntaxException(m, line, column, p);
        }
    }

    private static NbtCodec.Type type(String n) {
        return switch (n) {
            case "byte" -> NbtCodec.Type.BYTE;
            case "short" -> NbtCodec.Type.SHORT;
            case "int" -> NbtCodec.Type.INT;
            case "long" -> NbtCodec.Type.LONG;
            case "float" -> NbtCodec.Type.FLOAT;
            case "double" -> NbtCodec.Type.DOUBLE;
            case "string" -> NbtCodec.Type.STRING;
            case "list" -> NbtCodec.Type.LIST;
            case "compound" -> NbtCodec.Type.COMPOUND;
            case "byte_array" -> NbtCodec.Type.BYTE_ARRAY;
            case "int_array" -> NbtCodec.Type.INT_ARRAY;
            case "long_array" -> NbtCodec.Type.LONG_ARRAY;
            case "end" -> NbtCodec.Type.END;
            default -> throw new IllegalArgumentException("Unknown NBT type: " + n);
        };
    }

    private static char suffix(NbtCodec.Type t) {
        return switch (t) {
            case BYTE -> 'b';
            case SHORT -> 's';
            case INT -> 'i';
            case LONG -> 'L';
            case FLOAT -> 'f';
            case DOUBLE -> 'd';
            default -> 0;
        };
    }

    private static NbtCodec.Type suffixType(String s) {
        if (s.isEmpty()) throw new IllegalArgumentException("Empty list element");
        return switch (s.charAt(s.length() - 1)) {
            case 'b' -> NbtCodec.Type.BYTE;
            case 's' -> NbtCodec.Type.SHORT;
            case 'i' -> NbtCodec.Type.INT;
            case 'L' -> NbtCodec.Type.LONG;
            case 'f' -> NbtCodec.Type.FLOAT;
            case 'd' -> NbtCodec.Type.DOUBLE;
            default -> throw new IllegalArgumentException("Expected typed list literal: " + s);
        };
    }

    private static Number number(String token, char suffix) {
        String n = suffix == 0 || !token.endsWith(String.valueOf(suffix)) ? token : token.substring(0, token.length() - 1);
        try {
            return switch (suffix) {
                case 'b' -> Byte.parseByte(n);
                case 's' -> Short.parseShort(n);
                case 'i' -> Integer.parseInt(n);
                case 'L' -> Long.parseLong(n);
                case 'f' -> Float.parseFloat(n);
                case 'd' -> Double.parseDouble(n);
                default -> throw new IllegalArgumentException("Expected numeric suffix: " + token);
            };
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid numeric literal: " + token, e);
        }
    }
}
