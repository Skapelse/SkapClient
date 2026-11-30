package com.skapclient;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.api.metadata.Person;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ConfirmLinkScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

public class SkapScreen extends Screen {

    // ================= helpers =================
    private static final class Anim {
        float v, t, vel;
        Anim(float s) { v = t = s; }

        void tick(float dt, float speed) {
            Config.Style st = Config.style;
            if (st == Config.Style.OFF) { v = t; vel = 0; return; }
            float sp = speed * Config.speed;
            if (st == Config.Style.BOUNCY) {
                float w = sp * 0.9f, k = w * w, c = 2f * 0.42f * w;
                int steps = Math.max(1, (int) Math.ceil(dt / 0.008f));
                float h = dt / steps;
                for (int i = 0; i < steps; i++) { vel += (k * (t - v) - c * vel) * h; v += vel * h; }
                return;
            }
            if (st == Config.Style.SNAPPY) sp *= 2.2f;
            v += (t - v) * (1f - (float) Math.exp(-sp * dt));
        }
    }

    private record Entry(String id, String name, String version, String desc, String authors, String license,
                         Object cfg, String home, Path folder, ModContainer container) { }

    private record Icon(Identifier id, int w, int h) { }

    private static final Map<String, Icon> ICONS = new HashMap<>();
    private static final Set<String> NO_ICON = new HashSet<>();

    private static int alpha(int c, float a) {
        a = Math.max(0f, Math.min(1f, a));
        int al = (int) (((c >>> 24) & 255) * a);
        return (al << 24) | (c & 0xFFFFFF);
    }

    private static int lerp(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int r = 0;
        for (int s = 24; s >= 0; s -= 8) {
            int x = (a >>> s) & 255, y = (b >>> s) & 255;
            r |= ((int) (x + (y - x) * t) & 255) << s;
        }
        return r;
    }

    private static float ease(float t) { t = Math.max(0, Math.min(1, t)); return 1f - (float) Math.pow(1f - t, 3); }
    private static float clamp01(float f) { return Math.max(0f, Math.min(1f, f)); }
    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    // ================= state =================
    private static final int ROW_H = 30, CARD_H = 92, GAP = 8;
    private static final String[] TABS = {"Mods", "Settings", "Installed mods"};
    private static final String[] CATS = {"All", "HUD", "Mechanic", "Visual", "Server"};

    private final Screen parent;
    private final List<Entry> all = new ArrayList<>();
    private final List<Entry> view = new ArrayList<>();
    private final List<SkapModule> mview = new ArrayList<>();
    private Anim[] rowHover = new Anim[0];
    private final Map<String, Anim> hovers = new HashMap<>();
    private final Anim open = new Anim(0), detail = new Anim(1), selY = new Anim(0), tabFade = new Anim(1);
    private final int[] pal = new int[7];
    private float scrollCur, scrollTarget, gCur, gTarget, oCur, oTarget;
    private SkapModule.Setting dragSet;
    private int dragSX, dragSW;
    private int selected = 0, tab = 0, dragging = 0;
    private String category = "All";
    private SkapModule optionsFor;
    private boolean closing;
    private String query = "";
    private TextFieldWidget search;
    private long last = System.nanoTime();

    // layout
    private int px, py, pw, ph, areaY, areaH, listX, listY, listW, listH, detX, detW;
    private int btnX0, btnW, btnY, btnH = 18, swBase;
    private int sliderX, sliderW, speedY, hueY, styleBtnY, resetBtnY, editBtnY;
    private int gridX, gridY, gridW, gridH, cardW;
    private final int[] tabX = new int[3], tabW = new int[3], pillX = new int[CATS.length], pillW = new int[CATS.length];

    public SkapScreen(Screen parent) {
        super(Text.literal("SkapClient"));
        this.parent = parent;
        System.arraycopy(Config.colors(), 0, pal, 0, 7);
        loadEntries();
        applyFilter();
        open.t = 1;
    }

    @Override
    protected void init() {
        search = new TextFieldWidget(textRenderer, 0, 0, 100, 16, Text.literal("Search"));
        search.setPlaceholder(Text.literal("Search..."));
        search.setDrawsBackground(false);
        search.setMaxLength(48);
        search.setText(query);
        search.setChangedListener(s -> { query = s; applyFilter(); });
        addDrawableChild(search);
        setInitialFocus(search);
    }

    // ================= data =================
    private void loadEntries() {
        Map<String, Object> cfgs = new HashMap<>();
        try {
            for (var c : FabricLoader.getInstance().getEntrypointContainers("modmenu", Object.class)) {
                try {
                    Object api = c.getEntrypoint();
                    Object f = api.getClass().getMethod("getModConfigScreenFactory").invoke(api);
                    if (f != null) cfgs.put(c.getProvider().getMetadata().getId(), f);
                } catch (Throwable ignored) { }
            }
        } catch (Throwable ignored) { }

        for (ModContainer m : FabricLoader.getInstance().getAllMods()) {
            if (m.getContainingMod().isPresent()) continue;
            ModMetadata md = m.getMetadata();
            String id = md.getId();
            if (id.startsWith("fabric-") && !id.equals("fabric-api")) continue;
            String authors = md.getAuthors().stream().map(Person::getName).collect(Collectors.joining(", "));
            String lic = String.join(", ", md.getLicense());
            String home = md.getContact().get("homepage").orElse(md.getContact().get("sources").orElse(null));
            Path folder = null;
            try {
                Path p = m.getOrigin().getPaths().get(0);
                folder = Files.isRegularFile(p) ? p.getParent() : p;
            } catch (Throwable ignored) { }
            all.add(new Entry(id, md.getName(), md.getVersion().getFriendlyString(),
                    md.getDescription() == null || md.getDescription().isBlank() ? "No description provided." : md.getDescription(),
                    authors.isEmpty() ? "Unknown" : authors, lic.isEmpty() ? "Unspecified" : lic,
                    cfgs.get(id), home, folder, m));
        }
        all.sort(Comparator.comparing(e -> e.name().toLowerCase()));
    }

