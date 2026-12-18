package xyz.etworks.studio.core;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RbiSyntaxTokenizerTest {
    @Test void recognizesLanguageTokensAndInterpolation() {
        var result = RbiSyntaxTokenizer.tokenize("@server fn main() { let tempo = 120 bpm; let s = $\"hi {tempo}\"; // ok\n}");
        assertTrue(result.hasBalancedBrackets());
        assertTrue(result.tokens().stream().anyMatch(t -> t.kind() == RbiSyntaxTokenizer.Kind.DECORATOR));
        assertTrue(result.tokens().stream().anyMatch(t -> t.kind() == RbiSyntaxTokenizer.Kind.UNIT));
        assertTrue(result.tokens().stream().anyMatch(t -> t.kind() == RbiSyntaxTokenizer.Kind.STRING && t.text().startsWith("$\"")));
        assertTrue(result.tokens().stream().anyMatch(t -> t.kind() == RbiSyntaxTokenizer.Kind.COMMENT));
    }
    @Test void reportsUnbalancedAndUnterminatedInput() {
        var result = RbiSyntaxTokenizer.tokenize("fn f( { let s = \"oops");
        assertFalse(result.hasBalancedBrackets());
        assertTrue(result.diagnostics().stream().anyMatch(d -> d.message().contains("Unterminated string")));
    }
}
