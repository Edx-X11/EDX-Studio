package xyz.etworks.studio.core;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CommandRegistryTest {
    private CommandRegistry sample(List<String> ran) {
        CommandRegistry registry = new CommandRegistry();
        registry.register("file.save", "File", "Save", "Ctrl+S", "Save the current script", () -> ran.add("save"));
        registry.register("file.saveAs", "File", "Save As", "Ctrl+Shift+S", "", () -> ran.add("saveAs"));
        registry.register("file.pack", "File", "Pack .rbicrate", "", "Package the project", () -> ran.add("pack"));
        registry.register("world.bake", "World", "Bake GI Lightmaps", "", "Draft, High or Ultra preset", () -> ran.add("bake"));
        registry.register("workspace.CODE_AI", "Workspace", "Code & AI", "Ctrl+1", "", () -> ran.add("code"));
        registry.register("view.theme", "Settings", "Toggle Rose Dawn / E_DX Rose Theme", "", "", () -> ran.add("theme"));
        return registry;
    }

    @Test void fuzzyMatchesAbbreviationsAndRanksBestFirst() {
        CommandRegistry registry = sample(new ArrayList<>());
        assertEquals("file.save", registry.search("save", 10).getFirst().command().id());
        assertEquals("file.pack", registry.search("rbicrate", 10).getFirst().command().id());
        assertEquals("world.bake", registry.search("bgl", 10).getFirst().command().id(), "initials of Bake GI Lightmaps");
        assertEquals("view.theme", registry.search("rose dawn", 10).getFirst().command().id());
        assertEquals("world.bake", registry.search("ultra", 10).getFirst().command().id(), "descriptions are searchable");
        assertTrue(registry.search("zzqx", 10).isEmpty());
        assertEquals(2, registry.search("", 2).size());
    }

    @Test void runningACommandMovesItToTheTopOfAnEmptySearch() {
        List<String> ran = new ArrayList<>();
        CommandRegistry registry = sample(ran);
        assertEquals("file.save", registry.search("", 10).getFirst().command().id());
        assertTrue(registry.run("world.bake"));
        assertEquals(List.of("bake"), ran);
        assertEquals("world.bake", registry.search("", 10).getFirst().command().id());
        assertFalse(registry.run("missing.command"));
    }

    @Test void categoriesCanBeReplacedWhenTheProfileChanges() {
        CommandRegistry registry = sample(new ArrayList<>());
        registry.unregisterCategory("Workspace");
        assertTrue(registry.find("workspace.CODE_AI").isEmpty());
        assertEquals(5, registry.commands().size());
        assertThrows(IllegalArgumentException.class, () -> registry.register("", "File", "x", "", "", null));
        assertEquals("File: Save", registry.find("file.save").orElseThrow().label());
    }

    @Test void scoreRequiresCharactersInOrder() {
        assertTrue(CommandRegistry.score("sv", "file: save") > 0);
        assertEquals(0, CommandRegistry.score("vs", "file: save"));
        assertTrue(CommandRegistry.score("save", "file: save") > CommandRegistry.score("save", "file: some other value"));
    }
}
