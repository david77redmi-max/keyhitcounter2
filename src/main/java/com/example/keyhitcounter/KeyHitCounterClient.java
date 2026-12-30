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
private static void registerHud() {
        HudRenderCallback.EVENT.register((drawContext, tickCounter) -> {
            MinecraftClient client = MinecraftClient.getInstance();
            if (!hudEnabled || client.player == null || client.options.hudHidden) {
                return;
            }

            long now = System.currentTimeMillis();
            pruneClicks(lmbClicks, now);
            pruneClicks(rmbClicks, now);

            List<String> pressed = new ArrayList<>();
            if (client.options.forwardKey.isPressed()) pressed.add("W");
            if (client.options.leftKey.isPressed()) pressed.add("A");
            if (client.options.backKey.isPressed()) pressed.add("S");
            if (client.options.rightKey.isPressed()) pressed.add("D");
            if (client.options.jumpKey.isPressed()) pressed.add("SPACE");
            if (client.options.attackKey.isPressed()) pressed.add("LMB");
            if (client.options.useKey.isPressed()) pressed.add("RMB");

            int critPercent = hits == 0 ? 0 : Math.round((crits * 100.0F) / hits);
            String keysLine = "Клавиши: " + (pressed.isEmpty() ? "-" : String.join(" ", pressed));
            String statsLine = "Удары: " + hits + " | Криты: " + crits + " (" + critPercent + "%)";
            String cpsLine = "CPS LMB: " + lmbClicks.size() + " | RMB: " + rmbClicks.size();

            boolean inChat = client.currentScreen instanceof ChatScreen;
            if (inChat) {
                cpsLine += String.format(Locale.ROOT, " | x%.2f", scale);
            }

            int maxTextWidth = Math.max(
                    client.textRenderer.getWidth(keysLine),
                    Math.max(client.textRenderer.getWidth(statsLine), client.textRenderer.getWidth(cpsLine))
            );
            lastBaseWidth = maxTextWidth + PADDING * 2;
            lastBaseHeight = LINE_HEIGHT * 3 + PADDING * 2 - 2;

            double mouseX = client.mouse.getX() * client.getWindow().getScaledWidth() / Math.max(1, client.getWindow().getWidth());
            double mouseY = client.mouse.getY() * client.getWindow().getScaledHeight() / Math.max(1, client.getWindow().getHeight());
            boolean hovered = inChat && (dragging || isHovered(mouseX, mouseY));

            var matrices = drawContext.getMatrices();
            matrices.pushMatrix();
            matrices.translate(hudX, hudY);
            matrices.scale(scale, scale);

            int bgColor = hovered ? 0xA8181818 : 0x7A101010;
            int borderColor = hovered ? 0xFFFFD54F : 0x44FFFFFF;
            drawContext.fill(0, 0, lastBaseWidth, lastBaseHeight, bgColor);
            drawContext.fill(0, 0, lastBaseWidth, 1, borderColor);
            drawContext.fill(0, lastBaseHeight - 1, lastBaseWidth, lastBaseHeight, borderColor);
            drawContext.fill(0, 0, 1, lastBaseHeight, borderColor);
            drawContext.fill(lastBaseWidth - 1, 0, lastBaseWidth, lastBaseHeight, borderColor);

            drawContext.drawText(client.textRenderer, keysLine, PADDING, PADDING, 0xFFFFFFFF, true);
            drawContext.drawText(client.textRenderer, statsLine, PADDING, PADDING + LINE_HEIGHT, 0xFFFFD54F, true);
            drawContext.drawText(client.textRenderer, cpsLine, PADDING, PADDING + LINE_HEIGHT * 2, 0xFF80DEEA, true);

            matrices.popMatrix();
        });
    }

    private static boolean isHovered(double mouseX, double mouseY) {
        return mouseX >= hudX
                && mouseX <= hudX + lastBaseWidth * scale
                && mouseY >= hudY
                && mouseY <= hudY + lastBaseHeight * scale;
    }

    private static void pruneClicks(Deque<Long> queue, long now) {
        while (!queue.isEmpty() && now - queue.peekFirst() > 1000L) {
            queue.removeFirst();
        }
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static boolean isCrit(PlayerEntity player) {
return player.getAttackCooldownProgress(0.5F) > 0.9F
                && player.fallDistance > 0.0F
                && !player.isOnGround()
                && !player.isClimbing()
                && !player.isTouchingWater()
                && !player.hasStatusEffect(StatusEffects.BLINDNESS)
                && !player.hasVehicle()
                && !player.isSprinting();
    }

    private static void loadConfig() {
        if (!Files.exists(CONFIG_PATH)) {
            return;
        }
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(CONFIG_PATH)) {
            props.load(in);
            hudX = Float.parseFloat(props.getProperty("x", "6.0"));
            hudY = Float.parseFloat(props.getProperty("y", "6.0"));
            scale = clamp(Float.parseFloat(props.getProperty("scale", "1.00")), MIN_SCALE, MAX_SCALE);
            hudEnabled = Boolean.parseBoolean(props.getProperty("enabled", "true"));
        } catch (Exception ignored) {
        }
    }

    private static void saveConfig() {
        Properties props = new Properties();
        props.setProperty("x", String.format(Locale.ROOT, "%.1f", hudX));
        props.setProperty("y", String.format(Locale.ROOT, "%.1f", hudY));
        props.setProperty("scale", String.format(Locale.ROOT, "%.2f", scale));
        props.setProperty("enabled", Boolean.toString(hudEnabled));
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            try (OutputStream out = Files.newOutputStream(CONFIG_PATH)) {
                props.store(out, "Key & Hit Counter HUD position, scale and toggle");
            }
        } catch (Exception ignored) {
        }
    }
}
