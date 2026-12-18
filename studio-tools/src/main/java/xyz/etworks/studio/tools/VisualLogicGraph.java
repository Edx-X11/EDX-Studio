package xyz.etworks.studio.tools;

import java.util.*;

/** Directed, acyclic visual logic graph with reversible composite grouping. */
public final class VisualLogicGraph {
    public enum Kind { EVENT, CONDITION, ACTION, COMPOSITE }
    public enum Event { INTERACT, ROUTINE_TICK, SENSE }
    public record Edge(String from, String to) {}
    public record Node(String id, Kind kind, String value, int x, int y,
                       List<Node> collapsedNodes, List<Edge> collapsedEdges) {
        public Node {
            Objects.requireNonNull(id); Objects.requireNonNull(kind); Objects.requireNonNull(value);
            collapsedNodes = List.copyOf(collapsedNodes);
            collapsedEdges = List.copyOf(collapsedEdges);
        }
    }

    private final LinkedHashMap<String, Node> nodes = new LinkedHashMap<>();
    private final LinkedHashSet<Edge> edges = new LinkedHashSet<>();

    public synchronized String addEvent(Event event, int x, int y) {
        return add(Kind.EVENT, Objects.requireNonNull(event).name().toLowerCase(Locale.ROOT), x, y);
    }
    public synchronized String addCondition(String expression, int x, int y) {
        return add(Kind.CONDITION, expression, x, y);
    }
    public synchronized String addAction(String statement, int x, int y) {
        return add(Kind.ACTION, statement, x, y);
    }
    private String add(Kind kind, String value, int x, int y) {
        validateValue(value);
        String id = UUID.randomUUID().toString();
        nodes.put(id, new Node(id, kind, value.trim(), x, y, List.of(), List.of()));
        return id;
    }
    public synchronized void update(String id, String value) {
        Node old = require(id); validateValue(value);
        nodes.put(id, new Node(id, old.kind(), value.trim(), old.x(), old.y(), old.collapsedNodes(), old.collapsedEdges()));
    }
    public synchronized void move(String id, int x, int y) {
        Node old = require(id);
        nodes.put(id, new Node(id, old.kind(), old.value(), x, y, old.collapsedNodes(), old.collapsedEdges()));
    }
    public synchronized void connect(String from, String to) {
        require(from); require(to);
        if (from.equals(to)) throw new IllegalArgumentException("A node cannot connect to itself");
        Edge edge = new Edge(from, to);
        if (!edges.add(edge)) return;
        if (hasCycle()) { edges.remove(edge); throw new IllegalArgumentException("Logic graph connections must be acyclic"); }
    }
    public synchronized void remove(String id) {
        require(id); nodes.remove(id);
        edges.removeIf(e -> e.from().equals(id) || e.to().equals(id));
    }

    public synchronized String collapse(Collection<String> selected, String name, int x, int y) {
        if (selected == null || selected.size() < 2) throw new IllegalArgumentException("Select at least two nodes to create a composite");
        validateValue(name);
        Set<String> ids = new LinkedHashSet<>(selected);
        ids.forEach(this::require);
        List<Node> children = ids.stream().map(nodes::get)
            .sorted(Comparator.comparingInt(Node::y).thenComparingInt(Node::x)).toList();
        List<Edge> internal = edges.stream().filter(e -> ids.contains(e.from()) && ids.contains(e.to())).toList();
        String compositeId = UUID.randomUUID().toString();
        Node composite = new Node(compositeId, Kind.COMPOSITE, name.trim(), x, y, children, internal);
        List<Edge> rewritten = new ArrayList<>();
        for (Edge edge : edges) {
            boolean from = ids.contains(edge.from()), to = ids.contains(edge.to());
            if (from && to) continue;
            rewritten.add(new Edge(from ? compositeId : edge.from(), to ? compositeId : edge.to()));
        }
        ids.forEach(nodes::remove);
        nodes.put(compositeId, composite);
        edges.clear(); edges.addAll(rewritten);
        return compositeId;
    }

    public synchronized void expand(String compositeId) {
        Node composite = require(compositeId);
        if (composite.kind() != Kind.COMPOSITE) throw new IllegalArgumentException("Node is not a composite");
        List<Edge> incoming = edges.stream().filter(e -> e.to().equals(compositeId)).toList();
        List<Edge> outgoing = edges.stream().filter(e -> e.from().equals(compositeId)).toList();
        edges.removeIf(e -> e.from().equals(compositeId) || e.to().equals(compositeId));
        nodes.remove(compositeId);
        composite.collapsedNodes().forEach(n -> nodes.put(n.id(), n));
        edges.addAll(composite.collapsedEdges());
        String first = composite.collapsedNodes().stream().filter(n -> composite.collapsedEdges().stream().noneMatch(e -> e.to().equals(n.id())))
            .map(Node::id).findFirst().orElse(composite.collapsedNodes().getFirst().id());
        String last = composite.collapsedNodes().stream().filter(n -> composite.collapsedEdges().stream().noneMatch(e -> e.from().equals(n.id())))
            .map(Node::id).findFirst().orElse(composite.collapsedNodes().getLast().id());
        incoming.forEach(e -> edges.add(new Edge(e.from(), first)));
        outgoing.forEach(e -> edges.add(new Edge(last, e.to())));
    }

    public synchronized List<Node> nodes() { return List.copyOf(nodes.values()); }
    public synchronized List<Edge> edges() { return List.copyOf(edges); }
    public synchronized Node node(String id) { return require(id); }
    public synchronized void clear() { nodes.clear(); edges.clear(); }

    private Node require(String id) {
        Node node = nodes.get(id);
        if (node == null) throw new IllegalArgumentException("Unknown visual-logic node: " + id);
        return node;
    }
    private boolean hasCycle() {
        Set<String> visited = new HashSet<>(), active = new HashSet<>();
        for (String id : nodes.keySet()) if (visit(id, visited, active)) return true;
        return false;
    }
    private boolean visit(String id, Set<String> visited, Set<String> active) {
        if (active.contains(id)) return true;
        if (!visited.add(id)) return false;
        active.add(id);
        for (Edge edge : edges) if (edge.from().equals(id) && visit(edge.to(), visited, active)) return true;
        active.remove(id);
        return false;
    }
    private static void validateValue(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Node content is required");
        if (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0 || value.indexOf('{') >= 0 || value.indexOf('}') >= 0)
            throw new IllegalArgumentException("Node content must be a single statement without braces");
    }
}