    private void applyFilter() {
        String q = query.toLowerCase().trim();
        view.clear();
        for (Entry e : all) {
            if (q.isEmpty() || e.name().toLowerCase().contains(q) || e.id().toLowerCase().contains(q)
                    || e.authors().toLowerCase().contains(q)) view.add(e);
        }
        selected = 0;
        scrollTarget = 0; scrollCur = 0;
        selY.v = selY.t = 0;
        rowHover = new Anim[view.size()];
        for (int i = 0; i < rowHover.length; i++) rowHover[i] = new Anim(0);
        detail.v = 0; detail.t = 1;
        applyModFilter();
    }

    private void applyModFilter() {
        String q = query.toLowerCase().trim();
        mview.clear();
        for (SkapModule m : Modules.ALL) {
            if (!category.equals("All") && !m.category.equals(category)) continue;
            if (!q.isEmpty() && !m.name.toLowerCase().contains(q)) continue;
            mview.add(m);
        }
        gTarget = 0; gCur = 0;
    }

    private Entry cur() { return view.isEmpty() ? null : view.get(Math.min(selected, view.size() - 1)); }

    private Icon icon(Entry e) {
        if (ICONS.containsKey(e.id())) return ICONS.get(e.id());
        if (NO_ICON.contains(e.id())) return null;
        try {
            Optional<String> p = e.container().getMetadata().getIconPath(32);
            Optional<Path> path = p.isPresent() ? e.container().findPath(p.get()) : Optional.empty();
            if (path.isPresent()) {
                try (InputStream in = Files.newInputStream(path.get())) {
                    NativeImage img = NativeImage.read(in);
                    Identifier id = Identifier.of("skapclient", "icon/" + e.id().toLowerCase().replaceAll("[^a-z0-9_./-]", "_"));
                    String nm = "skapclient_icon_" + e.id();
                    MinecraftClient.getInstance().getTextureManager().registerTexture(id, new NativeImageBackedTexture(() -> nm, img));
                    Icon ic = new Icon(id, img.getWidth(), img.getHeight());
                    ICONS.put(e.id(), ic);
                    return ic;
                }
            }
        } catch (Throwable ignored) { }
        NO_ICON.add(e.id());
        return null;
    }

    // ================= layout =================
    private void layout() {
        pw = Math.min(width - 30, 620);
        ph = Math.min(height - 30, 340);
        px = (width - pw) / 2;
        py = (height - ph) / 2 + Math.round((1f - open.v) * 18);
        areaY = py + 34; areaH = ph - 42;
        listX = px + 8; listW = 190;
        listY = areaY + 26; listH = areaH - 26;
        detX = listX + listW + 10; detW = px + pw - 8 - detX;
        btnY = areaY + areaH - btnH - 8;
        btnX0 = detX + 10;
        btnW = (detW - 20 - 12) / 3;
        swBase = px + pw - 12 - Theme.values().length * 20;

        int x = px + 10 + textRenderer.getWidth("SKAPCLIENT") + 16;
        for (int i = 0; i < 3; i++) { tabW[i] = textRenderer.getWidth(TABS[i]) + 22; tabX[i] = x; x += tabW[i] + 6; }

        int p = listX + listW + 10;
        for (int i = 0; i < CATS.length; i++) { pillW[i] = textRenderer.getWidth(CATS[i]) + 20; pillX[i] = p; p += pillW[i] + 6; }

        sliderX = px + 24; sliderW = Math.min(360, pw - 48);
        speedY = areaY + 44; styleBtnY = areaY + 80; hueY = areaY + 128; resetBtnY = areaY + 152; editBtnY = areaY + 180;

        gridX = px + 8; gridY = areaY + 28; gridW = pw - 16; gridH = areaH - 28;
        cardW = (gridW - 2 * GAP) / 3;
    }

    private float maxScroll() { return Math.max(0, view.size() * ROW_H - listH); }
    private float maxGrid() {
        int rows = (mview.size() + 2) / 3;
        return Math.max(0, rows * (CARD_H + GAP) - GAP - gridH);
    }
    private Anim hv(String k) { return hovers.computeIfAbsent(k, x -> new Anim(0)); }

    private void text(DrawContext c, String s, int x, int y, int col) {
        if ((col >>> 24) < 8) return;
        c.drawText(textRenderer, s, x, y, col, false);
    }

    private void ctext(DrawContext c, String s, int cx, int y, int col) {
        text(c, s, cx - textRenderer.getWidth(s) / 2, y, col);
    }

    private void box(DrawContext ctx, int x, int y, int w, int h, int fill, int border) {
        ctx.fill(x, y, x + w, y + h, fill);
        ctx.fill(x, y, x + w, y + 1, border);
        ctx.fill(x, y + h - 1, x + w, y + h, border);
        ctx.fill(x, y, x + 1, y + h, border);
        ctx.fill(x + w - 1, y, x + w, y + h, border);
    }

