package com.example.keyhitcounter;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

public class KeyHitCounterClient implements ClientModInitializer {
    private static final int PADDING = 4;
    private static final int LINE_HEIGHT = 11;
    private static final float MIN_SCALE = 0.10F;
    private static final float MAX_SCALE = 2.00F;
    private static final float SCALE_STEP = 0.01F;

    private static final Path CONFIG_PATH = FabricLoader.getInstance()
            .getConfigDir()
            .resolve("keyhitcounter.properties");

    private static final KeyBinding.Category MOD_CATEGORY =
            new KeyBinding.Category(Identifier.of("keyhitcounter", "main"));

    private static KeyBinding toggleHudKey;
    private static boolean hudEnabled = true;

    private static int hits = 0;
    private static int crits = 0;
    private static final Deque<Long> lmbClicks = new ArrayDeque<>();
    private static final Deque<Long> rmbClicks = new ArrayDeque<>();
    private static boolean wasAttackDown = false;
    private static boolean wasUseDown = false;

    private static float hudX = 6.0F;
    private static float hudY = 6.0F;
    private static float scale = 1.00F;

    private static boolean dragging = false;
    private static double dragOffsetX = 0.0;
    private static double dragOffsetY = 0.0;

    private static int lastBaseWidth = 140;
    private static int lastBaseHeight = 36;

    @Override
    public void onInitializeClient() {
        loadConfig();

        toggleHudKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.keyhitcounter.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_H,
                MOD_CATEGORY
        ));

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClient() && !player.isSpectator()) {
                hits++;
                if (isCrit(player)) {
                    crits++;
                }
            }
            return ActionResult.PASS;
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleHudKey.wasPressed()) {
                hudEnabled = !hudEnabled;
                dragging = false;
                saveConfig();
                if (client.player != null) {
                    client.player.sendMessage(
                            Text.literal(hudEnabled ? "HUD: ВКЛ" : "HUD: ВЫКЛ"),
                            true
                    );
                }
            }

            if (client.player == null) {
                wasAttackDown = false;
                wasUseDown = false;
                return;
            }
            long now = System.currentTimeMillis();
            boolean attackDown = client.options.attackKey.isPressed() && client.currentScreen == null;
boolean useDown = client.options.useKey.isPressed() && client.currentScreen == null;
            if (attackDown && !wasAttackDown) {
                lmbClicks.addLast(now);
            }
            if (useDown && !wasUseDown) {
                rmbClicks.addLast(now);
            }
            wasAttackDown = attackDown;
            wasUseDown = useDown;
            pruneClicks(lmbClicks, now);
            pruneClicks(rmbClicks, now);
        });

        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (!(screen instanceof ChatScreen)) {
                dragging = false;
                return;
            }

            ScreenMouseEvents.allowMouseClick(screen).register((s, click) -> {
                if (hudEnabled && click.button() == 0 && isHovered(click.x(), click.y())) {
                    dragging = true;
                    dragOffsetX = click.x() - hudX;
                    dragOffsetY = click.y() - hudY;
                    return false;
                }
                return true;
            });

            ScreenMouseEvents.allowMouseDrag(screen).register((s, click, deltaX, deltaY) -> {
                if (hudEnabled && dragging && click.button() == 0) {
                    hudX = clamp((float) (click.x() - dragOffsetX), 0.0F, Math.max(0.0F, scaledWidth - lastBaseWidth * scale));
                    hudY = clamp((float) (click.y() - dragOffsetY), 0.0F, Math.max(0.0F, scaledHeight - lastBaseHeight * scale));
                    return false;
                }
                return true;
            });

            ScreenMouseEvents.allowMouseRelease(screen).register((s, click) -> {
                if (dragging && click.button() == 0) {
                    dragging = false;
                    saveConfig();
                    return false;
                }
                return true;
            });

            ScreenMouseEvents.allowMouseScroll(screen).register((s, mouseX, mouseY, horizontalAmount, verticalAmount) -> {
                if (hudEnabled && isHovered(mouseX, mouseY) && verticalAmount != 0.0) {
                    float dir = verticalAmount > 0.0 ? 1.0F : -1.0F;
                    scale = Math.round(clamp(scale + dir * SCALE_STEP, MIN_SCALE, MAX_SCALE) * 100.0F) / 100.0F;
                    hudX = clamp(hudX, 0.0F, Math.max(0.0F, scaledWidth - lastBaseWidth * scale));
                    hudY = clamp(hudY, 0.0F, Math.max(0.0F, scaledHeight - lastBaseHeight * scale));
                    saveConfig();
                    return false;
                }
                return true;
            });
        });

        registerHud();
    }
