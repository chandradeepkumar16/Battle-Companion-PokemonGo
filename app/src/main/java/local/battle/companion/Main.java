package local.battle.companion;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class Main extends Activity {
    TextView status;
    TextView permBadge;

    private int dp(int n) { return UiTheme.dp(this, n); }

    private TextView label(String text, float size, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(size);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(null, Typeface.BOLD);
        return tv;
    }

    private LinearLayout featureChip(String tag, String detail, int accent) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(UiTheme.card(this, 0xff0c1322, 12, (accent & 0x00ffffff) | 0x44000000));
        c.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView t = label(tag, 9.5f, accent, true);
        t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        c.addView(t);
        TextView d = label(detail, 11, UiTheme.TEXT_SECONDARY, false);
        d.setPadding(0, dp(3), 0, 0);
        c.addView(d);
        return c;
    }

    public void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(UiTheme.BG_VOID);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(42), dp(20), dp(28));
        scroll.addView(box);
        setContentView(scroll);

        // Futuristic Pokédex Visor Header
        LinearLayout brandRow = new LinearLayout(this);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView crest = new ImageView(this);
        crest.setImageDrawable(UiTheme.pokeballIcon(this, 22, UiTheme.CYAN));
        LinearLayout.LayoutParams crp = new LinearLayout.LayoutParams(dp(22), dp(22));
        crp.rightMargin = dp(9);
        brandRow.addView(crest, crp);

        TextView ver = label("TACTICAL VISOR · GBL", 10, UiTheme.CYAN, true);
        ver.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        ver.setLetterSpacing(0.08f);
        ver.setBackground(UiTheme.card(this, 0x1a38bdf8, 6, 0x5538bdf8));
        ver.setPadding(dp(9), dp(4), dp(9), dp(4));
        brandRow.addView(ver);
        LinearLayout.LayoutParams brp = new LinearLayout.LayoutParams(-1, -2);
        brp.bottomMargin = dp(12);
        box.addView(brandRow, brp);

        box.addView(label("Battle Companion", 28, UiTheme.TEXT_PRIMARY, true));
        TextView subtitle = label("On-device Trainer Battle HUD with matchup, shield & switch-in intelligence.",
            12.5f, UiTheme.TEXT_MUTED, false);
        subtitle.setPadding(0, dp(4), 0, dp(18));
        box.addView(subtitle);

        // Status Card
        LinearLayout infoCard = new LinearLayout(this);
        infoCard.setOrientation(LinearLayout.VERTICAL);
        infoCard.setBackground(UiTheme.card(this, 0xff0b1220, 14, 0x5538bdf8));
        infoCard.setPadding(dp(15), dp(14), dp(15), dp(14));
        permBadge = label("", 11, UiTheme.EMERALD, true);
        permBadge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        infoCard.addView(permBadge);
        TextView dbInfo = label("100% local processing. Launch before selecting your battle team.",
            11.5f, UiTheme.TEXT_SECONDARY, false);
        dbInfo.setPadding(0, dp(6), 0, 0);
        infoCard.addView(dbInfo);
        box.addView(infoCard);

        // Feature Grid Row
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams glp0 = new LinearLayout.LayoutParams(-1, -2);
        glp0.topMargin = dp(12);
        LinearLayout leftChip = featureChip("SHIELD AI", "HP + type power advice", UiTheme.AMBER);
        LinearLayout rightChip = featureChip("SWITCH PICK", "Instant faint counter", UiTheme.EMERALD);
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(0, -2, 1f);
        chipLp.rightMargin = dp(8);
        grid.addView(leftChip, chipLp);
        grid.addView(rightChip, new LinearLayout.LayoutParams(0, -2, 1f));
        box.addView(grid, glp0);

        // Primary CTA
        Button start = new Button(this);
        start.setText("LAUNCH HUD OVERLAY");
        start.setAllCaps(false);
        start.setTextSize(14);
        start.setTypeface(null, Typeface.BOLD);
        start.setTextColor(0xff060a13);
        start.setBackground(UiTheme.gradientButton(this, UiTheme.CYAN, UiTheme.EMERALD, 12));
        start.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(14);
        start.setLayoutParams(slp);
        box.addView(start);

        Button sessions = new Button(this);
        sessions.setText("BATTLE HISTORY");
        sessions.setAllCaps(false);
        sessions.setTextSize(13);
        sessions.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        sessions.setTextColor(UiTheme.CYAN);
        sessions.setBackground(UiTheme.card(this, 0xff0b1220, 12, 0x5538bdf8));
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
        stop.setTextSize(12);
        stop.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        stop.setTextColor(UiTheme.TEXT_SECONDARY);
        stop.setBackground(UiTheme.card(this, 0xff0f172a, 12, 0x26ffffff));
        stop.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.topMargin = dp(10);
        stop.setLayoutParams(stlp);
        box.addView(stop);

        status = label("", 12, UiTheme.AMBER, false);
        status.setPadding(0, dp(10), 0, dp(4));
        box.addView(status);

        // Minimalist Controls Guide
        LinearLayout guide = new LinearLayout(this);
        guide.setOrientation(LinearLayout.VERTICAL);
        guide.setBackground(UiTheme.card(this, 0xff0b1220, 12, 0x22ffffff));
        guide.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = dp(8);
        guide.setLayoutParams(glp);
        TextView gTitle = label("VISOR CONTROLS", 9.5f, UiTheme.CYAN, true);
        gTitle.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        guide.addView(gTitle);
        TextView tips = label(
            "Drag header to reposition · Tap to expand energy & faint controls · P = effective power · ✓ seen · ? predicted",
            11, UiTheme.TEXT_MUTED, false);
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
        permBadge.setText(ok ? "READY // OVERLAY GRANTED" : "ACTION REQUIRED // GRANT OVERLAY");
        permBadge.setTextColor(ok ? UiTheme.EMERALD : UiTheme.AMBER);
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