    /** Glass-style button: neutral translucent, lights up in the theme colour on hover. */
    private void button(DrawContext ctx, String key, int x, int y, int w, int h, String label, boolean enabled,
                        int mx, int my, float dt, float a) {
        Anim hh = hv(key);
        hh.t = enabled && in(mx, my, x, y, w, h) ? 1 : 0;
        hh.tick(dt, 18);
        int grow = Math.round(hh.v * 1.5f);
        int fill = enabled ? lerp(alpha(0xFFFFFFFF, 0.10f), alpha(pal[Theme.ACC], 0.50f), hh.v) : alpha(0xFFFFFFFF, 0.05f);
        int bord = enabled ? lerp(alpha(0xFFFFFFFF, 0.14f), alpha(pal[Theme.ACC2], 0.70f), hh.v) : alpha(0xFFFFFFFF, 0.08f);
        box(ctx, x - grow, y - grow, w + 2 * grow, h + 2 * grow, alpha(fill, a), alpha(bord, a));
        text(ctx, label, x + w / 2 - textRenderer.getWidth(label) / 2, y + (h - 8) / 2,
                alpha(enabled ? pal[Theme.TEXT] : pal[Theme.SUB], a));
    }

    private void slider(DrawContext ctx, int x, int y, int w, float frac, boolean rainbow, float a) {
        if (rainbow) {
            int seg = 32;
            for (int i = 0; i < seg; i++) {
                int x1 = x + w * i / seg, x2 = x + w * (i + 1) / seg;
                ctx.fill(x1, y, x2, y + 8, alpha(Theme.hsb(i / (float) seg, 0.7f, 1f), a));
            }
        } else {
            ctx.fill(x, y, x + w, y + 8, alpha(0xFFFFFFFF, a * 0.14f));
            ctx.fill(x, y, x + Math.round(w * frac), y + 8, alpha(pal[Theme.ACC], a));
        }
        int kx = x + Math.round(w * frac);
        ctx.fill(kx - 3, y - 3, kx + 3, y + 11, alpha(0xFFFFFFFF, a));
    }

    private void toggle(DrawContext ctx, String key, int x, int y, boolean on, float dt, float a) {
        Anim t = hv(key);
        t.t = on ? 1 : 0;
        t.tick(dt, 16);
        int col = lerp(alpha(0xFFFFFFFF, 0.14f), alpha(pal[Theme.ACC], 0.75f), t.v);
        ctx.fill(x, y, x + 44, y + 16, alpha(col, a));
        int kx = x + 2 + Math.round(28 * t.v);
        ctx.fill(kx, y + 2, kx + 14, y + 14, alpha(0xFFFFFFFF, a));
    }

    // ================= render =================
    @Override
    public void render(DrawContext ctx, int mx, int my, float tickDelta) {
        long now = System.nanoTime();
        float dt = Math.min(0.05f, (now - last) / 1_000_000_000f);
        last = now;

        int[] target = Config.colors();
        for (int i = 0; i < 7; i++) {
            pal[i] = Config.style == Config.Style.OFF ? target[i] : lerp(pal[i], target[i], 1f - (float) Math.exp(-8 * dt));
        }

        open.tick(dt, 12);
        tabFade.tick(dt, 14);
        detail.tick(dt, 14);
        selY.t = selected * ROW_H;
        selY.tick(dt, 16);
        scrollTarget = Math.max(0, Math.min(maxScroll(), scrollTarget));
        gTarget = Math.max(0, Math.min(maxGrid(), gTarget));
        if (optionsFor != null) oTarget = Math.max(0, Math.min(maxOpt(), oTarget));
        scrollCur += (scrollTarget - scrollCur) * (1f - (float) Math.exp(-14 * dt * Config.speed));
        gCur += (gTarget - gCur) * (1f - (float) Math.exp(-14 * dt * Config.speed));
        oCur += (oTarget - oCur) * (1f - (float) Math.exp(-14 * dt * Config.speed));
        if (Config.style == Config.Style.OFF) { scrollCur = scrollTarget; gCur = gTarget; oCur = oTarget; }

        if (closing && open.v < 0.03f) { client.setScreen(parent); return; }

        layout();
        float a = ease(open.v);
        float ca = a * ease(tabFade.v);
        int ACC = pal[Theme.ACC], ACC2 = pal[Theme.ACC2], TXT = pal[Theme.TEXT], SUB = pal[Theme.SUB];

        // glass window: translucent so the game world shows through
        ctx.fill(0, 0, width, height, alpha(0xFF000000, a * 0.35f));
        ctx.fill(px - 1, py - 1, px + pw + 1, py + ph + 1, alpha(0xFFFFFFFF, a * 0.18f));
        ctx.fill(px, py, px + pw, py + ph, alpha(pal[Theme.BG], a * 0.66f));
        ctx.fillGradient(px, py, px + pw, py + 30, alpha(ACC, a * 0.30f), alpha(ACC, 0));
        text(ctx, "SKAPCLIENT", px + 10, py + 11, alpha(ACC2, a));

        // tabs
        for (int i = 0; i < 3; i++) {
            Anim h = hv("tab" + i);
            h.t = in(mx, my, tabX[i], py + 6, tabW[i], 18) ? 1 : 0; h.tick(dt, 18);
            boolean act = tab == i;
            int col = act ? alpha(ACC, 0.45f) : alpha(0xFFFFFFFF, 0.07f + 0.07f * clamp01(h.v));
            int bcol = act ? alpha(ACC2, 0.60f) : alpha(0xFFFFFFFF, 0.14f);
            box(ctx, tabX[i], py + 6, tabW[i], 18, alpha(col, a), alpha(bcol, a));
            text(ctx, TABS[i], tabX[i] + 11, py + 11, alpha(TXT, a));
        }

        // theme swatches
        Theme[] themes = Theme.values();
        long ms = System.currentTimeMillis();
        for (int i = 0; i < themes.length; i++) {
            int sx = swBase + i * 20, sy = py + 8;
            Anim h = hv("sw" + i);
            h.t = in(mx, my, sx - 2, sy - 2, 16, 16) ? 1 : 0; h.tick(dt, 18);
            int grow = Math.round(h.v * 2);
            if (themes[i] == Config.theme) ctx.fill(sx - 3 - grow, sy - 3 - grow, sx + 13 + grow, sy + 13 + grow, alpha(0xFFFFFFFF, a * 0.9f));
            int swCol = themes[i] == Theme.CUSTOM ? Theme.custom(Config.hue)[Theme.ACC] : themes[i].colors[Theme.ACC];
            ctx.fill(sx - grow, sy - grow, sx + 10 + grow, sy + 10 + grow, alpha(swCol, a));
            if (themes[i] == Theme.CUSTOM) {
                ctx.fill(sx - grow, sy + 8 + grow, sx + 10 + grow, sy + 10 + grow, alpha(Theme.hsb((ms / 80 % 100) / 100f, 0.8f, 1f), a));
            }
            if (h.v > 0.5f) {
                String l = themes[i].label;
                text(ctx, l, swBase - textRenderer.getWidth(l) - 6, py + 12, alpha(SUB, a * h.v));
            }
        }

        // search box (Mods list view and Installed mods)
        boolean showSearch = tab == 2 || (tab == 0 && optionsFor == null);
        search.visible = showSearch && a > 0.6f;
        if (showSearch) {
            ctx.fill(listX, areaY, listX + listW, areaY + 22, alpha(pal[Theme.PANEL], ca * 0.6f));
            ctx.fill(listX, areaY + 21, listX + listW, areaY + 22, alpha(ACC, ca * (search.isFocused() ? 0.9f : 0.3f)));
            search.setX(listX + 6); search.setY(areaY + 6); search.setWidth(listW - 12);
            search.setEditableColor(0xFFFFFFFF);
            search.render(ctx, mx, my, tickDelta);
        }

        if (tab == 0) renderMods(ctx, mx, my, dt, ca);
        else if (tab == 1) renderSettingsTab(ctx, mx, my, dt, ca);
        else renderInstalled(ctx, mx, my, dt, ca);
    }

