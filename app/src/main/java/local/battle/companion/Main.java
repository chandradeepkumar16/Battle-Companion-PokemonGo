package local.battle.companion;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class Main extends Activity {
    TextView status;
    TextView permBadge;

    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable card(int bg, int radiusDp, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(bg);
        d.setCornerRadius(dp(radiusDp));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    private GradientDrawable gradientButton(int start, int end, int radiusDp) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{start, end});
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(size);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(null, Typeface.BOLD);
        return tv;
    }

    private LinearLayout featureChip(String title, String detail, int accent) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(card(0xff0f172a, 12, (accent & 0x00ffffff) | 0x55000000));
        c.setPadding(dp(12), dp(10), dp(12), dp(10));
        c.addView(label(title, 11, accent, true));
        TextView d = label(detail, 10, 0xff94a3b8, false);
        d.setPadding(0, dp(2), 0, 0);
        c.addView(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.bottomMargin = dp(8);
        c.setLayoutParams(lp);
        return c;
    }

    public void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xff050811);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(40), dp(20), dp(28));
        scroll.addView(box);
        setContentView(scroll);

        // Header badge
        TextView ver = label("BATTLE OVERLAY", 10, 0xff38bdf8, true);
        ver.setBackground(card(0x2238bdf8, 8, 0x5538bdf8));
        ver.setPadding(dp(10), dp(4), dp(10), dp(4));
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.bottomMargin = dp(10);
        ver.setLayoutParams(vlp);
        box.addView(ver);

        box.addView(label("Battle Companion", 30, 0xfff8fafc, true));
        TextView subtitle = label("Switch advice and estimated move damage during Trainer Battles.",
                12, 0xff94a3b8, false);
        subtitle.setPadding(0, dp(4), 0, dp(18));
        box.addView(subtitle);

        // Live status card
        LinearLayout infoCard = new LinearLayout(this);
        infoCard.setOrientation(LinearLayout.VERTICAL);
        infoCard.setBackground(card(0xff0b1220, 16, 0x6638bdf8));
        infoCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        permBadge = label("", 12, 0xff10b981, true);
        infoCard.addView(permBadge);
        TextView dbInfo = label("Runs on this phone. Open the overlay before choosing your battle team.",
                11, 0xffcbd5e1, false);
        dbInfo.setPadding(0, dp(6), 0, 0);
        infoCard.addView(dbInfo);
        box.addView(infoCard);

        // Buttons
        Button start = new Button(this);
        start.setText("LAUNCH HUD OVERLAY");
        start.setAllCaps(false);
        start.setTextSize(15);
        start.setTypeface(null, Typeface.BOLD);
        start.setTextColor(0xffffffff);
        start.setBackground(gradientButton(0xff0284c7, 0xff10b981, 14));
        start.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(10);
        start.setLayoutParams(slp);
        box.addView(start);

        Button sessions = new Button(this);
        sessions.setText("BATTLE HISTORY  ›");
        sessions.setAllCaps(false);
        sessions.setTextSize(14);
        sessions.setTypeface(null, Typeface.BOLD);
        sessions.setTextColor(0xff7dd3fc);
        sessions.setBackground(card(0xff0b1220, 12, 0x6638bdf8));
        sessions.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams historyLayout = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        historyLayout.topMargin = dp(10);
        sessions.setLayoutParams(historyLayout);
        sessions.setOnClickListener(v -> startActivity(new Intent(this, SessionActivity.class)));
        box.addView(sessions);

        Button stop = new Button(this);
        stop.setText("STOP OVERLAY");
        stop.setAllCaps(false);
        stop.setTextSize(13);
        stop.setTypeface(null, Typeface.BOLD);
        stop.setTextColor(0xffe2e8f0);
        stop.setBackground(card(0xff111827, 12, 0x33ffffff));
        stop.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.topMargin = dp(10);
        stop.setLayoutParams(stlp);
        box.addView(stop);

        status = label("", 12, 0xfffbbf24, false);
        status.setPadding(0, dp(10), 0, dp(4));
        box.addView(status);

        // Guide card
        LinearLayout guide = new LinearLayout(this);
        guide.setOrientation(LinearLayout.VERTICAL);
        guide.setBackground(card(0xff0b1220, 14, 0x22ffffff));
        guide.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = dp(8);
        guide.setLayoutParams(glp);
        guide.addView(label("WHILE BATTLING", 10, 0xff38bdf8, true));
        TextView tips = label(
                "Drag the overlay anywhere. Tap it to correct fainted teammates.\n"
                        + "~ means estimated effective damage; ? means predicted move; ✓ means seen in battle.",
                11, 0xff94a3b8, false);
        tips.setPadding(0, dp(6), 0, 0);
        guide.addView(tips);
        box.addView(guide);

        start.setOnClickListener(v -> {
            if (!Settings.canDrawOverlays(this)) {
                status.setText("Allow display over other apps, then return and tap Launch.");
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
                return;
            }
            MediaProjectionManager manager = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            startActivityForResult(manager.createScreenCaptureIntent(), 10);
        });
        stop.setOnClickListener(v -> {
            stopService(new Intent(this, Capture.class));
            status.setText("HUD overlay stopped.");
        });
        refreshBadge();
    }

    protected void onResume() {
        super.onResume();
        refreshBadge();
    }

    private void refreshBadge() {
        if (permBadge == null) return;
        boolean ok = Settings.canDrawOverlays(this);
        permBadge.setText(ok ? "● SYSTEM READY · OVERLAY GRANTED" : "● ACTION REQUIRED · GRANT OVERLAY");
        permBadge.setTextColor(ok ? 0xff10b981 : 0xfffbbf24);
    }

    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 10 && result == RESULT_OK && data != null) {
            Intent intent = new Intent(this, Capture.class);
            intent.putExtra("result", result);
            intent.putExtra("data", data);
            startForegroundService(intent);
            finish();
        }
    }
}
