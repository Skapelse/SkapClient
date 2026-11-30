package com.skapclient;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/** Base class for every built-in SkapClient mod. */
public abstract class SkapModule {

    /** One configurable option: on/off, slider or a list of choices. */
    public static final class Setting {
        public static final int BOOL = 0, SLIDER = 1, CHOICE = 2;
        public final String name;
        public final int type;
        public boolean b;
        public float f, min, max, step;
        public String unit = "";
        public String[] choices = new String[0];
        public int idx;
        private boolean b0;
        private float f0;
        private int idx0;

        Setting(String name, int type) { this.name = name; this.type = type; }

        Setting remember() { b0 = b; f0 = f; idx0 = idx; return this; }

        public void reset() { b = b0; f = f0; idx = idx0; }

        public float frac() { return max == min ? 0f : (f - min) / (max - min); }

        public String display() {
            switch (type) {
                case BOOL: return b ? "On" : "Off";
                case CHOICE: return choices[idx];
                default:
                    if (step >= 1f || (max - min) >= 20f) return Math.round(f) + unit;
                    return String.format(Locale.ROOT, "%.1f", f) + unit;
            }
        }

        public String raw() {
            switch (type) {
                case BOOL: return String.valueOf(b);
                case CHOICE: return String.valueOf(idx);
                default: return String.valueOf(f);
            }
        }

        public void load(String s) {
            try {
                switch (type) {
                    case BOOL -> b = Boolean.parseBoolean(s);
                    case CHOICE -> idx = Math.max(0, Math.min(choices.length - 1, Integer.parseInt(s)));
                    default -> f = Math.max(min, Math.min(max, Float.parseFloat(s)));
                }
            } catch (Exception ignored) { }
        }
    }

    public static final String[] COLOR_NAMES = {"White", "Theme", "Red", "Green", "Blue", "Yellow", "Orange", "Pink"};

    public static int colorOf(int i) {
        switch (i) {
            case 1: return Config.colors()[Theme.ACC2] & 0xFFFFFF;
            case 2: return 0xFF5555;
            case 3: return 0x55FF55;
            case 4: return 0x55AAFF;
            case 5: return 0xFFFF55;
            case 6: return 0xFFAA00;
            case 7: return 0xFF55FF;
            default: return 0xFFFFFF;
        }
    }

    public final String id, name, category, desc;
    public final Item icon;
    public final boolean hud;
    public final int defX, defY;
    public boolean enabled, background = true, shadow = true;
    public int x, y, color = 0;
    public int w = 0, h = 0;
    /** Settings shared by every HUD mod (background opacity, border). */
    public final LinkedHashMap<String, Setting> common = new LinkedHashMap<>();
    /** Settings that belong to this specific mod. */
    public final LinkedHashMap<String, Setting> settings = new LinkedHashMap<>();
    private final Setting opacity, border;
    private ItemStack stack;

    protected SkapModule(String id, String name, String category, Item icon, String desc,
                         boolean hud, boolean enabled, int x, int y) {
        this.id = id; this.name = name; this.category = category; this.icon = icon; this.desc = desc;
        this.hud = hud; this.enabled = enabled; this.x = x; this.y = y; this.defX = x; this.defY = y;
        opacity = mk("Background opacity", Setting.SLIDER);
        opacity.f = 45; opacity.min = 0; opacity.max = 100; opacity.step = 5; opacity.unit = "%";
        opacity.remember();
        border = mk("Border", Setting.BOOL);
        border.remember();
        if (hud) { common.put(opacity.name, opacity); common.put(border.name, border); }
    }

    private static Setting mk(String n, int t) { return new Setting(n, t); }

    // ---- helpers to declare settings ----
    protected Setting bool(String n, boolean def) {
        Setting s = mk(n, Setting.BOOL); s.b = def; s.remember(); settings.put(n, s); return s;
    }

    protected Setting slider(String n, float def, float min, float max, float step, String unit) {
        Setting s = mk(n, Setting.SLIDER); s.f = def; s.min = min; s.max = max; s.step = step; s.unit = unit;
        s.remember(); settings.put(n, s); return s;
    }

    protected Setting choice(String n, int def, String... c) {
        Setting s = mk(n, Setting.CHOICE); s.choices = c; s.idx = def; s.remember(); settings.put(n, s); return s;
    }

    public boolean opt(String n) { return settings.get(n).b; }
    public float num(String n) { return settings.get(n).f; }
    public int pick(String n) { return settings.get(n).idx; }

    public void resetSettings() {
        for (Setting s : settings.values()) s.reset();
        for (Setting s : common.values()) s.reset();
        color = 0; background = true; shadow = true;
    }

    public void resetPosition() { x = defX; y = defY; }

    /** Places the mod in its default corner when its position is negative (anchored to right/bottom). */
    public void resolveDefault(int sw, int sh) {
        if (x < 0) x = Math.max(0, sw - w - 6);
        if (y < 0) y = Math.max(0, sh - h - 6);
    }

    public ItemStack stack() {
        if (stack == null) stack = new ItemStack(icon);
        return stack;
    }

    public void tick(MinecraftClient mc) { }

    public List<String> lines(MinecraftClient mc) { return List.of(); }

    /** RGB colour to use instead of the chosen text colour, or -1 for none. */
    public int colorOverride(MinecraftClient mc) { return -1; }

    protected int bgColor() { return Math.round(opacity.f / 100f * 255f) << 24; }

    protected void box(DrawContext ctx, int bx, int by, int bw, int bh) {
        if (background) ctx.fill(bx, by, bx + bw, by + bh, bgColor());
        if (border.b) {
            int c = 0xCC000000 | colorOf(color);
            ctx.fill(bx, by, bx + bw, by + 1, c);
            ctx.fill(bx, by + bh - 1, bx + bw, by + bh, c);
            ctx.fill(bx, by, bx + 1, by + bh, c);
            ctx.fill(bx + bw - 1, by, bx + bw, by + bh, c);
        }
    }

    /** Default renderer: draws the text lines in a small box. */
    public void render(DrawContext ctx, MinecraftClient mc, boolean editor) {
        List<String> ls = lines(mc);
        if (ls.isEmpty()) {
            if (!editor) { w = 0; h = 0; return; }
            ls = List.of(name);
        }
        TextRenderer tr = mc.textRenderer;
        int tw = 0;
        for (String s : ls) tw = Math.max(tw, tr.getWidth(s));
        w = tw + 8;
        h = ls.size() * 10 + 4;
        box(ctx, x, y, w, h);
        int co = colorOverride(mc);
        int col = 0xFF000000 | (co >= 0 ? co : colorOf(color));
        for (int i = 0; i < ls.size(); i++) ctx.drawText(tr, ls.get(i), x + 4, y + 3 + i * 10, col, shadow);
    }
}
