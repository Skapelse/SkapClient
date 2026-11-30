package com.skapclient;

import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public final class Config {
    public enum Style {
        SMOOTH("Smooth"), BOUNCY("Bouncy"), SNAPPY("Snappy"), OFF("Off");
        public final String label;
        Style(String l) { label = l; }
        public Style next() { return values()[(ordinal() + 1) % values().length]; }
    }

    public static Theme theme = Theme.PURPLE;
    public static Style style = Style.SMOOTH;
    public static float speed = 1.0f;
    public static float hue = 0.75f;
    public static final Properties P = new Properties();

    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("skapclient.properties"); }

    public static int[] colors() { return theme == Theme.CUSTOM ? Theme.custom(hue) : theme.colors; }

    public static void reset() { theme = Theme.PURPLE; style = Style.SMOOTH; speed = 1f; hue = 0.75f; }

    public static void load() {
        try {
            P.clear();
            if (!Files.exists(file())) return;
            try (Reader r = Files.newBufferedReader(file())) { P.load(r); }
            theme = Theme.valueOf(P.getProperty("theme", "PURPLE"));
            style = Style.valueOf(P.getProperty("style", "SMOOTH"));
            speed = Math.max(0.5f, Math.min(2f, Float.parseFloat(P.getProperty("speed", "1"))));
            hue = Math.max(0f, Math.min(1f, Float.parseFloat(P.getProperty("hue", "0.75"))));
        } catch (Exception ignored) { reset(); }
    }

    public static void save() {
        try {
            P.setProperty("theme", theme.name());
            P.setProperty("style", style.name());
            P.setProperty("speed", Float.toString(speed));
            P.setProperty("hue", Float.toString(hue));
            Modules.saveTo(P);
            try (Writer w = Files.newBufferedWriter(file())) { P.store(w, "SkapClient settings"); }
        } catch (Exception ignored) { }
    }
}
