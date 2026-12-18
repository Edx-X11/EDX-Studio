package xyz.etworks.studio.tools;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deterministic RBIScript generation and import for visual behavior graph nodes. */
public final class RbiCodeEmitter {
    public record Emission(String source, List<String> diagnostics) {
        public Emission { diagnostics = List.copyOf(diagnostics); }
        public boolean valid() { return diagnostics.isEmpty(); }
    }
    private static final Pattern BEHAVIOR = Pattern.compile("(?m)^\\s*behavior\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*\\{");
    private static final Pattern ROUTINE = Pattern.compile("(?m)^\\s*routine\\s+on_(interact|routine_tick|sense)\\s*\\{");
    private static final Pattern CONDITION = Pattern.compile("^\\s*if\\s+(.+?)\\s*\\{\\s*$");
    private static final Pattern ACTION = Pattern.compile("[A-Za-z_][A-Za-z0-9_.]*(?:\\s*\\([^\\r\\n]*\\))?");

    public Emission emit(VisualLogicGraph graph) { return emit(graph, "generated_behavior"); }
    public Emission emit(VisualLogicGraph graph, String behaviorName) {
        Objects.requireNonNull(graph, "graph");
        if (behaviorName == null || !behaviorName.matches("[A-Za-z_][A-Za-z0-9_]*"))
            return new Emission("", List.of("Behavior name must be a valid RBIScript identifier"));
        List<VisualLogicGraph.Node> events = graph.nodes().stream()
            .filter(n -> n.kind() == VisualLogicGraph.Kind.EVENT)
            .sorted(Comparator.comparingInt(VisualLogicGraph.Node::y).thenComparing(VisualLogicGraph.Node::value)).toList();
        if (events.isEmpty()) return new Emission("", List.of("Add an event trigger before emitting a behavior"));
        Map<String,List<String>> outgoing = outgoing(graph.edges());
        StringBuilder code = new StringBuilder("behavior ").append(behaviorName).append(" {\n")
            .append("    state idle {\n    }\n");
        Set<String> diagnostics = new LinkedHashSet<>();
        for (VisualLogicGraph.Node event : events) {
            code.append("    routine on_").append(event.value()).append(" {\n");
            Set<String> visiting = new HashSet<>();
            for (String child : outgoing.getOrDefault(event.id(), List.of()))
                emitNode(child, graph, outgoing, code, 2, visiting, diagnostics);
            code.append("    }\n");
        }
        code.append("}\n");
        return new Emission(code.toString(), List.copyOf(diagnostics));
    }

