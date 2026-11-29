package com.skapclient;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.math.Direction;
import org.lwjgl.glfw.GLFW;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class Modules {
    public static final List<SkapModule> ALL = new ArrayList<>();

    private static final Deque<Long> LEFT = new ArrayDeque<>(), RIGHT = new ArrayDeque<>();
    private static boolean lDown, rDown;

    public static void init() {
        ALL.clear();
        ALL.add(new Fps());
        ALL.add(new Cps());
        ALL.add(new Ping());
        ALL.add(new Coordinates());
        ALL.add(new Clock());
        ALL.add(new ToggleSprint());
        ALL.add(new ArmorStatus());
        ALL.add(new PotionEffects());
        ALL.add(new Keystrokes());
        ALL.add(new Zoom());
        loadFrom(Config.P);
    }

    public static void loadFrom(Properties p) {
        for (SkapModule m : ALL) {
            String k = "mod." + m.id + ".";
            try {
                m.enabled = Boolean.parseBoolean(p.getProperty(k + "enabled", String.valueOf(m.enabled)));
                m.x = Integer.parseInt(p.getProperty(k + "x", String.valueOf(m.x)));
                m.y = Integer.parseInt(p.getProperty(k + "y", String.valueOf(m.y)));
                m.color = Integer.parseInt(p.getProperty(k + "color", String.valueOf(m.color)));
                m.background = Boolean.parseBoolean(p.getProperty(k + "bg", String.valueOf(m.background)));
                m.shadow = Boolean.parseBoolean(p.getProperty(k + "shadow", String.valueOf(m.shadow)));
                for (String o : new ArrayList<>(m.opts.keySet())) {
                    m.opts.put(o, Boolean.parseBoolean(p.getProperty(k + "opt." + o, String.valueOf(m.opts.get(o)))));
                }
            } catch (Exception ignored) { }
        }
    }

    public static void saveTo(Properties p) {
        for (SkapModule m : ALL) {
            String k = "mod." + m.id + ".";
            p.setProperty(k + "enabled", String.valueOf(m.enabled));
            p.setProperty(k + "x", String.valueOf(m.x));
            p.setProperty(k + "y", String.valueOf(m.y));
            p.setProperty(k + "color", String.valueOf(m.color));
            p.setProperty(k + "bg", String.valueOf(m.background));
            p.setProperty(k + "shadow", String.valueOf(m.shadow));
            for (Map.Entry<String, Boolean> e : m.opts.entrySet()) p.setProperty(k + "opt." + e.getKey(), String.valueOf(e.getValue()));
        }
    }

    public static void tick(MinecraftClient mc) {
        for (SkapModule m : ALL) m.tick(mc);
    }

    public static void shutdown(MinecraftClient mc) {
        for (SkapModule m : ALL) if (m instanceof Zoom z) z.restore(mc);
    }

    private static void pollClicks(MinecraftClient mc) {
        long now = System.currentTimeMillis();
        boolean l = false, r = false;
        if (mc.getWindow() != null && mc.currentScreen == null) {
            long hnd = mc.getWindow().getHandle();
            l = GLFW.glfwGetMouseButton(hnd, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
            r = GLFW.glfwGetMouseButton(hnd, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
        }
        if (l && !lDown) LEFT.addLast(now);
        if (r && !rDown) RIGHT.addLast(now);
        lDown = l; rDown = r;
        while (!LEFT.isEmpty() && now - LEFT.peekFirst() > 1000) LEFT.pollFirst();
        while (!RIGHT.isEmpty() && now - RIGHT.peekFirst() > 1000) RIGHT.pollFirst();
    }

    public static void renderHud(DrawContext ctx, MinecraftClient mc) {
        pollClicks(mc);
        if (mc.options.hudHidden) return;
        for (SkapModule m : ALL) {
            if (!m.hud || !m.enabled) continue;
            int maxX = Math.max(0, mc.getWindow().getScaledWidth() - m.w);
            int maxY = Math.max(0, mc.getWindow().getScaledHeight() - m.h);
            if (m.x > maxX) m.x = maxX;
            if (m.y > maxY) m.y = maxY;
            m.render(ctx, mc, false);
        }
    }

    // ================= modules =================

    static final class Fps extends SkapModule {
        Fps() { super("fps", "FPS", "HUD", Items.REPEATER, "Shows your frames per second.", true, true, 4, 4); }
        @Override public List<String> lines(MinecraftClient mc) { return List.of("FPS: " + mc.getCurrentFps()); }
    }

    static final class Cps extends SkapModule {
        Cps() {
            super("cps", "CPS", "HUD", Items.IRON_SWORD, "Shows how many times per second you click.", true, true, 4, 18);
            opts.put("Show right click", true);
        }
        @Override public List<String> lines(MinecraftClient mc) {
            String s = "CPS: " + LEFT.size();
            if (opt("Show right click")) s += " | " + RIGHT.size();
            return List.of(s);
        }
    }

    static final class Ping extends SkapModule {
        Ping() { super("ping", "Ping", "HUD", Items.ENDER_PEARL, "Shows your latency to the server.", true, false, 4, 32); }
        @Override public List<String> lines(MinecraftClient mc) {
            int ms = 0;
            if (mc.player != null && mc.getNetworkHandler() != null) {
                PlayerListEntry e = mc.getNetworkHandler().getPlayerListEntry(mc.player.getUuid());
                if (e != null) ms = e.getLatency();
            }
            return List.of("Ping: " + ms + " ms");
        }
    }

    static final class Coordinates extends SkapModule {
        Coordinates() {
            super("coords", "Coordinates", "HUD", Items.COMPASS, "Shows your position and the direction you face.", true, true, 4, 46);
            opts.put("Show direction", true);
            opts.put("Show decimals", false);
        }
        @Override public List<String> lines(MinecraftClient mc) {
            double px = 0, py = 64, pz = 0;
            String dir = "North";
            if (mc.player != null) {
                px = mc.player.getX(); py = mc.player.getY(); pz = mc.player.getZ();
                String d = mc.player.getHorizontalFacing().asString();
                dir = d.substring(0, 1).toUpperCase() + d.substring(1);
            }
            String pos = opt("Show decimals")
                    ? String.format("XYZ: %.1f %.1f %.1f", px, py, pz)
                    : String.format("XYZ: %d %d %d", (int) Math.floor(px), (int) Math.floor(py), (int) Math.floor(pz));
            return opt("Show direction") ? List.of(pos, "Facing: " + dir) : List.of(pos);
        }
    }

    static final class Clock extends SkapModule {
        Clock() {
            super("clock", "Clock", "HUD", Items.CLOCK, "Shows your real-world time.", true, false, 4, 74);
            opts.put("24 hour", true);
            opts.put("Show seconds", false);
        }
        @Override public List<String> lines(MinecraftClient mc) {
            String pat = opt("24 hour") ? "HH:mm" : "hh:mm";
            if (opt("Show seconds")) pat += ":ss";
            if (!opt("24 hour")) pat += " a";
            return List.of(LocalTime.now().format(DateTimeFormatter.ofPattern(pat)));
        }
    }

    static final class ToggleSprint extends SkapModule {
        private boolean forced;
        ToggleSprint() { super("sprint", "Toggle sprint", "Mechanic", Items.LEATHER_BOOTS, "Sprints automatically while you walk forward.", true, false, 4, 88); }
        @Override public void tick(MinecraftClient mc) {
            if (mc.options == null) return;
            boolean go = enabled && mc.player != null && mc.currentScreen == null
                    && mc.options.forwardKey.isPressed() && !mc.player.isSneaking();
            if (go) { mc.options.sprintKey.setPressed(true); forced = true; }
            else if (forced) { mc.options.sprintKey.setPressed(false); forced = false; }
        }
        @Override public List<String> lines(MinecraftClient mc) {
            boolean sp = mc.player != null && mc.player.isSprinting();
            return List.of(sp ? "[Sprinting (Toggled)]" : "[Walking]");
        }
    }

    static final class ArmorStatus extends SkapModule {
        ArmorStatus() { super("armor", "Armor status", "HUD", Items.IRON_CHESTPLATE, "Shows your armor and how much durability is left.", true, true, 4, 104); }
        @Override public void render(DrawContext ctx, MinecraftClient mc, boolean editor) {
            EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
            List<ItemStack> items = new ArrayList<>();
            if (mc.player != null) {
                for (EquipmentSlot s : slots) {
                    ItemStack st = mc.player.getEquippedStack(s);
                    if (!st.isEmpty()) items.add(st);
                }
            }
            if (items.isEmpty() && editor) items.add(new ItemStack(Items.IRON_CHESTPLATE));
            if (items.isEmpty()) { w = 0; h = 0; return; }
            TextRenderer tr = mc.textRenderer;
            String[] t = new String[items.size()];
            int tw = 0;
            for (int i = 0; i < items.size(); i++) {
                ItemStack st = items.get(i);
                t[i] = st.isDamageable() ? Integer.toString(st.getMaxDamage() - st.getDamage()) : "";
                tw = Math.max(tw, tr.getWidth(t[i]));
            }
            w = 22 + tw + 4;
            h = items.size() * 18 + 2;
            if (background) ctx.fill(x, y, x + w, y + h, 0x70000000);
            int col = 0xFF000000 | colorOf(color);
            for (int i = 0; i < items.size(); i++) {
                ctx.drawItem(items.get(i), x + 3, y + 1 + i * 18);
                ctx.drawText(tr, t[i], x + 22, y + 5 + i * 18, col, shadow);
            }
        }
    }

    static final class PotionEffects extends SkapModule {
        PotionEffects() { super("potions", "Potion effects", "HUD", Items.POTION, "Lists your active potion effects and their time left.", true, false, 4, 176); }
        @Override public List<String> lines(MinecraftClient mc) {
            List<String> out = new ArrayList<>();
            if (mc.player == null) return out;
            for (StatusEffectInstance e : mc.player.getStatusEffects()) {
                String nm = e.getEffectType().value().getName().getString();
                if (e.getAmplifier() > 0) nm += " " + (e.getAmplifier() + 1);
                String time = "**:**";
                if (!e.isInfinite()) {
                    int s = e.getDuration() / 20;
                    time = String.format("%d:%02d", s / 60, s % 60);
                }
                out.add(nm + " " + time);
            }
            return out;
        }
    }

    static final class Keystrokes extends SkapModule {
        Keystrokes() {
            super("keys", "Keystrokes", "HUD", Items.STONE_BUTTON, "Shows the movement keys and mouse buttons you press.", true, true, 110, 4);
            opts.put("Show mouse buttons", true);
        }
        private void key(DrawContext ctx, TextRenderer tr, int kx, int ky, int kw, int kh, String label, boolean down) {
            ctx.fill(kx, ky, kx + kw, ky + kh, down ? (0xC0000000 | colorOf(color)) : 0x70000000);
            int tc = down ? 0xFF101010 : 0xFFFFFFFF;
            ctx.drawText(tr, label, kx + kw / 2 - tr.getWidth(label) / 2, ky + kh / 2 - 4, tc, false);
        }
        @Override public void render(DrawContext ctx, MinecraftClient mc, boolean editor) {
            TextRenderer tr = mc.textRenderer;
            boolean mouse = opt("Show mouse buttons");
            w = 64;
            h = mouse ? 76 : 58;
            key(ctx, tr, x + 22, y, 20, 20, "W", mc.options.forwardKey.isPressed());
            key(ctx, tr, x, y + 22, 20, 20, "A", mc.options.leftKey.isPressed());
            key(ctx, tr, x + 22, y + 22, 20, 20, "S", mc.options.backKey.isPressed());
            key(ctx, tr, x + 44, y + 22, 20, 20, "D", mc.options.rightKey.isPressed());
            key(ctx, tr, x, y + 44, 64, 14, "Space", mc.options.jumpKey.isPressed());
            if (mouse) {
                key(ctx, tr, x, y + 60, 31, 16, "LMB", lDown);
                key(ctx, tr, x + 33, y + 60, 31, 16, "RMB", rDown);
            }
        }
    }

    static final class Zoom extends SkapModule {
        private boolean zooming;
        private int original;
        Zoom() {
            super("zoom", "Zoom", "Mechanic", Items.SPYGLASS, "Hold the zoom key (C by default) to zoom in.", false, true, 0, 0);
            opts.put("Strong zoom", true);
        }
        @Override public void tick(MinecraftClient mc) {
            if (mc.options == null) return;
            boolean down = enabled && SkapClient.zoomKey != null && SkapClient.zoomKey.isPressed()
                    && mc.currentScreen == null && mc.player != null;
            if (down && !zooming) { original = mc.options.getFov().getValue(); zooming = true; }
            if (zooming) {
                int target = down ? (opt("Strong zoom") ? 30 : Math.max(30, original / 2)) : original;
                int cur = mc.options.getFov().getValue();
                int step = Math.max(1, Math.abs(target - cur) / 3);
                int next = cur < target ? Math.min(target, cur + step) : Math.max(target, cur - step);
                mc.options.getFov().setValue(next);
                if (!down && next == original) zooming = false;
            }
        }
        void restore(MinecraftClient mc) {
            if (zooming && mc.options != null) { mc.options.getFov().setValue(original); zooming = false; }
        }
    }
}
