package xyz.etworks.studio.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Registry behind the Command Palette ({@code Ctrl+Shift+P} / {@code Cmd+Shift+P}).
 *
 * <p>Matching is a deterministic fuzzy subsequence score: characters must appear in order,
 * with bonuses for word starts, consecutive runs and prefix hits. Recently run commands
 * float to the top of an empty query.</p>
 */
public final class CommandRegistry {
    public record Command(String id, String category, String title, String keybinding, String description, Runnable action) {
        public Command {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("Command id is required");
            if (title == null || title.isBlank()) throw new IllegalArgumentException("Command title is required");
            category = Objects.requireNonNullElse(category, "General");
            keybinding = Objects.requireNonNullElse(keybinding, "");
            description = Objects.requireNonNullElse(description, "");
            action = Objects.requireNonNullElse(action, () -> { });
        }

        /** Text shown and searched in the palette, e.g. {@code "File: Save"}. */
        public String label() { return category + ": " + title; }
    }

    public record Match(Command command, int score) {}

    private final Map<String, Command> commands = new LinkedHashMap<>();
    private final List<String> recent = new ArrayList<>();

    public synchronized void register(Command command) {
        Objects.requireNonNull(command, "command");
        commands.put(command.id(), command);
    }

    public void register(String id, String category, String title, String keybinding, String description, Runnable action) {
        register(new Command(id, category, title, keybinding, description, action));
    }

    public synchronized void unregisterCategory(String category) {
        commands.values().removeIf(command -> command.category().equals(category));
    }

    public synchronized List<Command> commands() { return List.copyOf(commands.values()); }

    public synchronized Optional<Command> find(String id) { return Optional.ofNullable(commands.get(id)); }

    /** Runs a command and remembers it for the empty-query ordering. Returns false when unknown. */
    public boolean run(String id) {
        Command command;
        synchronized (this) {
            command = commands.get(id);
            if (command == null) return false;
            recent.remove(id);
            recent.addFirst(id);
            while (recent.size() > 12) recent.removeLast();
        }
        command.action().run();
        return true;
    }

    public synchronized List<Match> search(String query, int limit) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<Match> matches = new ArrayList<>();
        int order = 0;
        for (Command command : commands.values()) {
            order++;
            if (q.isEmpty()) {
                int recency = recent.indexOf(command.id());
                int score = recency >= 0 ? 10_000 - recency : -order;
                matches.add(new Match(command, score));
                continue;
            }
            int titleScore = score(q, command.title().toLowerCase(Locale.ROOT));
            int score = Math.max(score(q, command.label().toLowerCase(Locale.ROOT)), titleScore > 0 ? titleScore + 5 : 0);
            if (!command.description().isEmpty()) {
                score = Math.max(score, score(q, command.description().toLowerCase(Locale.ROOT)) / 3);
            }
            if (score > 0) matches.add(new Match(command, score + (recent.contains(command.id()) ? 3 : 0)));
        }
        matches.sort(Comparator.comparingInt(Match::score).reversed());
        int max = limit <= 0 ? matches.size() : Math.min(limit, matches.size());
        return List.copyOf(matches.subList(0, max));
    }

    /** Fuzzy subsequence score; 0 means no match. */
    static int score(String query, String text) {
        if (query.isEmpty()) return 1;
        int qi = 0;
        int score = 0;
        int run = 0;
        int previous = -2;
        for (int ti = 0; ti < text.length() && qi < query.length(); ti++) {
            char qc = query.charAt(qi);
            if (qc == ' ') { qi++; ti--; continue; }
            if (text.charAt(ti) != qc) continue;
            int bonus = 1;
            boolean wordStart = ti == 0 || !Character.isLetterOrDigit(text.charAt(ti - 1));
            if (wordStart) bonus += 8;
            if (ti == previous + 1) {
                run++;
                bonus += 4 * run;
            } else {
                run = 0;
            }
            if (ti == qi) bonus += 3;
            score += bonus;
            previous = ti;
            qi++;
        }
        while (qi < query.length() && query.charAt(qi) == ' ') qi++;
        if (qi < query.length()) return 0;
        if (text.contains(query)) score += 20;
        return score;
    }
}