    // ---------- Mods tab ----------
    private void renderMods(DrawContext ctx, int mx, int my, float dt, float a) {
        if (optionsFor != null) { renderOptions(ctx, mx, my, dt, a); return; }
        int ACC = pal[Theme.ACC], TXT = pal[Theme.TEXT], SUB = pal[Theme.SUB];

        for (int i = 0; i < CATS.length; i++) {
            Anim h = hv("pill" + i);
            h.t = in(mx, my, pillX[i], areaY + 2, pillW[i], 18) ? 1 : 0; h.tick(dt, 18);
            boolean act = category.equals(CATS[i]);
            int col = act ? alpha(ACC, 0.45f) : alpha(0xFFFFFFFF, 0.08f + 0.06f * clamp01(h.v));
            int bcol = act ? alpha(pal[Theme.ACC2], 0.60f) : alpha(0xFFFFFFFF, 0.12f);
            box(ctx, pillX[i], areaY + 2, pillW[i], 18, alpha(col, a), alpha(bcol, a));
            text(ctx, CATS[i], pillX[i] + 10, areaY + 7, alpha(TXT, a));
        }
        button(ctx, "edithud", px + pw - 8 - 96, areaY + 2, 96, 18, "Edit HUD", true, mx, my, dt, a);

        if (mview.isEmpty()) text(ctx, "No mods match your search", gridX + 6, gridY + 8, alpha(SUB, a));

        ctx.enableScissor(gridX, gridY, gridX + gridW, gridY + gridH);
        for (int i = 0; i < mview.size(); i++) {
            SkapModule m = mview.get(i);
            int cx = gridX + (i % 3) * (cardW + GAP);
            int cy = gridY + (i / 3) * (CARD_H + GAP) - Math.round(gCur);
            if (cy + CARD_H < gridY || cy > gridY + gridH) continue;
            Anim h = hv("card" + m.id);
            h.t = in(mx, my, gridX, gridY, gridW, gridH) && in(mx, my, cx, cy, cardW, CARD_H) ? 1 : 0;
            h.tick(dt, 18);
            int bg = alpha(0xFFFFFFFF, a * (0.07f + 0.05f * clamp01(h.v)));
            int bd = alpha(0xFFFFFFFF, a * 0.13f);
            ctx.fill(cx, cy, cx + cardW, cy + CARD_H, bg);
            ctx.fill(cx, cy, cx + cardW, cy + 1, bd);
            ctx.fill(cx, cy + CARD_H - 1, cx + cardW, cy + CARD_H, bd);
            ctx.fill(cx, cy, cx + 1, cy + CARD_H, bd);
            ctx.fill(cx + cardW - 1, cy, cx + cardW, cy + CARD_H, bd);
            if (a > 0.85f) ctx.drawItem(m.stack(), cx + cardW / 2 - 8, cy + 7);
            ctext(ctx, m.name, cx + cardW / 2, cy + 28, alpha(TXT, a));
            button(ctx, "opt" + m.id, cx + 8, cy + 42, cardW - 16, 16, "Options", true, mx, my, dt, a);

            Anim t = hv("tg" + m.id);
            t.t = m.enabled ? 1 : 0; t.tick(dt, 14);
            int tcol = lerp(alpha(0xFFFFFFFF, 0.10f), alpha(ACC, 0.50f), t.v);
            int tbd = lerp(alpha(0xFFFFFFFF, 0.14f), alpha(pal[Theme.ACC2], 0.60f), t.v);
            box(ctx, cx + 8, cy + 64, cardW - 16, 18, alpha(tcol, a), alpha(tbd, a));
            ctext(ctx, m.enabled ? "Enabled" : "Disabled", cx + cardW / 2, cy + 69, alpha(TXT, a));
        }
        ctx.disableScissor();

        if (maxGrid() > 0) {
            int total = (int) (maxGrid() + gridH);
            int bh = Math.max(14, gridH * gridH / total);
            int by = gridY + (int) ((gridH - bh) * (gCur / maxGrid()));
            ctx.fill(gridX + gridW - 3, by, gridX + gridW - 1, by + bh, alpha(ACC, a * 0.7f));
        }
    }

