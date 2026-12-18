package xyz.etworks.studio.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** A small, allocation-light lexer for RBIScript editor presentation. */
public final class RbiSyntaxTokenizer {
    public enum Kind { KEYWORD, DECORATOR, TYPE, UNIT, STRING, COMMENT, NUMBER, IDENTIFIER, BRACKET, OPERATOR, TEXT }
    public record Token(Kind kind, int start, int end, String text) {}
    public record Diagnostic(int offset, String message) {}
    public record Result(List<Token> tokens, List<Diagnostic> diagnostics) {
        public Result { tokens = List.copyOf(tokens); diagnostics = List.copyOf(diagnostics); }
        public boolean hasBalancedBrackets() {
            return diagnostics.stream().noneMatch(d -> d.message().contains("bracket"));
        }
    }

    private static final Set<String> KEYWORDS = Set.of("fn", "let", "var", "const", "struct", "enum", "behavior", "scene", "state", "routine", "system", "service", "data_item", "data_biome", "data_loot", "match", "expect", "unsafe", "asm!");
    private static final Set<String> DECORATORS = Set.of("@wrap", "@synced", "@prop", "@server", "@client", "@kernel_hook");
    private static final Set<String> UNITS = Set.of("bpm", "sec", "tick");
    private RbiSyntaxTokenizer() {}

    public static Result tokenize(String source) {
        if (source == null) throw new IllegalArgumentException("Source is required");
        List<Token> tokens = new ArrayList<>();
        List<Diagnostic> errors = new ArrayList<>();
        List<Integer> opens = new ArrayList<>();
        List<Character> openChars = new ArrayList<>();
        int i = 0;
        while (i < source.length()) {
            int start = i; char c = source.charAt(i);
            if (Character.isWhitespace(c)) { i++; while (i < source.length() && Character.isWhitespace(source.charAt(i))) i++; add(tokens, Kind.TEXT, source, start, i); continue; }
            if (c == '/' && i + 1 < source.length() && source.charAt(i + 1) == '/') { i += 2; while (i < source.length() && source.charAt(i) != '\n') i++; add(tokens, Kind.COMMENT, source, start, i); continue; }
            if (c == '/' && i + 1 < source.length() && source.charAt(i + 1) == '*') { i += 2; int end = source.indexOf("*/", i); i = end < 0 ? source.length() : end + 2; add(tokens, Kind.COMMENT, source, start, i); if (end < 0) errors.add(new Diagnostic(start, "Unterminated block comment")); continue; }
            if (c == '$' && i + 1 < source.length() && source.charAt(i + 1) == '"' || c == '"') { boolean interpolation = c == '$'; i += interpolation ? 2 : 1; boolean closed = false; while (i < source.length()) { char q = source.charAt(i++); if (q == '\\' && i < source.length()) i++; else if (q == '"') { closed = true; break; } } add(tokens, Kind.STRING, source, start, i); if (!closed) errors.add(new Diagnostic(start, "Unterminated string")); continue; }
            if (c == '@') { i++; while (i < source.length() && (Character.isLetterOrDigit(source.charAt(i)) || source.charAt(i) == '_')) i++; String word = source.substring(start, i); add(tokens, DECORATORS.contains(word) ? Kind.DECORATOR : Kind.IDENTIFIER, source, start, i); continue; }
            if (Character.isLetter(c) || c == '_') { i++; while (i < source.length() && (Character.isLetterOrDigit(source.charAt(i)) || source.charAt(i) == '_')) i++; if (i < source.length() && source.charAt(i) == '!' && source.substring(start, i).equals("asm")) i++; String word = source.substring(start, i); Kind kind = KEYWORDS.contains(word) ? Kind.KEYWORD : UNITS.contains(word) ? Kind.UNIT : Character.isUpperCase(c) ? Kind.TYPE : Kind.IDENTIFIER; add(tokens, kind, source, start, i); continue; }
            if (Character.isDigit(c)) { i++; while (i < source.length() && (Character.isDigit(source.charAt(i)) || source.charAt(i) == '.')) i++; add(tokens, Kind.NUMBER, source, start, i); continue; }
            if ("()[]{}".indexOf(c) >= 0) { i++; add(tokens, Kind.BRACKET, source, start, i); if ("([{".indexOf(c) >= 0) { opens.add(start); openChars.add(c); } else { char expected = c == ')' ? '(' : c == ']' ? '[' : '{'; if (openChars.isEmpty() || openChars.get(openChars.size()-1) != expected) errors.add(new Diagnostic(start, "Unmatched closing bracket '" + c + "'")); else { opens.remove(opens.size()-1); openChars.remove(openChars.size()-1); } } continue; }
            i++; add(tokens, "=+-*/!<>:&|.%?".indexOf(c) >= 0 ? Kind.OPERATOR : Kind.TEXT, source, start, i);
        }
        for (int index = 0; index < opens.size(); index++) errors.add(new Diagnostic(opens.get(index), "Unclosed bracket '" + openChars.get(index) + "'"));
        errors.sort((a,b) -> Integer.compare(a.offset(), b.offset()));
        return new Result(tokens, errors);
    }
    private static void add(List<Token> tokens, Kind kind, String source, int start, int end) { tokens.add(new Token(kind, start, end, source.substring(start, end))); }
}
