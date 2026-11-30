package com.skapclient;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.util.ActionResult;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public class SkapClient implements ClientModInitializer {
    public static final KeyBinding.Category CATEGORY = KeyBinding.Category.create(Identifier.of("skapclient", "main"));
    public static KeyBinding openKey, zoomKey;
    private static boolean pendingOpen = false;
    private static boolean wasDown = false;

    @Override
    public void onInitializeClient() {
        Config.load();
        Modules.init();

        openKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.skapclient.open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, CATEGORY));
        zoomKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.skapclient.zoom", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_C, CATEGORY));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommandManager.literal("skap").executes(ctx -> {
                    pendingOpen = true;
                    return 1;
                })));

        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Identifier.of("skapclient", "hud"),
                (context, tickCounter) -> Modules.renderHud(context, MinecraftClient.getInstance()));

        // Replace the vanilla crosshair when our Crosshair mod is on
        HudElementRegistry.replaceElement(VanillaHudElements.CROSSHAIR, vanilla -> (context, tickCounter) -> {
            if (!Modules.drawCrosshair(context, MinecraftClient.getInstance())) vanilla.render(context, tickCounter);
        });

        // Used by Reach and Combo
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClient()) Modules.onAttack(player, entity, hitResult);
            return ActionResult.PASS;
        });

        ClientLifecycleEvents.CLIENT_STOPPING.register(Modules::shutdown);

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            Modules.tick(client);
            while (openKey.wasPressed()) pendingOpen = true;

            if (client.getWindow() != null) {
                boolean down = GLFW.glfwGetKey(client.getWindow().getHandle(), GLFW.GLFW_KEY_K) == GLFW.GLFW_PRESS;
                if (down && !wasDown && client.currentScreen == null) pendingOpen = true;
                wasDown = down;
            }

            if (pendingOpen) {
                pendingOpen = false;
                if (client.currentScreen == null || client.currentScreen instanceof net.minecraft.client.gui.screen.ChatScreen) {
                    client.setScreen(new SkapScreen(null));
                }
            }
        });
    }
}
