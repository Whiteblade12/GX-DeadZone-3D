package com.godex.gxfps;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

/**
 * v6 premium UI kit: chamfered "tactical" panels, metallic gradient buttons with animated sheen,
 * glow text and a set of vector icons (no extra bitmaps needed).
 */
public final class UiKit {

    public static final int GOLD = Color.rgb(255, 196, 54);
    public static final int GOLD_DEEP = Color.rgb(232, 128, 22);
    public static final int CYAN = Color.rgb(64, 214, 255);
    public static final int RED = Color.rgb(255, 72, 64);
    public static final int PANEL = Color.argb(205, 12, 17, 26);
    public static final int PANEL_HI = Color.argb(225, 26, 34, 50);
    public static final int TEXT = Color.rgb(236, 242, 252);
    public static final int TEXT_DIM = Color.rgb(150, 164, 186);

    public final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    public final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    public final Paint tpThin = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF tmp = new RectF();

    public UiKit() {
        tp.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        tpThin.setTypeface(Typeface.create("sans-serif-condensed", Typeface.NORMAL));
    }

    // ------------------------------------------------------------------ shapes
    public Path chamfer(RectF r, float cut) {
        path.reset();
        path.moveTo(r.left + cut, r.top);
        path.lineTo(r.right, r.top);
        path.lineTo(r.right, r.bottom - cut);
        path.lineTo(r.right - cut, r.bottom);
        path.lineTo(r.left, r.bottom);
        path.lineTo(r.left, r.top + cut);
        path.close();
        return path;
    }