    private List<Object[]> optionRows(SkapModule m) {
        List<Object[]> r = new ArrayList<>();
        r.add(new Object[]{"enabled", "Enabled", null});
        if (m.hud) {
            r.add(new Object[]{"color", "Text color", null});
            r.add(new Object[]{"shadow", "Text shadow", null});
            r.add(new Object[]{"bg", "Background", null});
            for (SkapModule.Setting st : m.common.values()) r.add(new Object[]{"set", st.name, st});
        }
        for (SkapModule.Setting st : m.settings.values()) r.add(new Object[]{"set", st.name, st});
        return r;
    }

    private int optTop() { return areaY + 44; }
    private int optBottom() { return areaY + areaH - 34; }
    private float maxOpt() {
        int rows = optionRows(optionsFor).size();
        return Math.max(0, rows * 24 + 6 - (optBottom() - optTop()));
    }

    private void renderOptions(DrawContext ctx, int mx, int my, float dt, float a) {
        SkapModule m = optionsFor;
        int ACC = pal[Theme.ACC], TXT = pal[Theme.TEXT], SUB = pal[Theme.SUB];
        int x0 = px + 8, w0 = pw - 16;
        ctx.fill(x0, areaY, x0 + w0, areaY + areaH, alpha(pal[Theme.PANEL], a * 0.6f));
        if (a > 0.85f) ctx.drawItem(m.stack(), x0 + 10, areaY + 10);
        text(ctx, m.name, x0 + 34, areaY + 9, alpha(TXT, a));
        text(ctx, textRenderer.trimToWidth(m.desc, w0 - 150), x0 + 34, areaY + 21, alpha(SUB, a));
        button(ctx, "back", x0 + w0 - 78, areaY + 8, 70, 18, "Back", true, mx, my, dt, a);
        ctx.fill(x0 + 10, areaY + 38, x0 + w0 - 10, areaY + 39, alpha(ACC, a * 0.5f));

        List<Object[]> rows = optionRows(m);
        int top = optTop(), bot = optBottom();
        ctx.enableScissor(x0, top, x0 + w0, bot);
        for (int i = 0; i < rows.size(); i++) {
            Object[] r = rows.get(i);
            String type = (String) r[0];
            int ry = areaY + 50 + i * 24 - Math.round(oCur);
            if (ry + 20 < top || ry > bot) continue;
            if (i % 2 == 0) ctx.fill(x0 + 8, ry - 3, x0 + w0 - 8, ry + 21, alpha(0xFFFFFFFF, a * 0.03f));
            text(ctx, (String) r[1], x0 + 16, ry + 5, alpha(TXT, a));
            int tx = x0 + w0 - 16 - 44;
            if (type.equals("enabled")) toggle(ctx, "o:en" + m.id, tx, ry, m.enabled, dt, a);
            else if (type.equals("bg")) toggle(ctx, "o:bg" + m.id, tx, ry, m.background, dt, a);
            else if (type.equals("shadow")) toggle(ctx, "o:sh" + m.id, tx, ry, m.shadow, dt, a);
            else if (type.equals("color")) {
                for (int j = 0; j < SkapModule.COLOR_NAMES.length; j++) {
                    int sx = x0 + w0 - 16 - (SkapModule.COLOR_NAMES.length - j) * 20 + 6, sy = ry + 1;
                    if (m.color == j) ctx.fill(sx - 2, sy - 2, sx + 16, sy + 16, alpha(0xFFFFFFFF, a));
                    ctx.fill(sx, sy, sx + 14, sy + 14, alpha(0xFF000000 | SkapModule.colorOf(j), a));
                }
            } else {
                SkapModule.Setting st = (SkapModule.Setting) r[2];
                if (st.type == SkapModule.Setting.BOOL) toggle(ctx, "o:" + m.id + ":" + st.name, tx, ry, st.b, dt, a);
                else if (st.type == SkapModule.Setting.SLIDER) {
                    int sx = x0 + w0 - 16 - 170, sw = 110;
                    slider(ctx, sx, ry + 4, sw, st.frac(), false, a);
                    text(ctx, st.display(), sx + sw + 12, ry + 5, alpha(SUB, a));
                } else {
                    button(ctx, "c:" + m.id + ":" + st.name, x0 + w0 - 16 - 120, ry, 120, 16, st.display(), true, mx, my, dt, a);
                }
            }
        }
        ctx.disableScissor();

        if (maxOpt() > 0) {
            int vh = bot - top;
            int bh = Math.max(14, vh * vh / (int) (maxOpt() + vh));
            int by = top + (int) ((vh - bh) * (oCur / maxOpt()));
            ctx.fill(x0 + w0 - 5, by, x0 + w0 - 3, by + bh, alpha(ACC, a * 0.7f));
        }

        int by = areaY + areaH - 28;
        if (m.hud) button(ctx, "move", x0 + 16, by, 120, 18, "Move on screen", true, mx, my, dt, a);
        if (m.hud) button(ctx, "resetpos", x0 + 144, by, 120, 18, "Reset position", true, mx, my, dt, a);
        button(ctx, "resetset", x0 + (m.hud ? 272 : 16), by, 120, 18, "Reset settings", true, mx, my, dt, a);
    }

