package com.chaincannon.client;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

/**
 * The "Chain Cannon" key category. The four climbing keys are unbound by default and then follow the vanilla movement keys (forward, back,
 * sneak, jump), so nothing conflicts out of the box; bind one to climb with a different key. The details key (left Alt) shows the long tooltip.
 */
public final class ModKeys {
    public static final String CATEGORY = "key.categories.chaincannon";

    public static final KeyBinding CLIMB_UP = register("key.chaincannon.climb_up", GLFW.GLFW_KEY_UNKNOWN);
    public static final KeyBinding CLIMB_DOWN = register("key.chaincannon.climb_down", GLFW.GLFW_KEY_UNKNOWN);
    public static final KeyBinding HANG = register("key.chaincannon.hang", GLFW.GLFW_KEY_UNKNOWN);
    public static final KeyBinding RELEASE = register("key.chaincannon.release", GLFW.GLFW_KEY_UNKNOWN);
    /** Hold to hang on a chain line (unbound: the Use key, which then does not fire the cannon while a chain is in reach). */
    public static final KeyBinding GRAB = register("key.chaincannon.grab", GLFW.GLFW_KEY_UNKNOWN);
    /** Slide down a chain line (unbound: sneak + back, or back alone, as the config's slideKey says). */
    public static final KeyBinding SLIDE = register("key.chaincannon.slide", GLFW.GLFW_KEY_UNKNOWN);
    public static final KeyBinding DETAILS = register("key.chaincannon.details", GLFW.GLFW_KEY_LEFT_ALT);

    private ModKeys() {
    }

    private static KeyBinding register(String name, int key) {
        return KeyBindingHelper.registerKeyBinding(new KeyBinding(name, InputUtil.Type.KEYSYM, key, CATEGORY));
    }

    public static void init() {
    }

    /** Our binding if the player set one, otherwise the vanilla key it stands in for. */
    public static boolean held(KeyBinding own, KeyBinding vanilla) {
        return own.isUnbound() ? vanilla.isPressed() : own.isPressed();
    }

    /** Whether the details key is down, read straight from the keyboard (key states are not updated while a screen is open). */
    public static boolean detailsDown() {
        InputUtil.Key key = KeyBindingHelper.getBoundKeyOf(DETAILS);
        if (key.equals(InputUtil.UNKNOWN_KEY)) {
            return false;
        }
        long window = MinecraftClient.getInstance().getWindow().getHandle();
        if (key.getCategory() == InputUtil.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(window, key.getCode()) == GLFW.GLFW_PRESS;
        }
        return InputUtil.isKeyPressed(window, key.getCode());
    }
}
