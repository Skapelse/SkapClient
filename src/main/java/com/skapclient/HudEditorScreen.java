package com.skapclient;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

public class HudEditorScreen extends Screen {
    private final Screen parent;
    private SkapModule dragging;
    private int offX, offY;

    public HudEditorScreen(Screen parent) {
        super(Text.literal("Edit HUD"));
        this.parent = parent;
    }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        ctx.fill(0, 0, width, height, 0x66000000);
        int acc = Config.colors()[Theme.ACC];
        boolean any = false;
        for (SkapModule m : Modules.ALL) {
            if (!m.hud || !m.enabled) continue;
            any = true;
            m.resolveDefault(width, height);
            m.render(ctx, client, true);
            int c = (m == dragging) ? 0xFFFFFFFF : (acc & 0x00FFFFFF) | 0xCC000000;
            ctx.fill(m.x - 1, m.y - 1, m.x + m.w + 1, m.y, c);
            ctx.fill(m.x - 1, m.y + m.h, m.x + m.w + 1, m.y + m.h + 1, c);
            ctx.fill(m.x - 1, m.y, m.x, m.y + m.h, c);
            ctx.fill(m.x + m.w, m.y, m.x + m.w + 1, m.y + m.h, c);
        }
        String hint = any ? "Drag the elements to move them. Press Esc to save and go back."
                          : "No HUD mods are enabled. Turn some on in the Mods tab first.";
        ctx.drawText(textRenderer, hint, width / 2 - textRenderer.getWidth(hint) / 2, height - 24, 0xFFFFFFFF, true);
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (click.button() == 0) {
            for (int i = Modules.ALL.size() - 1; i >= 0; i--) {
                SkapModule m = Modules.ALL.get(i);
                if (!m.hud || !m.enabled || m.w <= 0) continue;
                if (click.x() >= m.x && click.x() < m.x + m.w && click.y() >= m.y && click.y() < m.y + m.h) {
                    dragging = m;
                    offX = (int) click.x() - m.x;
                    offY = (int) click.y() - m.y;
                    return true;
                }
            }
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseDragged(Click click, double dx, double dy) {
        if (dragging != null) {
            int nx = (int) click.x() - offX, ny = (int) click.y() - offY;
            nx = Math.max(0, Math.min(width - dragging.w, nx));
            ny = Math.max(0, Math.min(height - dragging.h, ny));
            if (nx < 6) nx = 0;
            if (ny < 6) ny = 0;
            if (Math.abs(nx + dragging.w - width) < 6) nx = width - dragging.w;
            if (Math.abs(ny + dragging.h - height) < 6) ny = height - dragging.h;
            if (Math.abs(nx + dragging.w / 2 - width / 2) < 5) nx = width / 2 - dragging.w / 2;
            dragging.x = nx;
            dragging.y = ny;
            return true;
        }
        return super.mouseDragged(click, dx, dy);
    }

    @Override
    public boolean mouseReleased(Click click) {
        if (dragging != null) { dragging = null; Config.save(); return true; }
        return super.mouseReleased(click);
    }

    @Override
    public void close() {
        Config.save();
        client.setScreen(parent);
    }

    @Override
    public boolean shouldPause() { return false; }
}