    // ---------- Settings tab ----------
    private void renderSettingsTab(DrawContext ctx, int mx, int my, float dt, float a) {
        int ACC = pal[Theme.ACC], ACC2 = pal[Theme.ACC2], TXT = pal[Theme.TEXT], SUB = pal[Theme.SUB];
        ctx.fill(px + 8, areaY, px + pw - 8, areaY + areaH, alpha(pal[Theme.PANEL], a * 0.6f));
        int x = sliderX;
        text(ctx, "SKAPCLIENT SETTINGS", x, areaY + 12, alpha(ACC2, a));
        ctx.fill(x, areaY + 26, x + sliderW, areaY + 27, alpha(ACC, a * 0.5f));

        text(ctx, String.format("Animation speed: %.1fx", Config.speed), x, speedY - 14, alpha(TXT, a));
        slider(ctx, x, speedY, sliderW, (Config.speed - 0.5f) / 1.5f, false, a);

        text(ctx, "Animation style", x, styleBtnY - 14, alpha(TXT, a));
        button(ctx, "style", x, styleBtnY, 140, 18, Config.style.label + "  (click)", true, mx, my, dt, a);

        text(ctx, "Custom color (drag to pick a hue)", x, hueY - 14, alpha(TXT, a));
        slider(ctx, x, hueY, sliderW, Config.hue, true, a);

        button(ctx, "reset", x, resetBtnY, 140, 18, "Reset to defaults", true, mx, my, dt, a);
        button(ctx, "edit2", x, editBtnY, 140, 18, "Edit HUD layout", true, mx, my, dt, a);
        text(ctx, "Open menu: K     Zoom: C     Chat command: /skap", x, editBtnY + 30, alpha(SUB, a));
    }

    // ---------- Installed mods tab ----------
    private void renderInstalled(DrawContext ctx, int mx, int my, float dt, float a) {
        int ACC = pal[Theme.ACC], TXT = pal[Theme.TEXT], SUB = pal[Theme.SUB], ROW = pal[Theme.ROW];

        ctx.fill(listX, listY, listX + listW, listY + listH, alpha(pal[Theme.PANEL], a * 0.6f));
        ctx.enableScissor(listX, listY, listX + listW, listY + listH);
        if (!view.isEmpty()) {
            int hy = listY + Math.round(selY.v - scrollCur);
            ctx.fill(listX, hy, listX + listW, hy + ROW_H, alpha(ACC, a * 0.22f));
            ctx.fill(listX, hy, listX + 3, hy + ROW_H, alpha(ACC, a));
        } else {
            text(ctx, "No mods found", listX + 10, listY + 10, alpha(SUB, a));
        }
        for (int i = 0; i < view.size(); i++) {
            int ry = listY + i * ROW_H - Math.round(scrollCur);
            if (ry + ROW_H < listY || ry > listY + listH) continue;
            Anim h = rowHover[i];
            h.t = in(mx, my, listX, listY, listW, listH) && in(mx, my, listX, ry, listW, ROW_H) ? 1 : 0;
            h.tick(dt, 18);
            ctx.fill(listX, ry, listX + listW, ry + ROW_H, alpha(0xFFFFFFFF, a * clamp01(h.v) * 0.08f));
            int shift = Math.round(h.v * 3);
            Entry e = view.get(i);
            drawAvatar(ctx, e, listX + 8 + shift, ry + 5, 20, lerp(ROW, ACC, 0.5f + 0.5f * h.v), a, TXT);
            text(ctx, textRenderer.trimToWidth(e.name(), listW - 50), listX + 34 + shift, ry + 6, alpha(TXT, a));
            text(ctx, textRenderer.trimToWidth("v" + e.version(), listW - 50), listX + 34 + shift, ry + 17, alpha(SUB, a));
        }
        ctx.disableScissor();
        if (maxScroll() > 0) {
            int bh = Math.max(14, (int) (listH * (listH / (float) (view.size() * ROW_H))));
            int by = listY + (int) ((listH - bh) * (scrollCur / maxScroll()));
            ctx.fill(listX + listW - 3, by, listX + listW - 1, by + bh, alpha(ACC, a * 0.7f));
        }

        ctx.fill(detX, areaY, detX + detW, areaY + areaH, alpha(pal[Theme.PANEL], a * 0.6f));
        renderDetail(ctx, mx, my, dt, a);
    }

    private void drawAvatar(DrawContext ctx, Entry e, int x, int y, int size, int bg, float a, int txt) {
        Icon ic = icon(e);
        if (ic != null) {
            ctx.fill(x, y, x + size, y + size, alpha(0xFF000000, a * 0.35f));
            ctx.drawTexture(RenderPipelines.GUI_TEXTURED, ic.id(), x, y, 0f, 0f, size, size,
                    ic.w(), ic.h(), ic.w(), ic.h(), alpha(0xFFFFFFFF, a));
        } else {
            ctx.fill(x, y, x + size, y + size, alpha(bg, a));
            String l = e.name().isEmpty() ? "?" : e.name().substring(0, 1).toUpperCase();
            text(ctx, l, x + size / 2 - textRenderer.getWidth(l) / 2, y + size / 2 - 4, alpha(txt, a));
        }
    }

