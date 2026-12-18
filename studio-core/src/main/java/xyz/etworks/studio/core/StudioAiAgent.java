package xyz.etworks.studio.core;

import java.util.*;

/** Offline-first assistant with configurable provider/endpoint metadata and diagnostic repair. */
public final class StudioAiAgent {
    public enum Provider { OFFLINE, OPENAI, ANTHROPIC, OLLAMA }

    public record Configuration(Provider provider, String endpoint, String model) {
        public Configuration {
            provider = Objects.requireNonNullElse(provider, Provider.OFFLINE);
            endpoint = Objects.requireNonNullElse(endpoint, "");
            model = Objects.requireNonNullElse(model, "");
        }

        public static Configuration fromEnvironment(Map<String, String> env) {
            String local = env.getOrDefault("OLLAMA_BASE_URL", "");
            if (!local.isBlank()) return new Configuration(Provider.OLLAMA, local, "local");
            if (!env.getOrDefault("OPENAI_API_KEY", "").isBlank()) return new Configuration(Provider.OPENAI, "", "default");
            if (!env.getOrDefault("ANTHROPIC_API_KEY", "").isBlank()) return new Configuration(Provider.ANTHROPIC, "", "default");
            return new Configuration(Provider.OFFLINE, "", "built-in");
        }
    }

    public record Proposal(
        String before,
        String after,
        String unifiedDiff,
        List<String> contextTags,
        Provider provider,
        String message
    ) {
        public Proposal { contextTags = List.copyOf(contextTags); }
        public void apply(PieceTableBuffer buffer, int start, int length) { buffer.replace(start, length, after); }
    }

    private static final List<String> TAGS = List.of("@file", "@crate", "@scene", "@nbt", "@kernel");
    private final Configuration configuration;

    public StudioAiAgent() {
        this(new Configuration(Provider.OFFLINE, "", "built-in"));
    }

    public StudioAiAgent(Configuration configuration) {
        this.configuration = Objects.requireNonNull(configuration);
    }

    public Configuration configuration() { return configuration; }

    public Proposal propose(String request, String current, int caret) {
        return propose(request, current, caret, Map.of());
    }

    public Proposal propose(String request, String current, int caret, Map<String, String> contextSources) {
        String before = Objects.requireNonNullElse(current, "");
        String rawRequest = Objects.requireNonNullElse(request, "");
        String prompt = rawRequest.toLowerCase(Locale.ROOT);
        int safeCaret = Math.max(0, Math.min(caret, before.length()));
        List<String> context = TAGS.stream().filter(rawRequest::contains).toList();
        Map<String, String> sources = contextSources == null ? Map.of() : contextSources;

        String after;
        if ((prompt.contains("fix") || prompt.contains("diagnos"))
            && (prompt.contains("bracket") || prompt.contains("syntax") || prompt.contains("error") || prompt.contains("string"))) {
            after = repairDiagnostics(before);
        } else if (prompt.contains("rbinbt") || prompt.contains("nbt")) {
            after = "rbinbt \"rbi:generated\" {\n  \"name\": string = \"Example\";\n  \"count\": int = 1i;\n}\n";
        } else if (prompt.contains("data_item") || prompt.contains("item")) {
            after = "data_item \"rbi:generated_item\" {\n    name: \"New item\"\n    stack_size: 64\n}\n";
        } else if (prompt.contains("routine")) {
            after = "routine \"idle\" {\n    wait(1 sec);\n}\n";
        } else if (prompt.contains("remote_event") || prompt.contains("remote event")) {
            after = "@server\nremote_event \"rbi:interact\"(player: Entity) {\n    expect(player != null);\n}\n";
        } else if (prompt.contains("@wrap") || prompt.contains("wrap")) {
            after = "@wrap\nfn wrapped_example() {\n    // Add wrapped behavior here.\n}\n";
        } else if (prompt.contains("refactor") || prompt.contains("behavior")) {
            after = "behavior \"generated_behavior\" {\n    state idle {\n        routine tick() {\n            // Add behavior here.\n        }\n    }\n}\n";
        } else {
            after = "scene \"generated_scene\" {\n    // Describe entities and services here.\n}\n";
        }

        if (!sources.isEmpty() && !context.isEmpty()) {
            StringBuilder header = new StringBuilder();
            for (String tag : context) {
                String info = sources.get(tag);
                if (info != null && !info.isBlank()) {
                    header.append("// ").append(tag).append(": ").append(info.lines().findFirst().orElse("")).append('\n');
                }
            }
            if (header.length() > 0 && !after.startsWith("// " + context.get(0))) {
                after = header + after;
            }
        }

        String diff = unifiedDiff(before, after, safeCaret);
        String diagNote = RbiSyntaxTokenizer.tokenize(before).diagnostics().isEmpty()
            ? ""
            : " (detected " + RbiSyntaxTokenizer.tokenize(before).diagnostics().size() + " syntax diagnostic(s))";
        String message = configuration.provider() == Provider.OFFLINE
            ? "Generated locally with the deterministic offline RBIScript engine" + diagNote + "."
            : "Provider " + configuration.provider() + " configured (" + configuration.endpoint()
                + "); generated deterministically offline" + diagNote + ".";
        return new Proposal(before, after, diff, context, Provider.OFFLINE, message);
    }

    private static String repairDiagnostics(String source) {
        String repaired = balance(source);
        var diagnostics = RbiSyntaxTokenizer.tokenize(repaired).diagnostics();
        if (diagnostics.stream().anyMatch(d -> d.message().contains("Unterminated string"))) {
            repaired = repaired + "\"\n";
            repaired = balance(repaired);
        }
        return repaired;
    }

    private static String balance(String source) {
        ArrayDeque<Character> stack = new ArrayDeque<>();
        boolean string = false, escape = false, lineComment = false;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i), next = i + 1 < source.length() ? source.charAt(i + 1) : 0;
            if (lineComment) { if (c == '\n') lineComment = false; continue; }
            if (escape) { escape = false; continue; }
            if (string) { if (c == '\\') escape = true; else if (c == '"') string = false; continue; }
            if (c == '/' && next == '/') { lineComment = true; i++; continue; }
            if (c == '"') { string = true; continue; }
            if (c == '(' || c == '{' || c == '[') stack.push(c);
            else if (c == ')' || c == '}' || c == ']') {
                if (!stack.isEmpty() && matches(stack.peek(), c)) stack.pop();
            }
        }
        StringBuilder result = new StringBuilder(source);
        while (!stack.isEmpty()) {
            char open = stack.pop();
            result.append(switch (open) {
                case '(' -> ')';
                case '{' -> '}';
                default -> ']';
            });
        }
        return result.toString();
    }

    private static boolean matches(char open, char close) {
        return open == '(' && close == ')' || open == '{' && close == '}' || open == '[' && close == ']';
    }

    private static String unifiedDiff(String before, String after, int caret) {
        String[] a = before.split("\\R", -1), b = after.split("\\R", -1);
        StringBuilder d = new StringBuilder("--- a/current.rbis\n+++ b/proposed.rbis\n@@ caret ").append(caret).append(" @@\n");
        for (String line : a) d.append('-').append(line).append('\n');
        for (String line : b) d.append('+').append(line).append('\n');
        return d.toString();
    }
}
