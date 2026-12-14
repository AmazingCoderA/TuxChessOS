package com.tuxchessos;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

import java.io.InputStream;

/** Exact ChessOS 8x16 bitmap font (FONT_8X16 from font_data.h), drawn 1:1. */
public final class ChessFont {
    public static final int W = 8, H = 16;
    private final byte[] data = new byte[256 * H];
    private final boolean loaded;

    public ChessFont(android.content.Context ctx) {
        boolean ok = false;
        try (InputStream in = ctx.getAssets().open("font8x16.bin")) {
            int r = 0, off = 0;
            while (off < data.length && (r = in.read(data, off, data.length - off)) > 0) off += r;
            ok = off == data.length;
        } catch (Exception ignored) { }
        loaded = ok;
    }

    public boolean isLoaded() { return loaded; }

    public int width(String s) { return s.length() * W; }

    /** Draws text at pixel position using ChessOS font; 'size' scales each share block. */
    public void draw(Canvas c, float x, float y, String s, int color, int size) {
        Paint p = new Paint();
        p.setColor(color);
        for (int i = 0; i < s.length(); i++) {
            int ch = s.charAt(i) & 0xFF;
            int base = ch * H;
            for (int row = 0; row < H; row++) {
                int bits = data[base + row] & 0xFF;
                if (bits == 0) continue;
                for (int col = 0; col < W; col++) {
                    if ((bits & (0x80 >> col)) == 0) continue;
                    float px = x + (i * W + col) * size;
                    float py = y + row * size;
                    c.drawRect(px, py, px + size, py + size, p);
                }
            }
        }
    }

    public void draw(Canvas c, int col8, int row16, String s, int color) {
        draw(c, col8 * W, row16 * H, s, color, 1);
    }
}
