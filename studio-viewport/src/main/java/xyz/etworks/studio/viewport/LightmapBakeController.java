package xyz.etworks.studio.viewport;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Runs CPU light baking asynchronously and hands completed atlases to the viewport. */
public final class LightmapBakeController {
    private final BakeryLightmapper baker;
    public LightmapBakeController() { this(new BakeryLightmapper()); }
    public LightmapBakeController(BakeryLightmapper baker) { this.baker = java.util.Objects.requireNonNull(baker); }

    public CompletableFuture<BakeryLightmapper.Result> bake(BakeryLightmapper.Settings settings,
            float[] sunDirection, float[] sunColor, float[] skyColor,
            IntConsumer progressPercent, Consumer<BakeryLightmapper.Result> apply) {
        java.util.Objects.requireNonNull(apply, "apply");
        return baker.bakeAsync(settings, sunDirection, sunColor, skyColor, progressPercent)
            .thenApply(result -> { apply.accept(result); return result; });
    }
}