    private void renderDetail(DrawContext ctx, int mx, int my, float dt, float a) {
        Entry e = cur();
        if (e == null) return;
        int ACC = pal[Theme.ACC], ACC2 = pal[Theme.ACC2], TXT = pal[Theme.TEXT], SUB = pal[Theme.SUB];
        float d = ease(detail.v);
        float da = a * d;
        int dx = detX + 10 + Math.round((1f - d) * 10), dy = areaY + 10;

        drawAvatar(ctx, e, dx, dy, 34, ACC, da, TXT);
        text(ctx, textRenderer.trimToWidth(e.name(), detW - 70), dx + 44, dy + 3, alpha(TXT, da));
        text(ctx, textRenderer.trimToWidth(e.id() + "  ·  v" + e.version(), detW - 70), dx + 44, dy + 16, alpha(ACC2, da));
        text(ctx, textRenderer.trimToWidth("Authors: " + e.authors(), detW - 24), dx, dy + 44, alpha(SUB, da));
        text(ctx, textRenderer.trimToWidth("License: " + e.license(), detW - 24), dx, dy + 56, alpha(SUB, da));
        ctx.fill(dx, dy + 69, dx + detW - 20, dy + 70, alpha(ACC, da * 0.5f));

        List<OrderedText> lines = textRenderer.wrapLines(Text.literal(e.desc()), detW - 24);
        int ly = dy + 77, maxY = btnY - 10;
        for (OrderedText l : lines) {
            if (ly + 9 > maxY) break;
            if (da * 255 >= 8) ctx.drawText(textRenderer, l, dx, ly, alpha(TXT, da), false);
            ly += 11;
        }

        button(ctx, "b0", btnX0, btnY, btnW, btnH, e.cfg() != null ? "Settings" : "No settings", e.cfg() != null, mx, my, dt, da);
        button(ctx, "b1", btnX0 + btnW + 6, btnY, btnW, btnH, "Website", e.home() != null, mx, my, dt, da);
        button(ctx, "b2", btnX0 + 2 * (btnW + 6), btnY, btnW, btnH, "Open Folder", e.folder() != null, mx, my, dt, da);
    }

    // ================= input =================
    private void setSlider(int which, double mx) {
        float f = clamp01((float) ((mx - sliderX) / sliderW));
        if (which == 1) Config.speed = 0.5f + f * 1.5f;
        else { Config.hue = f; Config.theme = Theme.CUSTOM; }
    }

    private void switchTab(int t) {
        if (t == tab) return;
        tab = t;
        tabFade.v = 0; tabFade.t = 1;
        dragging = 0;
        dragSet = null;
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        double mx = click.x(), my = click.y();
        if (click.button() != 0) return super.mouseClicked(click, doubled);

        for (int i = 0; i < 3; i++) {
            if (in(mx, my, tabX[i], py + 6, tabW[i], 18)) { switchTab(i); return true; }
        }

        Theme[] themes = Theme.values();
        for (int i = 0; i < themes.length; i++) {
            if (in(mx, my, swBase + i * 20 - 2, py + 6, 16, 16)) {
                Config.theme = themes[i];
                if (themes[i] == Theme.CUSTOM) switchTab(1);
                Config.save();
                return true;
            }
        }

        if (tab == 0) return clickMods(click, doubled, mx, my);
        if (tab == 1) return clickSettings(click, doubled, mx, my);
        return clickInstalled(click, doubled, mx, my);
    }