    /** Dark glassy panel with chamfered corners, a top highlight line and an accent edge. */
    public void panel(Canvas c, RectF r, float cut, int accent, float alpha) {
        Path pt = chamfer(r, cut);
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, r.top, 0, r.bottom,
                Color.argb((int) (225 * alpha), 22, 30, 44), Color.argb((int) (235 * alpha), 8, 11, 18), Shader.TileMode.CLAMP));
        c.drawPath(pt, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, r.height() * 0.012f));
        p.setColor(Color.argb((int) (90 * alpha), 200, 215, 240));
        c.drawPath(pt, p);
        if (accent != 0) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(accent);
            p.setAlpha((int) (255 * alpha));
            c.drawRect(r.left, r.top + cut, r.left + Math.max(2f, r.width() * 0.012f), r.bottom, p);
        }
    }

    /** Primary metallic-gold call-to-action with sheen sweep. */
    public void goldButton(Canvas c, RectF r, String label, String sub, float t, boolean pressed) {
        float s = pressed ? 0.965f : 1f;
        c.save();
        c.scale(s, s, r.centerX(), r.centerY());
        float cut = r.height() * 0.28f;
        // glow
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(r.centerX(), r.centerY(), r.width() * 0.62f,
                Color.argb(110, 255, 170, 40), Color.argb(0, 255, 170, 40), Shader.TileMode.CLAMP));
        c.drawRect(r.left - r.width() * 0.2f, r.top - r.height() * 0.6f, r.right + r.width() * 0.2f, r.bottom + r.height() * 0.6f, p);
        Path pt = chamfer(r, cut);
        p.setShader(new LinearGradient(0, r.top, 0, r.bottom,
                new int[]{Color.rgb(255, 232, 120), Color.rgb(255, 186, 40), Color.rgb(226, 112, 14)},
                new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(pt, p);
        // sheen
        c.save();
        c.clipPath(pt);
        float ph = (t * 0.45f) % 1.6f - 0.3f;
        float sx = r.left + r.width() * ph;
        p.setShader(new LinearGradient(sx - r.height(), 0, sx + r.height(), 0,
                new int[]{Color.argb(0, 255, 255, 255), Color.argb(150, 255, 255, 255), Color.argb(0, 255, 255, 255)},
                null, Shader.TileMode.CLAMP));
        path.reset();
        path.moveTo(sx - r.height() * 0.8f, r.bottom);
        path.lineTo(sx, r.top);
        path.lineTo(sx + r.height() * 0.5f, r.top);
        path.lineTo(sx - r.height() * 0.3f, r.bottom);
        path.close();
        c.drawPath(path, p);
        c.restore();
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(r.height() * 0.035f);
        p.setColor(Color.argb(220, 255, 246, 200));
        c.drawPath(chamfer(r, cut), p);
        // label
        float ty = sub == null ? r.centerY() + r.height() * 0.15f : r.centerY() + r.height() * 0.04f;
        text(c, label, r.centerX(), ty, r.height() * (sub == null ? 0.42f : 0.36f), Color.rgb(36, 20, 4), Paint.Align.CENTER, false);
        if (sub != null) text(c, sub, r.centerX(), r.centerY() + r.height() * 0.32f, r.height() * 0.17f, Color.argb(200, 70, 36, 6), Paint.Align.CENTER, false);
        c.restore();
    }

    /** Secondary dark button with accent stroke. */
    public void darkButton(Canvas c, RectF r, String label, int accent, boolean pressed, boolean active) {
        float s = pressed ? 0.965f : 1f;
        c.save();
        c.scale(s, s, r.centerX(), r.centerY());
        float cut = r.height() * 0.26f;
        Path pt = chamfer(r, cut);
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, r.top, 0, r.bottom,
                active ? Color.argb(235, 54, 70, 98) : Color.argb(225, 30, 40, 58),
                active ? Color.argb(240, 22, 32, 50) : Color.argb(235, 12, 16, 26), Shader.TileMode.CLAMP));
        c.drawPath(pt, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.5f, r.height() * 0.03f));
        p.setColor(active ? accent : Color.argb(150, Color.red(accent), Color.green(accent), Color.blue(accent)));
        c.drawPath(pt, p);
        text(c, label, r.centerX(), r.centerY() + r.height() * 0.13f, r.height() * 0.34f, active ? Color.WHITE : TEXT, Paint.Align.CENTER, false);
        c.restore();
    }

    public void text(Canvas c, String s, float x, float y, float size, int color, Paint.Align al, boolean thin) {
        Paint t = thin ? tpThin : tp;
        t.setTextAlign(al);
        t.setTextSize(size);
        t.setColor(Color.argb(Math.min(170, Color.alpha(color)), 0, 0, 0));
        c.drawText(s, x + size * 0.05f, y + size * 0.07f, t);
        t.setColor(color);
        c.drawText(s, x, y, t);
    }

    /** Letter-spaced title text. */
    public void spaced(Canvas c, String s, float cx, float y, float size, float spacing, int color) {
        tp.setTextSize(size);
        tp.setTextAlign(Paint.Align.LEFT);
        float w = 0f;
        for (int i = 0; i < s.length(); i++) w += tp.measureText(s, i, i + 1) + (i < s.length() - 1 ? spacing : 0f);
        float x = cx - w * 0.5f;
        for (int i = 0; i < s.length(); i++) {
            String ch = s.substring(i, i + 1);
            tp.setColor(Color.argb(Math.min(160, Color.alpha(color)), 0, 0, 0));
            c.drawText(ch, x + size * 0.04f, y + size * 0.06f, tp);
            tp.setColor(color);
            c.drawText(ch, x, y, tp);
            x += tp.measureText(ch) + spacing;
        }
    }

    public void bar(Canvas c, RectF r, float frac, int col, int bg) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(bg);
        c.drawRect(r, p);
        tmp.set(r.left, r.top, r.left + r.width() * Math.max(0f, Math.min(1f, frac)), r.bottom);
        p.setShader(new LinearGradient(tmp.left, 0, Math.max(tmp.left + 1, tmp.right), 0,
                Color.argb(255, Color.red(col) / 2, Color.green(col) / 2, Color.blue(col) / 2), col, Shader.TileMode.CLAMP));
        c.drawRect(tmp, p);
        p.setShader(null);
    }

    public void slider(Canvas c, RectF track, float frac, String label, String value) {
        text(c, label, track.left, track.top - track.height() * 1.6f, track.height() * 2.2f, TEXT, Paint.Align.LEFT, false);
        text(c, value, track.right, track.top - track.height() * 1.6f, track.height() * 2.2f, GOLD, Paint.Align.RIGHT, false);
        bar(c, track, frac, GOLD, Color.argb(170, 40, 50, 66));
        float kx = track.left + track.width() * frac;
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.WHITE);
        c.drawCircle(kx, track.centerY(), track.height() * 1.5f, p);
        p.setColor(GOLD_DEEP);
        c.drawCircle(kx, track.centerY(), track.height() * 0.8f, p);
    }

    // ------------------------------------------------------------------ vector icons (drawn in a box centered at cx,cy with size s)
    private void stroke(int col, float w) {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(w);
        p.setColor(col);
    }

    private void fill(int col) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(col);
    }

    public void iconGear(Canvas c, float cx, float cy, float s, int col) {
        fill(col);
        for (int i = 0; i < 8; i++) {
            c.save();
            c.rotate(i * 45f, cx, cy);
            c.drawRect(cx - s * 0.09f, cy - s * 0.48f, cx + s * 0.09f, cy - s * 0.3f, p);
            c.restore();
        }
        stroke(col, s * 0.13f);
        c.drawCircle(cx, cy, s * 0.27f, p);
    }

    public void iconSound(Canvas c, float cx, float cy, float s, int col, boolean on) {
        fill(col);
        path.reset();
        path.moveTo(cx - s * 0.42f, cy - s * 0.14f);
        path.lineTo(cx - s * 0.2f, cy - s * 0.14f);
        path.lineTo(cx + s * 0.05f, cy - s * 0.38f);
        path.lineTo(cx + s * 0.05f, cy + s * 0.38f);
        path.lineTo(cx - s * 0.2f, cy + s * 0.14f);
        path.lineTo(cx - s * 0.42f, cy + s * 0.14f);
        path.close();
        c.drawPath(path, p);
        stroke(col, s * 0.07f);
        if (on) {
            tmp.set(cx - s * 0.1f, cy - s * 0.24f, cx + s * 0.32f, cy + s * 0.24f);
            c.drawArc(tmp, -50, 100, false, p);
            tmp.set(cx - s * 0.18f, cy - s * 0.4f, cx + s * 0.46f, cy + s * 0.4f);
            c.drawArc(tmp, -50, 100, false, p);
        } else {
            c.drawLine(cx + s * 0.16f, cy - s * 0.14f, cx + s * 0.42f, cy + s * 0.14f, p);
            c.drawLine(cx + s * 0.42f, cy - s * 0.14f, cx + s * 0.16f, cy + s * 0.14f, p);
        }
    }

    public void iconPeople(Canvas c, float cx, float cy, float s, int col) {
        fill(col);
        c.drawCircle(cx - s * 0.17f, cy - s * 0.18f, s * 0.13f, p);
        c.drawCircle(cx + s * 0.19f, cy - s * 0.2f, s * 0.11f, p);
        tmp.set(cx - s * 0.42f, cy - s * 0.02f, cx + s * 0.08f, cy + s * 0.48f);
        c.drawArc(tmp, 180, 180, true, p);
        tmp.set(cx - s * 0.02f, cy - s * 0.04f, cx + s * 0.42f, cy + s * 0.4f);
        c.drawArc(tmp, 180, 180, true, p);
    }

    public void iconTarget(Canvas c, float cx, float cy, float s, int col) {
        stroke(col, s * 0.07f);
        c.drawCircle(cx, cy, s * 0.36f, p);
        c.drawCircle(cx, cy, s * 0.2f, p);
        fill(col);
        c.drawCircle(cx, cy, s * 0.07f, p);
        stroke(col, s * 0.06f);
        c.drawLine(cx, cy - s * 0.5f, cx, cy - s * 0.3f, p);
        c.drawLine(cx, cy + s * 0.3f, cx, cy + s * 0.5f, p);
        c.drawLine(cx - s * 0.5f, cy, cx - s * 0.3f, cy, p);
        c.drawLine(cx + s * 0.3f, cy, cx + s * 0.5f, cy, p);
    }

    public void iconLayout(Canvas c, float cx, float cy, float s, int col) {
        stroke(col, s * 0.07f);
        tmp.set(cx - s * 0.44f, cy - s * 0.3f, cx + s * 0.44f, cy + s * 0.3f);
        c.drawRoundRect(tmp, s * 0.08f, s * 0.08f, p);
        fill(col);
        c.drawCircle(cx - s * 0.22f, cy + s * 0.08f, s * 0.1f, p);
        c.drawCircle(cx + s * 0.24f, cy + s * 0.1f, s * 0.12f, p);
        c.drawCircle(cx + s * 0.1f, cy - s * 0.12f, s * 0.06f, p);
    }

    public void iconInfo(Canvas c, float cx, float cy, float s, int col) {
        stroke(col, s * 0.07f);
        c.drawCircle(cx, cy, s * 0.4f, p);
        fill(col);
        c.drawCircle(cx, cy - s * 0.18f, s * 0.06f, p);
        c.drawRect(cx - s * 0.05f, cy - s * 0.06f, cx + s * 0.05f, cy + s * 0.24f, p);
    }

    public void iconProne(Canvas c, float cx, float cy, float s, int col) {
        fill(col);
        c.drawCircle(cx + s * 0.34f, cy - s * 0.02f, s * 0.1f, p);
        stroke(col, s * 0.12f);
        c.drawLine(cx + s * 0.2f, cy + s * 0.06f, cx - s * 0.28f, cy + s * 0.1f, p);
        c.drawLine(cx - s * 0.28f, cy + s * 0.1f, cx - s * 0.46f, cy + s * 0.04f, p);
        stroke(col, s * 0.07f);
        c.drawLine(cx + s * 0.16f, cy + s * 0.1f, cx + s * 0.32f, cy + s * 0.22f, p);
        stroke(col, s * 0.05f);
        c.drawLine(cx - s * 0.5f, cy + s * 0.28f, cx + s * 0.5f, cy + s * 0.28f, p);
    }

    public void iconChute(Canvas c, float cx, float cy, float s, int col) {
        fill(col);
        tmp.set(cx - s * 0.46f, cy - s * 0.46f, cx + s * 0.46f, cy + s * 0.06f);
        c.drawArc(tmp, 180, 180, true, p);
        stroke(col, s * 0.04f);
        c.drawLine(cx - s * 0.44f, cy - s * 0.2f, cx, cy + s * 0.26f, p);
        c.drawLine(cx + s * 0.44f, cy - s * 0.2f, cx, cy + s * 0.26f, p);
        c.drawLine(cx, cy - s * 0.2f, cx, cy + s * 0.26f, p);
        fill(col);
        c.drawCircle(cx, cy + s * 0.32f, s * 0.09f, p);
    }

    public void iconCrate(Canvas c, float cx, float cy, float s, int col) {
        stroke(col, s * 0.07f);
        tmp.set(cx - s * 0.4f, cy - s * 0.26f, cx + s * 0.4f, cy + s * 0.34f);
        c.drawRect(tmp, p);
        c.drawLine(cx - s * 0.4f, cy - s * 0.04f, cx + s * 0.4f, cy - s * 0.04f, p);
        c.drawLine(cx, cy - s * 0.26f, cx, cy + s * 0.34f, p);
        stroke(col, s * 0.05f);
        c.drawLine(cx - s * 0.2f, cy - s * 0.46f, cx, cy - s * 0.3f, p);
        c.drawLine(cx + s * 0.2f, cy - s * 0.46f, cx, cy - s * 0.3f, p);
    }

    /** GX shield wall: stacked stone blocks. */
    public void iconShield(Canvas c, float cx, float cy, float s, int col) {
        fill(col);
        float bw = s * 0.26f, bh = s * 0.17f, g = s * 0.035f;
        for (int r = 0; r < 3; r++) {
            float off = (r % 2 == 0) ? 0f : bw * 0.5f;
            for (int k = -2; k <= 1; k++) {
                float x0 = cx + k * (bw + g) + off - bw * 0.0f + g * 0.5f;
                float x1 = x0 + bw;
                float y1 = cy + s * 0.36f - r * (bh + g);
                float y0 = y1 - bh;
                float l = Math.max(x0, cx - s * 0.5f), rr = Math.min(x1, cx + s * 0.5f);
                if (rr > l) c.drawRect(l, y0, rr, y1, p);
            }
        }
    }

    public void iconHeal(Canvas c, float cx, float cy, float s, int col) {
        fill(col);
        tmp.set(cx - s * 0.36f, cy - s * 0.3f, cx + s * 0.36f, cy + s * 0.32f);
        c.drawRoundRect(tmp, s * 0.08f, s * 0.08f, p);
        fill(Color.rgb(220, 40, 40));
        c.drawRect(cx - s * 0.06f, cy - s * 0.2f, cx + s * 0.06f, cy + s * 0.22f, p);
        c.drawRect(cx - s * 0.2f, cy - s * 0.05f, cx + s * 0.2f, cy + s * 0.07f, p);
    }

    public void iconReload(Canvas c, float cx, float cy, float s, int col) {
        stroke(col, s * 0.09f);
        tmp.set(cx - s * 0.32f, cy - s * 0.32f, cx + s * 0.32f, cy + s * 0.32f);
        c.drawArc(tmp, -60, 290, false, p);
        fill(col);
        path.reset();
        path.moveTo(cx + s * 0.16f, cy - s * 0.44f);
        path.lineTo(cx + s * 0.4f, cy - s * 0.3f);
        path.lineTo(cx + s * 0.12f, cy - s * 0.14f);
        path.close();
        c.drawPath(path, p);
    }

    public void iconMap(Canvas c, float cx, float cy, float s, int col) {
        stroke(col, s * 0.06f);
        path.reset();
        path.moveTo(cx - s * 0.42f, cy - s * 0.3f);
        path.lineTo(cx - s * 0.14f, cy - s * 0.4f);
        path.lineTo(cx + s * 0.14f, cy - s * 0.3f);
        path.lineTo(cx + s * 0.42f, cy - s * 0.4f);
        path.lineTo(cx + s * 0.42f, cy + s * 0.3f);
        path.lineTo(cx + s * 0.14f, cy + s * 0.4f);
        path.lineTo(cx - s * 0.14f, cy + s * 0.3f);
        path.lineTo(cx - s * 0.42f, cy + s * 0.4f);
        path.close();
        c.drawPath(path, p);
        c.drawLine(cx - s * 0.14f, cy - s * 0.4f, cx - s * 0.14f, cy + s * 0.3f, p);
        c.drawLine(cx + s * 0.14f, cy - s * 0.3f, cx + s * 0.14f, cy + s * 0.4f, p);
    }

    public void iconArrow(Canvas c, float cx, float cy, float s, int col, boolean left) {
        stroke(col, s * 0.12f);
        float d = left ? -1f : 1f;
        c.drawLine(cx - d * s * 0.14f, cy - s * 0.3f, cx + d * s * 0.16f, cy, p);
        c.drawLine(cx + d * s * 0.16f, cy, cx - d * s * 0.14f, cy + s * 0.3f, p);
    }

    public void iconBack(Canvas c, float cx, float cy, float s, int col) {
        stroke(col, s * 0.1f);
        c.drawLine(cx - s * 0.32f, cy, cx + s * 0.34f, cy, p);
        c.drawLine(cx - s * 0.32f, cy, cx - s * 0.08f, cy - s * 0.24f, p);
        c.drawLine(cx - s * 0.32f, cy, cx - s * 0.08f, cy + s * 0.24f, p);
    }
}
