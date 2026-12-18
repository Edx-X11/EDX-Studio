package xyz.etworks.studio.core;

public record StudioTheme(
    String name,
    String background,
    String surface,
    String accent,
    String orchid,
    String text
) {
    public static final StudioTheme ROSE_DARK = new StudioTheme(
        "E_DX Rose", "#18131D", "#261E2E", "#F472B6", "#C084FC", "#FDF7FA");

    public static final StudioTheme ROSE_DAWN = new StudioTheme(
        "Rose Dawn", "#FDF7FA", "#F5EBF0", "#BE185D", "#9A5AC4", "#18131D");
}
