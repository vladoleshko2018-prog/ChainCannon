package com.chaincannon.client;

import com.chaincannon.config.CannonConfig;
import com.chaincannon.line.LineData;
import com.chaincannon.line.LineGeometry;
import com.chaincannon.line.Mantle;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/**
 * One-time key hints ({@code keyHints}), shown in the HUD above the hotbar for a few seconds: the climb keys the first time a chain line is
 * grabbed, the slide key the first time a steep one is, the pull-up the first time the hands near a top end. The keys shown are the player's own
 * bindings. Hints already shown are listed in {@code config/chaincannon-hints.txt} (delete it to see them again).
 */
public final class KeyHints {
    private static final int SHOW_TICKS = 120;
    private static @Nullable Set<String> shown;
    private static @Nullable Text current;
    private static int left;

    private KeyHints() {
    }

    public static void tick(MinecraftClient client) {
        if (left > 0) {
            left--;
            return;
        }
        current = null;
        if (client.player == null || !CannonConfig.get().keyHints) {
            return;
        }
        ClientLines.Ride ride = ClientLines.ride(client.player);
        LineData line = ride == null ? null : ClientLines.line(ride.line);
        if (line == null) {
            return;
        }
        CannonConfig config = CannonConfig.get();
        if (show("climb")) {
            display(Text.translatable("hint.chaincannon.climb", key(ModKeys.CLIMB_UP, client.options.forwardKey), key(ModKeys.CLIMB_DOWN, client.options.backKey),
                    key(ModKeys.RELEASE, client.options.jumpKey)));
            return;
        }
        if (Math.abs(LineGeometry.tangent(line.a(), line.b(), line.sag(), ride.t).y) > 0.25 && show("slide")) {
            Text slide = !ModKeys.SLIDE.isUnbound() ? ModKeys.SLIDE.getBoundKeyLocalizedText()
                    : "back_only".equals(config.slideKey) ? key(ModKeys.CLIMB_DOWN, client.options.backKey)
                    : Text.translatable("hint.chaincannon.slide_keys_sneak_back", key(ModKeys.HANG, client.options.sneakKey), key(ModKeys.CLIMB_DOWN, client.options.backKey));
            display(Text.translatable("hint.chaincannon.slide", slide));
            return;
        }
        if (!config.mantleOff() && Mantle.topEnd(line.a(), line.b(), line.sag(), ride.t, config.mantleReach + 2.0) != 0 && show("mantle")) {
            display(config.mantleOnJump() ? Text.translatable("hint.chaincannon.mantle_jump", key(ModKeys.RELEASE, client.options.jumpKey))
                    : Text.translatable("hint.chaincannon.mantle_auto"));
        }
    }

    public static void draw(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (current == null || left <= 0 || client.options.hudHidden) {
            return;
        }
        float alpha = MathHelper.clamp(Math.min(left, SHOW_TICKS - left) / 10.0f, 0.0f, 1.0f);
        int a = Math.max(8, (int) (alpha * 255));
        int width = client.textRenderer.getWidth(current);
        int x = (context.getScaledWindowWidth() - width) / 2;
        int y = context.getScaledWindowHeight() - 92;
        context.fill(x - 4, y - 3, x + width + 4, y + 11, (int) (alpha * 0x90) << 24);
        context.drawTextWithShadow(client.textRenderer, current, x, y, (a << 24) | 0xF0E0A0);
    }

    private static void display(Text text) {
        current = text;
        left = SHOW_TICKS;
    }

    /** Our binding if the player set one, otherwise the vanilla key it stands in for. */
    private static Text key(KeyBinding own, KeyBinding vanilla) {
        return (own.isUnbound() ? vanilla : own).getBoundKeyLocalizedText();
    }

    /** True (and remembered) the first time a hint is asked for. */
    private static boolean show(String id) {
        Set<String> seen = seen();
        if (seen.contains(id)) {
            return false;
        }
        seen.add(id);
        try {
            Files.writeString(file(), String.join("\n", seen) + "\n", StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // the hint may show again next time: harmless
        }
        return true;
    }

    private static Set<String> seen() {
        if (shown == null) {
            shown = new HashSet<>();
            try {
                if (Files.exists(file())) {
                    for (String line : Files.readAllLines(file(), StandardCharsets.UTF_8)) {
                        if (!line.isBlank()) {
                            shown.add(line.trim());
                        }
                    }
                }
            } catch (IOException ignored) {
                // unreadable: show the hints again
            }
        }
        return shown;
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("chaincannon-hints.txt");
    }
}
