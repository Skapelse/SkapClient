package com.skapclient;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import java.util.LinkedHashMap;
import java.util.List;

/** Base class for every built-in SkapClient mod. */
public abstract class SkapModule {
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
    public boolean enabled, background = true, shadow = true;
    public int x, y, color = 0;
    public int w = 0, h = 0;
    public final LinkedHashMap<String, Boolean> opts = new LinkedHashMap<>();
    private ItemStack stack;

    protected SkapModule(String id, String name, String category, Item icon, String desc,
                         boolean hud, boolean enabled, int x, int y) {
        this.id = id; this.name = name; this.category = category; this.icon = icon; this.desc = desc;
        this.hud = hud; this.enabled = enabled; this.x = x; this.y = y;
    }

    public ItemStack stack() {
        if (stack == null) stack = new ItemStack(icon);
        return stack;
    }

    public boolean opt(String key) { return opts.getOrDefault(key, false); }

    public void tick(MinecraftClient mc) { }

    public List<String> lines(MinecraftClient mc) { return List.of(); }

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
        if (background) ctx.fill(x, y, x + w, y + h, 0x70000000);
        int col = 0xFF000000 | colorOf(color);
        for (int i = 0; i < ls.size(); i++) ctx.drawText(tr, ls.get(i), x + 4, y + 3 + i * 10, col, shadow);
    }
}
