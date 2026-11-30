package com.skapclient;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.hit.EntityHitResult;
import org.lwjgl.glfw.GLFW;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class Modules {
    public static final List<SkapModule> ALL = new ArrayList<>();

    private static final Deque<Long> LEFT = new ArrayDeque<>(), RIGHT = new ArrayDeque<>();
    private static boolean lDown, rDown;
    private static Crosshair CROSSHAIR;
    private static double lastReach = -1;
    private static long lastReachAt;
    private static int combo, bestCombo;
    private static long lastComboAt;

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
        CROSSHAIR = new Crosshair();
        ALL.add(CROSSHAIR);
        ALL.add(new Fullbright());
        ALL.add(new Speed());
        ALL.add(new Reach());
        ALL.add(new Combo());
        ALL.add(new Memory());
        ALL.add(new ItemCounter());
        ALL.add(new ServerAddress());
        boolean migrated = !"2".equals(Config.P.getProperty("layout"));
        loadFrom(Config.P);
        if (migrated) {
            for (SkapModule m : ALL) if (m instanceof ArmorStatus) m.resetPosition();
            Config.save();
        }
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
            } catch (Exception ignored) { }
            for (SkapModule.Setting s : m.settings.values()) {
                String v = p.getProperty(k + "opt." + s.name);
                if (v != null) s.load(v);
            }
            for (SkapModule.Setting s : m.common.values()) {
                String v = p.getProperty(k + "common." + s.name);
                if (v != null) s.load(v);
            }
        }
    }

    public static void saveTo(Properties p) {
        p.setProperty("layout", "2");
        for (SkapModule m : ALL) {
            String k = "mod." + m.id + ".";
            p.setProperty(k + "enabled", String.valueOf(m.enabled));
            p.setProperty(k + "x", String.valueOf(m.x));
            p.setProperty(k + "y", String.valueOf(m.y));
            p.setProperty(k + "color", String.valueOf(m.color));
            p.setProperty(k + "bg", String.valueOf(m.background));
            p.setProperty(k + "shadow", String.valueOf(m.shadow));
            for (SkapModule.Setting s : m.settings.values()) p.setProperty(k + "opt." + s.name, s.raw());
            for (SkapModule.Setting s : m.common.values()) p.setProperty(k + "common." + s.name, s.raw());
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
        int sw = mc.getWindow().getScaledWidth(), sh = mc.getWindow().getScaledHeight();
        for (SkapModule m : ALL) {
            if (!m.hud || !m.enabled) continue;
            m.resolveDefault(sw, sh);
            int maxX = Math.max(0, sw - m.w);
            int maxY = Math.max(0, sh - m.h);
            if (m.x > maxX) m.x = maxX;
            if (m.y > maxY) m.y = maxY;
            m.render(ctx, mc, false);
        }
    }

    /** Called by the attack event (client side only). */
    public static void onAttack(PlayerEntity player, Entity entity, EntityHitResult hit) {
        long now = System.currentTimeMillis();
        if (hit != null) { lastReach = player.getEyePos().distanceTo(hit.getPos()); lastReachAt = now; }
        if (entity instanceof LivingEntity) {
            combo++;
            if (combo > bestCombo) bestCombo = combo;
            lastComboAt = now;
        }
    }

    /** Draws our crosshair. Returns false when the vanilla one should be drawn instead. */
    public static boolean drawCrosshair(DrawContext ctx, MinecraftClient mc) {
        if (CROSSHAIR == null || !CROSSHAIR.enabled) return false;
        CROSSHAIR.renderCrosshair(ctx, mc);
        return true;
    }

    private static int mix(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int r = 0;
        for (int s = 24; s >= 0; s -= 8) {
            int x = (a >>> s) & 255, y = (b >>> s) & 255;
            r |= ((int) (x + (y - x) * t) & 255) << s;
        }
        return r;
    }

    // ================= modules =================

    static final class Fps extends SkapModule {
        Fps() {
            super("fps", "FPS", "HUD", Items.REPEATER, "Shows your frames per second.", true, true, 4, 4);
            choice("Format", 0, "FPS: 120", "120 FPS");
            bool("Color by performance", false);
        }
        @Override public List<String> lines(MinecraftClient mc) {
            int f = mc.getCurrentFps();
            return List.of(pick("Format") == 0 ? "FPS: " + f : f + " FPS");
        }
        @Override public int colorOverride(MinecraftClient mc) {
            if (!opt("Color by performance")) return -1;
            int f = mc.getCurrentFps();
            return f >= 120 ? 0x55FF55 : f >= 60 ? 0xFFFF55 : 0xFF5555;
        }
    }

    static final class Cps extends SkapModule {
        Cps() {
            super("cps", "CPS", "HUD", Items.IRON_SWORD, "Shows how many times per second you click.", true, true, 4, 18);
            bool("Show right click", true);
            bool("Show label", true);
            choice("Separator", 0, " | ", " / ", " - ");
        }
        @Override public List<String> lines(MinecraftClient mc) {
            String sep = settings.get("Separator").choices[pick("Separator")];
            String s = (opt("Show label") ? "CPS: " : "") + LEFT.size();
            if (opt("Show right click")) s += sep + RIGHT.size();
            return List.of(s);
        }
    }

    static final class Ping extends SkapModule {
        Ping() {
            super("ping", "Ping", "HUD", Items.ENDER_PEARL, "Shows your latency to the server.", true, false, 4, 32);
            bool("Show label", true);
            bool("Color by ping", false);
        }
        private int ms(MinecraftClient mc) {
            if (mc.player != null && mc.getNetworkHandler() != null) {
                PlayerListEntry e = mc.getNetworkHandler().getPlayerListEntry(mc.player.getUuid());
                if (e != null) return e.getLatency();
            }
            return 0;
        }
        @Override public List<String> lines(MinecraftClient mc) {
            return List.of((opt("Show label") ? "Ping: " : "") + ms(mc) + " ms");
        }
        @Override public int colorOverride(MinecraftClient mc) {
            if (!opt("Color by ping")) return -1;
            int p = ms(mc);
            return p < 60 ? 0x55FF55 : p < 150 ? 0xFFFF55 : 0xFF5555;
        }
    }

    static final class Coordinates extends SkapModule {
        Coordinates() {
            super("coords", "Coordinates", "HUD", Items.COMPASS, "Shows your position and the direction you face.", true, true, 4, 46);
            bool("Show direction", true);
            choice("Direction format", 0, "Full", "Short");
            bool("One line", false);
            bool("Show decimals", false);
            slider("Decimal places", 1, 1, 3, 1, "");
        }
        @Override public List<String> lines(MinecraftClient mc) {
            double px = 0, py = 64, pz = 0;
            String dir = "North";
            if (mc.player != null) {
                px = mc.player.getX(); py = mc.player.getY(); pz = mc.player.getZ();
                String d = mc.player.getHorizontalFacing().asString();
                dir = d.substring(0, 1).toUpperCase() + d.substring(1);
            }
            if (pick("Direction format") == 1) dir = dir.substring(0, 1);
            String pos;
            if (opt("Show decimals")) {
                String f = "%." + Math.round(num("Decimal places")) + "f";
                pos = String.format(Locale.ROOT, "XYZ: " + f + " " + f + " " + f, px, py, pz);
            } else {
                pos = String.format(Locale.ROOT, "XYZ: %d %d %d", (int) Math.floor(px), (int) Math.floor(py), (int) Math.floor(pz));
            }
            if (!opt("Show direction")) return List.of(pos);
            return opt("One line") ? List.of(pos + "  " + dir) : List.of(pos, "Facing: " + dir);
        }
    }

    static final class Clock extends SkapModule {
        Clock() {
            super("clock", "Clock", "HUD", Items.CLOCK, "Shows your real-world time.", true, false, 4, 74);
            bool("24 hour", true);
            bool("Show seconds", false);
            bool("Show date", false);
            choice("Date format", 0, "2026-11-29", "29/11/2026", "11/29");
        }
        @Override public List<String> lines(MinecraftClient mc) {
            String pat = opt("24 hour") ? "HH:mm" : "hh:mm";
            if (opt("Show seconds")) pat += ":ss";
            if (!opt("24 hour")) pat += " a";
            String t = LocalTime.now().format(DateTimeFormatter.ofPattern(pat));
            if (!opt("Show date")) return List.of(t);
            String df = new String[]{"yyyy-MM-dd", "dd/MM/yyyy", "MM/dd"}[pick("Date format")];
            return List.of(t, LocalDate.now().format(DateTimeFormatter.ofPattern(df)));
        }
    }

    static final class ToggleSprint extends SkapModule {
        private boolean forced;
        ToggleSprint() {
            super("sprint", "Toggle sprint", "Mechanic", Items.LEATHER_BOOTS, "Sprints automatically while you walk forward.", true, false, 4, 88);
            bool("Show status text", true);
            bool("Show walking state", true);
            bool("Brackets", true);
        }
        @Override public void tick(MinecraftClient mc) {
            if (mc.options == null) return;
            boolean go = enabled && mc.player != null && mc.currentScreen == null
                    && mc.options.forwardKey.isPressed() && !mc.player.isSneaking();
            if (go) { mc.options.sprintKey.setPressed(true); forced = true; }
            else if (forced) { mc.options.sprintKey.setPressed(false); forced = false; }
        }
        @Override public List<String> lines(MinecraftClient mc) {
            boolean sp = mc.player != null && mc.player.isSprinting();
            if (!opt("Show status text")) return List.of();
            if (!sp && !opt("Show walking state")) return List.of();
            String s = sp ? "Sprinting (Toggled)" : "Walking";
            return List.of(opt("Brackets") ? "[" + s + "]" : s);
        }
    }

    /** Armor in four fixed slots: helmet, chestplate, leggings, boots. A missing piece leaves a gap. */
    static final class ArmorStatus extends SkapModule {
        ArmorStatus() {
            super("armor", "Armor status", "HUD", Items.IRON_CHESTPLATE, "Shows your armor and how much durability is left. Each piece keeps its own slot.", true, true, -1, -1);
            w = 52; h = 74;
            bool("Show durability", true);
            bool("Show percentage", false);
            bool("Durability colors", true);
            bool("Show empty slots", false);
        }
        @Override public void render(DrawContext ctx, MinecraftClient mc, boolean editor) {
            EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
            TextRenderer tr = mc.textRenderer;
            w = 52; h = 74;
            box(ctx, x, y, w, h);
            for (int i = 0; i < 4; i++) {
                int yy = y + 1 + i * 18;
                ItemStack st = mc.player != null ? mc.player.getEquippedStack(slots[i]) : ItemStack.EMPTY;
                if (st.isEmpty()) {
                    if (editor || opt("Show empty slots")) ctx.fill(x + w - 19, yy, x + w - 3, yy + 16, 0x30FFFFFF);
                    continue;
                }
                ctx.drawItem(st, x + w - 19, yy);
                if (!opt("Show durability") || !st.isDamageable()) continue;
                int left = st.getMaxDamage() - st.getDamage();
                int pct = Math.round(100f * left / st.getMaxDamage());
                String t = opt("Show percentage") ? pct + "%" : Integer.toString(left);
                int col = opt("Durability colors")
                        ? (pct >= 60 ? 0x55FF55 : pct >= 30 ? 0xFFFF55 : 0xFF5555)
                        : colorOf(color);
                ctx.drawText(tr, t, x + w - 22 - tr.getWidth(t), yy + 4, 0xFF000000 | col, shadow);
            }
        }
    }

    static final class PotionEffects extends SkapModule {
        private static final String[] ROMAN = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        PotionEffects() {
            super("potions", "Potion effects", "HUD", Items.POTION, "Lists your active potion effects and their time left.", true, false, 4, 176);
            bool("Show duration", true);
            bool("Show level", true);
            bool("Roman numerals", true);
            bool("Hide ambient effects", false);
            choice("Sort", 0, "Time left", "Name");
        }
        private static int left(StatusEffectInstance e) { return e.isInfinite() ? Integer.MAX_VALUE : e.getDuration(); }
        private static String name(StatusEffectInstance e) { return e.getEffectType().value().getName().getString(); }
        @Override public List<String> lines(MinecraftClient mc) {
            List<String> out = new ArrayList<>();
            if (mc.player == null) return out;
            List<StatusEffectInstance> list = new ArrayList<>(mc.player.getStatusEffects());
            list.removeIf(e -> e.isAmbient() && e.getDuration() > 900_000_000);
            if (opt("Hide ambient effects")) list.removeIf(StatusEffectInstance::isAmbient);
            if (pick("Sort") == 0) list.sort(Comparator.comparingInt(PotionEffects::left));
            else list.sort(Comparator.comparing(PotionEffects::name));
            for (StatusEffectInstance e : list) {
                String nm = name(e);
                int lvl = e.getAmplifier() + 1;
                if (opt("Show level") && lvl > 1) nm += " " + (opt("Roman numerals") && lvl < ROMAN.length ? ROMAN[lvl] : String.valueOf(lvl));
                if (opt("Show duration")) {
                    String time = "**:**";
                    if (!e.isInfinite()) {
                        int s = e.getDuration() / 20;
                        time = String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
                    }
                    nm += " " + time;
                }
                out.add(nm);
            }
            return out;
        }
    }

    static final class Keystrokes extends SkapModule {
        private final float[] fade = new float[7];
        private long lastNs = System.nanoTime();
        Keystrokes() {
            super("keys", "Keystrokes", "HUD", Items.STONE_BUTTON, "Shows the movement keys and mouse buttons you press.", true, true, 110, 4);
            bool("Show space bar", true);
            bool("Show mouse buttons", true);
            bool("Show CPS on mouse buttons", false);
            bool("Smooth fade", true);
            slider("Key size", 20, 16, 28, 1, " px");
        }
        private void key(DrawContext ctx, TextRenderer tr, int i, boolean down, float dt, int kx, int ky, int kw, int kh, String label) {
            float target = down ? 1f : 0f;
            if (opt("Smooth fade")) fade[i] += (target - fade[i]) * (1f - (float) Math.exp(-18 * dt));
            else fade[i] = target;
            int bg = background ? bgColor() : 0;
            int pressed = 0xC0000000 | colorOf(color);
            ctx.fill(kx, ky, kx + kw, ky + kh, mix(bg, pressed, fade[i]));
            int tc = mix(0xFFFFFFFF, 0xFF101010, fade[i]);
            ctx.drawText(tr, label, kx + kw / 2 - tr.getWidth(label) / 2, ky + kh / 2 - 4, tc, false);
        }
        @Override public void render(DrawContext ctx, MinecraftClient mc, boolean editor) {
            long now = System.nanoTime();
            float dt = Math.min(0.05f, (now - lastNs) / 1_000_000_000f);
            lastNs = now;
            TextRenderer tr = mc.textRenderer;
            int s = Math.round(num("Key size")), g = 2;
            boolean space = opt("Show space bar"), mouse = opt("Show mouse buttons");
            w = 3 * s + 2 * g;
            h = 2 * s + g + (space ? g + 14 : 0) + (mouse ? g + 16 : 0);
            key(ctx, tr, 0, mc.options.forwardKey.isPressed(), dt, x + s + g, y, s, s, "W");
            key(ctx, tr, 1, mc.options.leftKey.isPressed(), dt, x, y + s + g, s, s, "A");
            key(ctx, tr, 2, mc.options.backKey.isPressed(), dt, x + s + g, y + s + g, s, s, "S");
            key(ctx, tr, 3, mc.options.rightKey.isPressed(), dt, x + 2 * (s + g), y + s + g, s, s, "D");
            int yy = y + 2 * s + 2 * g;
            if (space) { key(ctx, tr, 4, mc.options.jumpKey.isPressed(), dt, x, yy, w, 14, "Space"); yy += 14 + g; }
            if (mouse) {
                int bw = (w - g) / 2;
                boolean cps = opt("Show CPS on mouse buttons");
                key(ctx, tr, 5, lDown, dt, x, yy, bw, 16, cps ? String.valueOf(LEFT.size()) : "LMB");
                key(ctx, tr, 6, rDown, dt, x + bw + g, yy, bw, 16, cps ? String.valueOf(RIGHT.size()) : "RMB");
            }
        }
    }

    static final class Zoom extends SkapModule {
        private boolean zooming;
        private int original;
        Zoom() {
            super("zoom", "Zoom", "Mechanic", Items.SPYGLASS, "Hold the zoom key (C by default) to zoom in.", false, true, 0, 0);
            slider("Zoom strength", 3.0f, 1.5f, 5.0f, 0.5f, "x");
            bool("Smooth zoom", true);
            slider("Zoom speed", 4, 1, 10, 1, "");
        }
        @Override public void tick(MinecraftClient mc) {
            if (mc.options == null) return;
            boolean down = enabled && SkapClient.zoomKey != null && SkapClient.zoomKey.isPressed()
                    && mc.currentScreen == null && mc.player != null;
            if (down && !zooming) { original = mc.options.getFov().getValue(); zooming = true; }
            if (zooming) {
                int target = down ? Math.max(30, Math.round(original / num("Zoom strength"))) : original;
                int cur = mc.options.getFov().getValue();
                int next;
                if (!opt("Smooth zoom")) next = target;
                else {
                    int step = Math.max(1, Math.round(Math.abs(target - cur) * num("Zoom speed") / 10f));
                    next = cur < target ? Math.min(target, cur + step) : Math.max(target, cur - step);
                }
                mc.options.getFov().setValue(next);
                if (!down && next == original) zooming = false;
            }
        }
        void restore(MinecraftClient mc) {
            if (zooming && mc.options != null) { mc.options.getFov().setValue(original); zooming = false; }
        }
    }

    // ================= round 2 =================

    static final class Crosshair extends SkapModule {
        Crosshair() {
            super("crosshair", "Crosshair", "Visual", Items.TARGET, "Replaces the vanilla crosshair with your own style.", false, false, 0, 0);
            choice("Style", 0, "Cross", "Dot", "Circle", "Square");
            slider("Size", 6, 2, 20, 1, " px");
            slider("Thickness", 1, 1, 4, 1, " px");
            slider("Gap", 3, 0, 12, 1, " px");
            choice("Color", 0, SkapModule.COLOR_NAMES);
            bool("Outline", true);
            bool("Center dot", false);
            bool("Grow when moving", false);
        }

        private void rect(DrawContext ctx, int x1, int y1, int x2, int y2, int col, boolean outline) {
            if (outline) ctx.fill(x1 - 1, y1 - 1, x2 + 1, y2 + 1, 0xFF000000);
            ctx.fill(x1, y1, x2, y2, col);
        }

        void renderCrosshair(DrawContext ctx, MinecraftClient mc) {
            if (!mc.options.getPerspective().isFirstPerson()) return;
            int cx = mc.getWindow().getScaledWidth() / 2, cy = mc.getWindow().getScaledHeight() / 2;
            int size = Math.round(num("Size")), t = Math.round(num("Thickness")), gap = Math.round(num("Gap"));
            if (opt("Grow when moving") && mc.player != null) {
                double sp = Math.hypot(mc.player.getVelocity().x, mc.player.getVelocity().z);
                gap += (int) Math.min(6, sp * 20);
            }
            int col = 0xFF000000 | colorOf(pick("Color"));
            boolean ol = opt("Outline");
            int style = pick("Style");
            if (style == 0) {
                int o = t / 2;
                rect(ctx, cx - gap - size, cy - o, cx - gap, cy - o + t, col, ol);
                rect(ctx, cx + gap, cy - o, cx + gap + size, cy - o + t, col, ol);
                rect(ctx, cx - o, cy - gap - size, cx - o + t, cy - gap, col, ol);
                rect(ctx, cx - o, cy + gap, cx - o + t, cy + gap + size, col, ol);
            } else if (style == 1) {
                int d = Math.max(t, 2);
                rect(ctx, cx - d / 2, cy - d / 2, cx - d / 2 + d, cy - d / 2 + d, col, ol);
            } else if (style == 2) {
                int steps = Math.max(16, size * 8);
                for (int pass = 0; pass < (ol ? 2 : 1); pass++) {
                    for (int i = 0; i < steps; i++) {
                        double ang = 2 * Math.PI * i / steps;
                        int px = cx + (int) Math.round(Math.cos(ang) * size), py = cy + (int) Math.round(Math.sin(ang) * size);
                        int x1 = px - t / 2, y1 = py - t / 2;
                        if (ol && pass == 0) ctx.fill(x1 - 1, y1 - 1, x1 + t + 1, y1 + t + 1, 0xFF000000);
                        else ctx.fill(x1, y1, x1 + t, y1 + t, col);
                    }
                }
            } else {
                rect(ctx, cx - size, cy - size, cx + size, cy - size + t, col, ol);
                rect(ctx, cx - size, cy + size - t, cx + size, cy + size, col, ol);
                rect(ctx, cx - size, cy - size + t, cx - size + t, cy + size - t, col, ol);
                rect(ctx, cx + size - t, cy - size + t, cx + size, cy + size - t, col, ol);
            }
            if (opt("Center dot") && style != 1) rect(ctx, cx - 1, cy - 1, cx + 1, cy + 1, col, ol);
        }
    }

    /** Fullbright using a hidden client-side night vision effect. */
    static final class Fullbright extends SkapModule {
        Fullbright() {
            super("fullbright", "Fullbright", "Visual", Items.GLOWSTONE,
                    "Makes everything fully bright, even in caves. Some servers do not allow this.", false, false, 0, 0);
        }
        @Override public void tick(MinecraftClient mc) {
            if (mc.player == null) return;
            StatusEffectInstance cur = mc.player.getStatusEffect(StatusEffects.NIGHT_VISION);
            if (enabled) {
                if (cur == null) mc.player.addStatusEffect(new StatusEffectInstance(StatusEffects.NIGHT_VISION, 1_000_000_000, 0, true, false, false));
            } else if (cur != null && cur.isAmbient() && cur.getDuration() > 900_000_000) {
                mc.player.removeStatusEffect(StatusEffects.NIGHT_VISION);
            }
        }
    }

    static final class Speed extends SkapModule {
        private double px, py, pz, bps;
        private boolean has;
        Speed() {
            super("speed", "Speed", "HUD", Items.FEATHER, "Shows how fast you are moving.", true, false, 4, 102);
            choice("Unit", 0, "blocks/s", "km/h");
            bool("Include vertical", false);
            bool("Show label", true);
            slider("Decimals", 1, 0, 2, 1, "");
        }
        @Override public void tick(MinecraftClient mc) {
            if (mc.player == null) { has = false; return; }
            double x = mc.player.getX(), y = mc.player.getY(), z = mc.player.getZ();
            if (has) {
                double dx = x - px, dy = y - py, dz = z - pz;
                double d = opt("Include vertical") ? Math.sqrt(dx * dx + dy * dy + dz * dz) : Math.sqrt(dx * dx + dz * dz);
                bps += (d * 20 - bps) * 0.3;
            }
            px = x; py = y; pz = z; has = true;
        }
        @Override public List<String> lines(MinecraftClient mc) {
            boolean kmh = pick("Unit") == 1;
            String f = "%." + Math.round(num("Decimals")) + "f";
            String s = String.format(Locale.ROOT, f, kmh ? bps * 3.6 : bps) + (kmh ? " km/h" : " b/s");
            return List.of(opt("Show label") ? "Speed: " + s : s);
        }
    }

    static final class Reach extends SkapModule {
        Reach() {
            super("reach", "Reach", "HUD", Items.BOW, "Shows the distance of your last hit.", true, false, 4, 116);
            slider("Decimals", 2, 1, 3, 1, "");
            bool("Show label", true);
            slider("Hide after", 0, 0, 10, 1, " s");
        }
        @Override public List<String> lines(MinecraftClient mc) {
            String v;
            if (lastReach < 0) v = "-";
            else {
                float hide = num("Hide after");
                if (hide > 0 && System.currentTimeMillis() - lastReachAt > hide * 1000) return List.of();
                v = String.format(Locale.ROOT, "%." + Math.round(num("Decimals")) + "f", lastReach);
            }
            return List.of((opt("Show label") ? "Reach: " : "") + v + (lastReach < 0 ? "" : " blocks"));
        }
    }

    static final class Combo extends SkapModule {
        private int prevHurt;
        Combo() {
            super("combo", "Combo", "HUD", Items.DIAMOND_SWORD, "Counts your hits in a row until you get hit.", true, false, 4, 130);
            slider("Reset after", 3, 1, 10, 1, " s");
            bool("Show best combo", false);
            bool("Show label", true);
        }
        @Override public void tick(MinecraftClient mc) {
            if (mc.player == null) return;
            int ht = mc.player.hurtTime;
            if (ht > 0 && prevHurt == 0) combo = 0;
            prevHurt = ht;
            if (combo > 0 && System.currentTimeMillis() - lastComboAt > num("Reset after") * 1000) combo = 0;
        }
        @Override public List<String> lines(MinecraftClient mc) {
            String s = (opt("Show label") ? "Combo: " : "") + combo;
            if (opt("Show best combo")) s += " (best " + bestCombo + ")";
            return List.of(s);
        }
    }

    static final class Memory extends SkapModule {
        Memory() {
            super("memory", "Memory", "HUD", Items.REDSTONE, "Shows how much memory the game uses.", true, false, 4, 144);
            bool("Show max", true);
            bool("Show percentage", false);
            bool("Show label", true);
        }
        @Override public List<String> lines(MinecraftClient mc) {
            Runtime r = Runtime.getRuntime();
            long used = (r.totalMemory() - r.freeMemory()) / 1048576L, max = r.maxMemory() / 1048576L;
            String v = opt("Show percentage") ? Math.round(100f * used / max) + "%"
                    : used + (opt("Show max") ? "/" + max : "") + " MB";
            return List.of((opt("Show label") ? "Mem: " : "") + v);
        }
    }

    static final class ItemCounter extends SkapModule {
        ItemCounter() {
            super("items", "Item counter", "HUD", Items.CHEST, "Counts how many of the item in your hand you carry.", true, false, 4, 158);
            bool("Show item name", true);
        }
        @Override public List<String> lines(MinecraftClient mc) {
            if (mc.player == null) return List.of();
            ItemStack held = mc.player.getMainHandStack();
            if (held.isEmpty()) return List.of();
            int n = 0;
            for (int i = 0; i < mc.player.getInventory().size(); i++) {
                ItemStack st = mc.player.getInventory().getStack(i);
                if (st.isOf(held.getItem())) n += st.getCount();
            }
            return List.of(opt("Show item name") ? held.getName().getString() + ": " + n : String.valueOf(n));
        }
    }

    static final class ServerAddress extends SkapModule {
        ServerAddress() {
            super("server", "Server address", "Server", Items.NAME_TAG, "Shows the address of the server you are playing on.", true, false, 220, 4);
            bool("Show label", false);
            bool("Hide in singleplayer", false);
        }
        @Override public List<String> lines(MinecraftClient mc) {
            ServerInfo si = mc.getCurrentServerEntry();
            if (si == null) return opt("Hide in singleplayer") ? List.of() : List.of("Singleplayer");
            return List.of((opt("Show label") ? "Server: " : "") + si.address);
        }
    }
}