    /** Rebuilds the visual graph from the behavior/state/routine subset emitted here. */
    public VisualLogicGraph parse(String source) {
        if (source == null) throw new IllegalArgumentException("RBIScript source is required");
        Matcher behavior = BEHAVIOR.matcher(source);
        if (!behavior.find()) throw new IllegalArgumentException("Expected a behavior block");
        VisualLogicGraph graph = new VisualLogicGraph();
        graph.clear();
        Matcher routines = ROUTINE.matcher(source);
        int cursor = behavior.end();
        int routineIndex = 0;
        while (routines.find(cursor)) {
            String eventValue = routines.group(1);
            int open = routines.end() - 1;
            String body = blockBody(source, open);
            VisualLogicGraph.Event event = switch (eventValue) {
                case "interact" -> VisualLogicGraph.Event.INTERACT;
                case "routine_tick" -> VisualLogicGraph.Event.ROUTINE_TICK;
                case "sense" -> VisualLogicGraph.Event.SENSE;
                default -> throw new IllegalArgumentException("Unsupported event trigger: " + eventValue);
            };
            String eventId = graph.addEvent(event, 40, 40 + routineIndex * 220);
            List<String> previous = new ArrayList<>(List.of(eventId));
            Deque<String> conditions = new ArrayDeque<>();
            int y = 120 + routineIndex * 220;
            for (String line : body.split("\\R")) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("//") || trimmed.equals("state idle {")) continue;
                Matcher condition = CONDITION.matcher(trimmed);
                if (condition.matches()) {
                    String id = graph.addCondition(condition.group(1).trim(), 60, y);
                    previous.forEach(from -> graph.connect(from, id));
                    conditions.push(id);
                    previous = new ArrayList<>(List.of(id));
                    y += 90;
                } else if (trimmed.equals("}")) {
                    if (!conditions.isEmpty()) {
                        String conditionId = conditions.pop();
                        previous = new ArrayList<>(List.of(conditionId));
                    }
                } else {
                    String statement = trimmed.replaceAll(";\\s*$", "");
                    if (!ACTION.matcher(statement).matches())
                        throw new IllegalArgumentException("Unsupported action statement: " + statement);
                    String id = graph.addAction(statement, 90, y);
                    previous.forEach(from -> graph.connect(from, id));
                    previous = new ArrayList<>(List.of(id));
                    y += 80;
                }
            }
            cursor = open + body.length() + 1;
            routineIndex++;
        }
        if (routineIndex == 0) throw new IllegalArgumentException("Behavior contains no supported routines");
        return graph;
    }

    private void emitNode(String id, VisualLogicGraph graph, Map<String,List<String>> outgoing,
                          StringBuilder code, int indent, Set<String> visiting, Set<String> diagnostics) {
        if (!visiting.add(id)) { diagnostics.add("Cycle found while emitting graph"); return; }
        VisualLogicGraph.Node node = graph.node(id);
        String pad = "    ".repeat(indent);
        switch (node.kind()) {
            case EVENT -> diagnostics.add("An event node cannot appear inside another event routine");
            case CONDITION -> {
                code.append(pad).append("if ").append(node.value()).append(" {\n");
                for (String child : outgoing.getOrDefault(id, List.of()))
                    emitNode(child, graph, outgoing, code, indent + 1, visiting, diagnostics);
                code.append(pad).append("}\n");
            }
            case ACTION -> {
                if (!ACTION.matcher(node.value()).matches()) diagnostics.add("Action is not one callable statement: " + node.value());
                else code.append(pad).append(node.value()).append('\n');
                for (String child : outgoing.getOrDefault(id, List.of()))
                    emitNode(child, graph, outgoing, code, indent, visiting, diagnostics);
            }
            case COMPOSITE -> {
                Map<String,List<String>> inner = outgoing(node.collapsedEdges());
                Set<String> internalIds = new HashSet<>();
                node.collapsedNodes().forEach(child -> internalIds.add(child.id()));
                for (VisualLogicGraph.Node child : node.collapsedNodes()) {
                    boolean hasParent = node.collapsedEdges().stream().anyMatch(e -> e.to().equals(child.id()) && internalIds.contains(e.from()));
                    if (!hasParent) emitCollapsed(child.id(), node.collapsedNodes(), inner, code, indent, visiting, diagnostics);
                }
                for (String child : outgoing.getOrDefault(id, List.of()))
                    emitNode(child, graph, outgoing, code, indent, visiting, diagnostics);
            }
        }
        visiting.remove(id);
    }

    private void emitCollapsed(String id, List<VisualLogicGraph.Node> nodes, Map<String,List<String>> outgoing,
                               StringBuilder code, int indent, Set<String> visiting, Set<String> diagnostics) {
        VisualLogicGraph.Node node = nodes.stream().filter(n -> n.id().equals(id)).findFirst().orElseThrow();
        if (!visiting.add(id)) { diagnostics.add("Cycle found inside composite"); return; }
        String pad = "    ".repeat(indent);
        if (node.kind() == VisualLogicGraph.Kind.CONDITION) {
            code.append(pad).append("if ").append(node.value()).append(" {\n");
            for (String child : outgoing.getOrDefault(id, List.of()))
                emitCollapsed(child, nodes, outgoing, code, indent + 1, visiting, diagnostics);
            code.append(pad).append("}\n");
        } else if (node.kind() == VisualLogicGraph.Kind.ACTION) {
            if (!ACTION.matcher(node.value()).matches()) diagnostics.add("Action is not one callable statement: " + node.value());
            else code.append(pad).append(node.value()).append('\n');
            for (String child : outgoing.getOrDefault(id, List.of()))
                emitCollapsed(child, nodes, outgoing, code, indent, visiting, diagnostics);
        } else diagnostics.add("Composite blocks may contain only condition and action nodes");
        visiting.remove(id);
    }

    private static Map<String,List<String>> outgoing(List<VisualLogicGraph.Edge> edges) {
        Map<String,List<String>> result = new HashMap<>();
        for (VisualLogicGraph.Edge edge : edges) result.computeIfAbsent(edge.from(), ignored -> new ArrayList<>()).add(edge.to());
        return result;
    }
    private static String blockBody(String source, int openingBrace) {
        int depth = 0;
        for (int i = openingBrace; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return source.substring(openingBrace + 1, i);
        }
        throw new IllegalArgumentException("Unclosed routine block");
    }
}
