package local.battle.companion;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

/** Minimalist futuristic Pokédex / Pokémon GO HUD visual tokens and vector drawables. */
final class UiTheme {
    static final int BG_VOID = 0xff060a13;
    static final int GLASS_DARK = 0xed080e1a;
    static final int GLASS_INNER = 0xa80f172a;
    static final int GLASS_IDLE = 0xdc080e1a;
    static final int BORDER_CYAN = 0x5538bdf8;
    static final int BORDER_SUBTLE = 0x26e2e8f0;
    static final int CYAN = 0xff38bdf8;
    static final int EMERALD = 0xff34d399;
    static final int AMBER = 0xfffbbf24;
    static final int ROSE = 0xfffb7185;
    static final int VIOLET = 0xffc084fc;
    static final int TEXT_PRIMARY = 0xfff8fafc;
    static final int TEXT_SECONDARY = 0xffcbd5e1;
    static final int TEXT_MUTED = 0xff94a3b8;

    private UiTheme() {}

    static int dp(Context c, float n) {
        return Math.round(n * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable card(Context c, int bg, float radiusDp, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(bg);
        d.setCornerRadius(dp(c, radiusDp));
        if (strokeColor != 0) d.setStroke(Math.max(1, dp(c, 0.8f)), strokeColor);
        return d;
    }

    static GradientDrawable gradientButton(Context c, int start, int end, float radiusDp) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{start, end});
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    /** Authentic Pokémon type neon accent color for dark-glass HUD badges. */
    static int typeColor(String type) {
        if (type == null) return 0xff94a3b8;
        switch (type.toLowerCase(Locale.ROOT).trim()) {
            case "normal": return 0xffa8a878;
            case "fire": return 0xfff08030;
            case "water": return 0xff6890f0;
            case "grass": return 0xff78c850;
            case "electric": return 0xfff8d030;
            case "ice": return 0xff98d8d8;
            case "fighting": return 0xffe04838;
            case "poison": return 0xffc060c0;
            case "ground": return 0xffe0c068;
            case "flying": return 0xffa890f0;
            case "psychic": return 0xfff85888;
            case "bug": return 0xffa8b820;
            case "rock": return 0xffc8b048;
            case "ghost": return 0xff9a7ec8;
            case "dragon": return 0xff8b68ff;
            case "steel": return 0xffb8b8d0;
            case "dark": return 0xffa08878;
            case "fairy": return 0xffee99ac;
            default: return 0xff94a3b8;
        }
    }

    /** Translucent glass pill for a single Pokémon type (e.g., DRAGON, ICE). */
    static TextView typePill(Context c, String type) {
        int color = typeColor(type);
        int bg = (color & 0x00ffffff) | 0x26000000;
        int stroke = (color & 0x00ffffff) | 0x66000000;
        TextView tv = new TextView(c);
        tv.setText(type.toUpperCase(Locale.ROOT));
        tv.setTextSize(8.5f);
        tv.setTextColor(color);
        tv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tv.setPadding(dp(c, 5), dp(c, 1.5f), dp(c, 5), dp(c, 1.5f));
        tv.setBackground(card(c, bg, 5, stroke));
        return tv;
    }

    /** Minimalist vector Pokéball crest drawable for futuristic Pokémon GO identity. */
    static Drawable pokeballIcon(Context c, int sizeDp, int accentColor) {
        int px = dp(c, sizeDp);
        return new Drawable() {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override public int getIntrinsicWidth() { return px; }
            @Override public int getIntrinsicHeight() { return px; }
            @Override public void draw(Canvas canvas) {
                float cx = getBounds().exactCenterX();
                float cy = getBounds().exactCenterY();
                float r = Math.min(getBounds().width(), getBounds().height()) * 0.44f;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1.5f, r * 0.19f));
                p.setColor(accentColor);
                // Top & bottom arcs leaving a sleek horizontal gap
                RectF oval = new RectF(cx - r, cy - r, cx + r, cy + r);
                canvas.drawArc(oval, 198, 144, false, p);
                canvas.drawArc(oval, 18, 144, false, p);
                // Equator ticks
                float inner = r * 0.38f;
                canvas.drawLine(cx - r, cy, cx - inner, cy, p);
                canvas.drawLine(cx + inner, cy, cx + r, cy, p);
                // Glowing center core
                p.setStyle(Paint.Style.FILL);
                canvas.drawCircle(cx, cy, r * 0.24f, p);
            }
            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(ColorFilter cf) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }

    /** Minimalist vector hexagon matching Pokémon GO's Protect Shield silhouette. */
    static Drawable shieldHexIcon(Context c, int sizeDp, int color, boolean filled) {
        int px = dp(c, sizeDp);
        return new Drawable() {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            final Path path = new Path();
            @Override public int getIntrinsicWidth() { return px; }
            @Override public int getIntrinsicHeight() { return px; }
            @Override public void draw(Canvas canvas) {
                float cx = getBounds().exactCenterX();
                float cy = getBounds().exactCenterY();
                float r = Math.min(getBounds().width(), getBounds().height()) * 0.44f;
                path.reset();
                for (int i = 0; i < 6; i++) {
                    double a = Math.toRadians(60 * i - 90);
                    float x = (float) (cx + r * Math.cos(a));
                    float y = (float) (cy + r * Math.sin(a));
                    if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                path.close();
                if (filled) {
                    p.setStyle(Paint.Style.FILL);
                    p.setColor((color & 0x00ffffff) | 0x44000000);
                    canvas.drawPath(path, p);
                }
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1.5f, r * 0.24f));
                p.setColor(color);
                canvas.drawPath(path, p);
            }
            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(ColorFilter cf) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }

    /** Minimalist vector circular refresh/rescan icon. */
    static Drawable refreshIcon(Context c, int sizeDp, int color) {
        int px = dp(c, sizeDp);
        return new Drawable() {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            final Path arrow = new Path();
            @Override public int getIntrinsicWidth() { return px; }
            @Override public int getIntrinsicHeight() { return px; }
            @Override public void draw(Canvas canvas) {
                float cx = getBounds().exactCenterX();
                float cy = getBounds().exactCenterY();
                float r = Math.min(getBounds().width(), getBounds().height()) * 0.36f;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1.5f, r * 0.26f));
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setColor(color);
                RectF oval = new RectF(cx - r, cy - r, cx + r, cy + r);
                canvas.drawArc(oval, -50, 290, false, p);
                // Small arrowhead at the arc start (-50 deg)
                double rad = Math.toRadians(-50);
                float ax = (float) (cx + r * Math.cos(rad));
                float ay = (float) (cy + r * Math.sin(rad));
                float tip = Math.max(2.5f, r * 0.42f);
                arrow.reset();
                arrow.moveTo(ax, ay);
                arrow.lineTo(ax - tip * 0.9f, ay - tip * 0.2f);
                arrow.moveTo(ax, ay);
                arrow.lineTo(ax - tip * 0.1f, ay - tip * 0.95f);
                canvas.drawPath(arrow, p);
            }
            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(ColorFilter cf) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }

    /** Sleek 3dp glowing HP micro-bar (green -> amber -> rose). */
    static View hpBar(Context c, Float hpFraction) {
        LinearLayout track = new LinearLayout(c);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(card(c, 0x3394a3b8, 2, 0));
        int heightPx = Math.max(3, dp(c, 2.5f));
        track.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, heightPx));
        if (hpFraction != null) {
            float f = Math.max(0.02f, Math.min(1f, hpFraction));
            int fillColor = f > 0.50f ? EMERALD : f > 0.25f ? AMBER : ROSE;
            View fill = new View(c);
            fill.setBackground(card(c, fillColor, 2, 0));
            track.addView(fill, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, f));
            if (f < 0.99f) {
                View rest = new View(c);
                track.addView(rest, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f - f));
            }
        }
        return track;
    }

    /** Populates a horizontal container with clean type pills for a Pokémon. */
    static void populateTypes(Context c, LinearLayout container, String typesCsv) {
        container.removeAllViews();
        if (typesCsv == null || typesCsv.isEmpty()) {
            container.setVisibility(View.GONE);
            return;
        }
        container.setVisibility(View.VISIBLE);
        String[] parts = typesCsv.split(",");
        for (int i = 0; i < parts.length; i++) {
            String t = parts[i].trim();
            if (t.isEmpty()) continue;
            TextView pill = typePill(c, t);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            if (i > 0) lp.leftMargin = dp(c, 4);
            container.addView(pill, lp);
        }
    }
}
