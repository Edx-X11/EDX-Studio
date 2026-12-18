package xyz.etworks.studio.tools;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class VisualLogicGraphTest {
    @Test void compositeCollapseAndExpandPreserveGraphConnections() {
        var graph = new VisualLogicGraph();
        String event = graph.addEvent(VisualLogicGraph.Event.INTERACT, 10, 10);
        String condition = graph.addCondition("nearby(\"anvil\")", 10, 100);
        String action = graph.addAction("mobsi.interact(\"anvil\")", 10, 200);
        graph.connect(event, condition); graph.connect(condition, action);
        String composite = graph.collapse(List.of(condition, action), "Anvil interaction", 100, 100);
        assertEquals(2, graph.nodes().size());
        assertEquals(VisualLogicGraph.Kind.COMPOSITE, graph.node(composite).kind());
        assertEquals(List.of(new VisualLogicGraph.Edge(event, composite)), graph.edges());
        graph.expand(composite);
        assertEquals(3, graph.nodes().size());
        assertTrue(graph.edges().contains(new VisualLogicGraph.Edge(event, condition)));
        assertTrue(graph.edges().contains(new VisualLogicGraph.Edge(condition, action)));
    }

    @Test void emitsAndImportsEventConditionAndActionCode() {
        var graph = new VisualLogicGraph();
        String event = graph.addEvent(VisualLogicGraph.Event.ROUTINE_TICK, 10, 10);
        String condition = graph.addCondition("is_day()", 10, 100);
        String action = graph.addAction("villager.go_to(\"forge\")", 10, 200);
        graph.connect(event, condition); graph.connect(condition, action);
        var emitter = new RbiCodeEmitter();
        var emitted = emitter.emit(graph, "blacksmith");
        assertTrue(emitted.valid(), () -> emitted.diagnostics().toString());
        assertTrue(emitted.source().contains("behavior blacksmith"));
        assertTrue(emitted.source().contains("state idle"));
        assertTrue(emitted.source().contains("routine on_routine_tick"));
        assertTrue(emitted.source().contains("if is_day()"));
        assertTrue(emitted.source().contains("villager.go_to"));

        var imported = emitter.parse(emitted.source());
        assertEquals(3, imported.nodes().size());
        assertEquals(2, imported.edges().size());
        assertTrue(emitter.emit(imported, "blacksmith").source().contains("villager.go_to"));
    }

    @Test void rejectsCyclesAndInvalidCompositeSelection() {
        var graph = new VisualLogicGraph();
        String a = graph.addAction("first()", 0, 0);
        String b = graph.addAction("second()", 0, 10);
        graph.connect(a, b);
        assertThrows(IllegalArgumentException.class, () -> graph.connect(b, a));
        assertThrows(IllegalArgumentException.class, () -> graph.collapse(List.of(a), "single", 0, 0));
    }
}
