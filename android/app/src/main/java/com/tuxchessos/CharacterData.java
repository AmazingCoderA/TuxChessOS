package com.tuxchessos;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** One original ChessOS character: portraits + character.txt data. */
public final class CharacterData {
    public final String id, name, title;
    public final int elo;
    public final boolean maxStrength;
    public final Map<String, String[]> lines = new HashMap<>();
    public Bitmap defaultFace;

    private CharacterData(String id, Map<String, String> kv) {
        this.id = id;
        this.name = kv.getOrDefault("name", id);
        this.title = kv.getOrDefault("title", "");
        int e = 600;
        try { e = Integer.parseInt(kv.getOrDefault("elo", "600").trim()); } catch (Exception ignored) { }
        this.elo = e;
        this.maxStrength = "1".equals(kv.getOrDefault("max", "0").trim());
        for (String key : new String[]{"greet","taunt","humble","win","lose","draw","shocked","scared","defeat","smirk","victory"}) {
            String v = kv.get(key);
            if (v != null) lines.put(key, v.split("\\|"));
        }
    }

    public String firstLine(String key, String fallback) {
        String[] a = lines.get(key);
        return (a != null && a.length > 0 && !a[0].isEmpty()) ? a[0].trim() : fallback;
    }

    public static List<CharacterData> load(Context ctx) {
        List<CharacterData> out = new ArrayList<>();
        try {
            String index = readAll(ctx.getAssets().open("characters.index"));
            for (String id : index.split("\\n")) {
                id = id.trim();
                if (id.isEmpty()) continue;
                Map<String, String> kv = new HashMap<>();
                try (InputStream is = ctx.getAssets().open("characters/" + id + "/character.txt")) {
                    BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
                    String line;
                    while ((line = br.readLine()) != null) {
                        int eq = line.indexOf('=');
                        if (eq > 0) kv.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                    }
                }
                CharacterData c = new CharacterData(id, kv);
                try (InputStream is = ctx.getAssets().open("characters/" + id + "/default.bmp")) {
                    c.defaultFace = BitmapFactory.decodeStream(is);
                } catch (Exception ignored) { }
                out.add(c);
            }
        } catch (Exception ignored) { }
        return out;
    }

    private static String readAll(InputStream in) throws Exception {
        try (InputStream i = in) {
            byte[] b = new byte[4096];
            int n = i.read(b);
            return n <= 0 ? "" : new String(b, 0, n, "UTF-8");
        }
    }
}