    private boolean clickMods(Click click, boolean doubled, double mx, double my) {
        if (optionsFor != null) {
            SkapModule m = optionsFor;
            int x0 = px + 8, w0 = pw - 16;
            if (in(mx, my, x0 + w0 - 78, areaY + 8, 70, 18)) { optionsFor = null; Config.save(); return true; }
            int by = areaY + areaH - 28;
            if (m.hud && in(mx, my, x0 + 16, by, 120, 18)) { client.setScreen(new HudEditorScreen(this)); return true; }
            if (m.hud && in(mx, my, x0 + 144, by, 120, 18)) { m.resetPosition(); Config.save(); return true; }
            if (in(mx, my, x0 + (m.hud ? 272 : 16), by, 120, 18)) { m.resetSettings(); Config.save(); return true; }
            if (my < optTop() || my >= optBottom()) return true;
            List<Object[]> rows = optionRows(m);
            for (int i = 0; i < rows.size(); i++) {
                Object[] r = rows.get(i);
                String type = (String) r[0];
                int ry = areaY + 50 + i * 24 - Math.round(oCur);
                int tx = x0 + w0 - 16 - 44;
                if (type.equals("color")) {
                    for (int j = 0; j < SkapModule.COLOR_NAMES.length; j++) {
                        int sx = x0 + w0 - 16 - (SkapModule.COLOR_NAMES.length - j) * 20 + 6;
                        if (in(mx, my, sx - 2, ry - 1, 18, 18)) { m.color = j; Config.save(); return true; }
                    }
                } else if (type.equals("set")) {
                    SkapModule.Setting st = (SkapModule.Setting) r[2];
                    if (st.type == SkapModule.Setting.SLIDER) {
                        int sx = x0 + w0 - 16 - 170, sw = 110;
                        if (in(mx, my, sx - 4, ry, sw + 8, 18)) { dragSet = st; dragSX = sx; dragSW = sw; applyDrag(mx); return true; }
                    } else if (st.type == SkapModule.Setting.BOOL) {
                        if (in(mx, my, tx, ry, 44, 16)) { st.b = !st.b; Config.save(); return true; }
                    } else if (in(mx, my, x0 + w0 - 16 - 120, ry, 120, 16)) {
                        st.idx = (st.idx + 1) % st.choices.length; Config.save(); return true;
                    }
                } else if (in(mx, my, tx, ry, 44, 16)) {
                    if (type.equals("enabled")) m.enabled = !m.enabled;
                    else if (type.equals("bg")) m.background = !m.background;
                    else if (type.equals("shadow")) m.shadow = !m.shadow;
                    Config.save();
                    return true;
                }
            }
            return true;
        }

        if (in(mx, my, listX, areaY, listW, 22)) return super.mouseClicked(click, doubled);

        for (int i = 0; i < CATS.length; i++) {
            if (in(mx, my, pillX[i], areaY + 2, pillW[i], 18)) { category = CATS[i]; applyModFilter(); return true; }
        }
        if (in(mx, my, px + pw - 8 - 96, areaY + 2, 96, 18)) { client.setScreen(new HudEditorScreen(this)); return true; }

        if (in(mx, my, gridX, gridY, gridW, gridH)) {
            for (int i = 0; i < mview.size(); i++) {
                SkapModule m = mview.get(i);
                int cx = gridX + (i % 3) * (cardW + GAP);
                int cy = gridY + (i / 3) * (CARD_H + GAP) - Math.round(gCur);
                if (in(mx, my, cx + 8, cy + 42, cardW - 16, 16)) { optionsFor = m; oCur = 0; oTarget = 0; tabFade.v = 0; tabFade.t = 1; return true; }
                if (in(mx, my, cx + 8, cy + 64, cardW - 16, 18)) { m.enabled = !m.enabled; Config.save(); return true; }
            }
            return true;
        }
        return super.mouseClicked(click, doubled);
    }

    private boolean clickSettings(Click click, boolean doubled, double mx, double my) {
        if (in(mx, my, sliderX - 4, speedY - 6, sliderW + 8, 20)) { dragging = 1; setSlider(1, mx); return true; }
        if (in(mx, my, sliderX - 4, hueY - 6, sliderW + 8, 20)) { dragging = 2; setSlider(2, mx); return true; }
        if (in(mx, my, sliderX, styleBtnY, 140, 18)) { Config.style = Config.style.next(); Config.save(); return true; }
        if (in(mx, my, sliderX, resetBtnY, 140, 18)) { Config.reset(); Config.save(); return true; }
        if (in(mx, my, sliderX, editBtnY, 140, 18)) { client.setScreen(new HudEditorScreen(this)); return true; }
        return super.mouseClicked(click, doubled);
    }

    private boolean clickInstalled(Click click, boolean doubled, double mx, double my) {
        if (in(mx, my, listX, areaY, listW, 22)) return super.mouseClicked(click, doubled);

        if (in(mx, my, listX, listY, listW, listH)) {
            int idx = (int) ((my - listY + scrollCur) / ROW_H);
            if (idx >= 0 && idx < view.size() && idx != selected) {
                selected = idx;
                detail.v = 0; detail.t = 1;
            }
            return true;
        }

        Entry e = cur();
        if (e != null) {
            if (in(mx, my, btnX0, btnY, btnW, btnH) && e.cfg() != null) {
                try {
                    Class<?> iface = Class.forName("com.terraformersmc.modmenu.api.ConfigScreenFactory");
                    client.setScreen((Screen) iface.getMethod("create", Screen.class).invoke(e.cfg(), this));
                } catch (Throwable t) { t.printStackTrace(); }
                return true;
            }
            if (in(mx, my, btnX0 + btnW + 6, btnY, btnW, btnH) && e.home() != null) {
                ConfirmLinkScreen.open(this, e.home());
                return true;
            }
            if (in(mx, my, btnX0 + 2 * (btnW + 6), btnY, btnW, btnH) && e.folder() != null) {
                try { Util.getOperatingSystem().open(e.folder().toUri()); } catch (Throwable t) { t.printStackTrace(); }
                return true;
            }
        }
        return super.mouseClicked(click, doubled);
    }

    private void applyDrag(double mx) {
        if (dragSet == null) return;
        float f = clamp01((float) ((mx - dragSX) / dragSW));
        float v = dragSet.min + f * (dragSet.max - dragSet.min);
        if (dragSet.step > 0) v = Math.round(v / dragSet.step) * dragSet.step;
        dragSet.f = Math.max(dragSet.min, Math.min(dragSet.max, v));
    }

    @Override
    public boolean mouseDragged(Click click, double offsetX, double offsetY) {
        if (dragSet != null) { applyDrag(click.x()); return true; }
        if (dragging != 0) { setSlider(dragging, click.x()); return true; }
        return super.mouseDragged(click, offsetX, offsetY);
    }

    @Override
    public boolean mouseReleased(Click click) {
        if (dragSet != null) { dragSet = null; Config.save(); return true; }
        if (dragging != 0) { dragging = 0; Config.save(); return true; }
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double h, double v) {
        if (tab == 0 && optionsFor != null) oTarget -= (float) v * 30f;
        else if (tab == 0) gTarget -= (float) v * 34f;
        else if (tab == 2) scrollTarget -= (float) v * 34f;
        return true;
    }

    @Override
    public void close() {
        if (!closing) { closing = true; open.t = 0; Config.save(); }
    }

    @Override
    public boolean shouldPause() { return false; }
}
