package xyz.etworks.studio.app;

import javax.swing.*;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

/**
 * Platform-correct shortcuts: Cmd on macOS, Ctrl elsewhere. Every menu item, tooltip and the
 * Command Palette use these, so the hints always match what the keyboard actually does.
 */
final class Shortcuts {
    private static final boolean MAC = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("mac");

    private Shortcuts() {}

    static int menuMask() {
        try {
            return Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        } catch (UnsupportedOperationException headless) {
            return MAC ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK;
        }
    }

    /** Ctrl+key (Cmd+key on macOS). */
    static KeyStroke menu(int keyCode) { return KeyStroke.getKeyStroke(keyCode, menuMask()); }

    /** Ctrl+Shift+key (Cmd+Shift+key on macOS). */
    static KeyStroke menuShift(int keyCode) { return KeyStroke.getKeyStroke(keyCode, menuMask() | InputEvent.SHIFT_DOWN_MASK); }

    static KeyStroke plain(int keyCode) { return KeyStroke.getKeyStroke(keyCode, 0); }

    static KeyStroke shift(int keyCode) { return KeyStroke.getKeyStroke(keyCode, InputEvent.SHIFT_DOWN_MASK); }

    /** Human-readable label such as "Ctrl+Shift+P" or "⌘⇧P". */
    static String text(KeyStroke stroke) {
        if (stroke == null) return "";
        int modifiers = stroke.getModifiers();
        StringBuilder out = new StringBuilder();
        if (MAC) {
            if ((modifiers & InputEvent.CTRL_DOWN_MASK) != 0) out.append('⌃');
            if ((modifiers & InputEvent.ALT_DOWN_MASK) != 0) out.append('⌥');
            if ((modifiers & InputEvent.SHIFT_DOWN_MASK) != 0) out.append('⇧');
            if ((modifiers & InputEvent.META_DOWN_MASK) != 0) out.append('⌘');
            return out.append(KeyEvent.getKeyText(stroke.getKeyCode())).toString();
        }
        if ((modifiers & InputEvent.CTRL_DOWN_MASK) != 0) out.append("Ctrl+");
        if ((modifiers & InputEvent.ALT_DOWN_MASK) != 0) out.append("Alt+");
        if ((modifiers & InputEvent.SHIFT_DOWN_MASK) != 0) out.append("Shift+");
        if ((modifiers & InputEvent.META_DOWN_MASK) != 0) out.append("Meta+");
        return out.append(KeyEvent.getKeyText(stroke.getKeyCode())).toString();
    }

    /** Tooltip with a shortcut badge, e.g. "Save the current script (Ctrl+S)". */
    static String tip(String description, KeyStroke stroke) {
        String key = text(stroke);
        return key.isEmpty() ? description : description + "  (" + key + ")";
    }

    /** Label for "the menu key" in prose: "Ctrl" or "Cmd". */
    static String menuKeyName() { return MAC ? "Cmd" : "Ctrl"; }

    static boolean isMac() { return MAC; }
}
