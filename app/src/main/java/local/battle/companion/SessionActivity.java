package local.battle.companion;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.text.DateFormat;
import java.util.*;

/**
 * Pokédex Visor Battle History & Replay Timeline.
 * Displays complete player & opponent teams with PokéAPI artwork, type chips,
 * shields used, charged moves observed, and step-by-step replay.
 */
public class SessionActivity extends Activity {
    private SessionStore store;
    private Dex dex;
    private LinearLayout list;
    private boolean viewingBattle;

    private int dp(float n) { return UiTheme.dp(this, n); }

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        store = new SessionStore(this);
        dex = new Dex(this);
        showHistory();
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    private TextView monoBadge(String value, int color, int bgColor, int strokeColor) {
        TextView t = text(value, 9.5f, color, true);
        t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        t.setGravity(Gravity.CENTER);
        t.setBackground(UiTheme.card(this, bgColor, 6, strokeColor));
        t.setPadding(dp(7), dp(3), dp(7), dp(3));
        return t;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams full(int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(topDp);
        return p;
    }

    private void screen(String title, String subtitle, Runnable back) {
        LinearLayout root = column();
        root.setBackgroundColor(UiTheme.BG_VOID);
        setContentView(root);

        LinearLayout header = column();
        header.setPadding(dp(18), dp(38), dp(18), dp(14));
        header.setBackgroundColor(0xff091120);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView backBtn = text("‹", 28, UiTheme.CYAN, true);
        backBtn.setGravity(Gravity.CENTER);
        backBtn.setBackground(UiTheme.card(this, 0xff101c30, 10, UiTheme.BORDER_CYAN));
        titleRow.addView(backBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));
        backBtn.setOnClickListener(v -> back.run());

        LinearLayout titles = column();
        titles.setPadding(dp(12), 0, 0, 0);
        TextView tag = text("BATTLE ARCHIVE // VISOR LOG", 9, UiTheme.CYAN, true);
        tag.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        titles.addView(tag);
        titles.addView(text(title, 20, UiTheme.TEXT_PRIMARY, true));
        titleRow.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));

        ImageView crest = new ImageView(this);
        crest.setImageDrawable(UiTheme.pokeballIcon(this, 22, UiTheme.CYAN));
        titleRow.addView(crest, new LinearLayout.LayoutParams(dp(22), dp(22)));

        header.addView(titleRow);
        TextView sub = text(subtitle, 11.5f, UiTheme.TEXT_MUTED, false);
        header.addView(sub, full(8));
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));

        View hairline = new View(this);
        hairline.setBackgroundColor(0x3338bdf8);
        root.addView(hairline, new LinearLayout.LayoutParams(-1, dp(1)));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        list = column();
        list.setPadding(dp(16), dp(14), dp(16), dp(40));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
    }

    private static final class BattleSummary {
        final List<String> playerTeam = new ArrayList<>();
        final List<String> foeTeam = new ArrayList<>();
        final Set<String> faintedPlayer = new HashSet<>();
        final LinkedHashSet<String> playerMoves = new LinkedHashSet<>();
        final LinkedHashSet<String> foeMoves = new LinkedHashSet<>();
        int playerShieldsUsed, foeShieldsUsed;
        String result = "UNCONFIRMED";
        long durationSec;
    }

    private BattleSummary summarize(List<BattleEngine.Event> events) {
        BattleSummary s = new BattleSummary();
        Set<String> pSeen = new HashSet<>(), fSeen = new HashSet<>();
        for (BattleEngine.Event e : events) {
            String mon = e.pokemon == null ? "" : e.pokemon.trim();
            if ((e.kind == BattleEngine.Kind.ROSTER || e.kind == BattleEngine.Kind.SWITCH || e.kind == BattleEngine.Kind.START)
                && !mon.isEmpty()) {
                if (e.side == BattleEngine.Side.PLAYER) {
                    if (pSeen.add(mon) && s.playerTeam.size() < 3) s.playerTeam.add(mon);
                } else {
                    if (fSeen.add(mon) && s.foeTeam.size() < 3) s.foeTeam.add(mon);
                }
            }
            if (e.kind == BattleEngine.Kind.FAINT && e.side == BattleEngine.Side.PLAYER && !mon.isEmpty()) {
                s.faintedPlayer.add(mon);
            }
            if (e.kind == BattleEngine.Kind.SHIELD) {
                if (e.side == BattleEngine.Side.PLAYER) s.playerShieldsUsed++;
                else s.foeShieldsUsed++;
            }
            if (e.kind == BattleEngine.Kind.CHARGED && e.move != null && !e.move.isEmpty()) {
                if (e.side == BattleEngine.Side.PLAYER) s.playerMoves.add(e.move);
                else s.foeMoves.add(e.move);
            }
            if (e.kind == BattleEngine.Kind.END && ("Victory".equals(e.move) || "Defeat".equals(e.move))) {
                s.result = e.move.toUpperCase(Locale.ROOT);
            }
        }
        s.durationSec = events.isEmpty() ? 0 : Math.max(0, events.get(events.size() - 1).ms / 1000);
        return s;
    }

    private int primaryTypeColor(String species, int fallback) {
        String types = dex.typesOf(species);
        if (types.isEmpty()) return fallback;
        String first = types.split(",")[0].trim();
        return UiTheme.typeColor(first);
    }

    /** Renders a compact Pokémon card slot with PokéAPI artwork, name, type bar, and optional KO tag. */
    private LinearLayout pokemonSlot(String species, boolean isPlayer, boolean fainted, int imgSizeDp) {
        LinearLayout slot = column();
        slot.setGravity(Gravity.CENTER_HORIZONTAL);
        int typeColor = primaryTypeColor(species, isPlayer ? UiTheme.CYAN : UiTheme.ROSE);
        int bg = (typeColor & 0x00ffffff) | (fainted ? 0x12000000 : 0x1e000000);
        int stroke = (typeColor & 0x00ffffff) | (fainted ? 0x33000000 : 0x66000000);
        slot.setBackground(UiTheme.card(this, bg, 10, stroke));
        slot.setPadding(dp(6), dp(6), dp(6), dp(6));

        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (fainted) img.setAlpha(0.45f);
        PokemonSprites.load(this, dex, species, typeColor, img);
        slot.addView(img, new LinearLayout.LayoutParams(dp(imgSizeDp), dp(imgSizeDp)));

        TextView nm = text(species, 10.5f, fainted ? UiTheme.TEXT_MUTED : UiTheme.TEXT_PRIMARY, true);
        nm.setGravity(Gravity.CENTER);
        nm.setSingleLine(true);
        nm.setEllipsize(TextUtils.TruncateAt.END);
        nm.setPadding(0, dp(3), 0, 0);
        slot.addView(nm, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout typesRow = new LinearLayout(this);
        typesRow.setOrientation(LinearLayout.HORIZONTAL);
        typesRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(-1, -2);
        trlp.topMargin = dp(3);
        String tCsv = dex.typesOf(species);
        if (!tCsv.isEmpty()) {
            String firstType = tCsv.split(",")[0].trim();
            TextView pill = UiTheme.typePill(this, firstType);
            typesRow.addView(pill);
        }
        if (fainted) {
            TextView ko = text("KO", 8, UiTheme.ROSE, true);
            ko.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            ko.setPadding(dp(4), 0, 0, 0);
            typesRow.addView(ko);
        }
        slot.addView(typesRow, trlp);
        return slot;
    }

    private LinearLayout teamStrip(String headerLabel, int accentColor, List<String> team,
                                   Set<String> fainted, boolean isPlayer, int imgSizeDp) {
        LinearLayout wrap = column();
        TextView lbl = text(headerLabel, 9, accentColor, true);
        lbl.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        wrap.addView(lbl);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        if (team.isEmpty()) {
            TextView none = text("No Pokémon identified", 10.5f, UiTheme.TEXT_MUTED, false);
            none.setPadding(0, dp(4), 0, 0);
            row.addView(none);
        } else {
            for (int i = 0; i < 3; i++) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
                if (i > 0) lp.leftMargin = dp(6);
                if (i < team.size()) {
                    String mon = team.get(i);
                    row.addView(pokemonSlot(mon, isPlayer, fainted != null && fainted.contains(mon), imgSizeDp), lp);
                } else {
                    LinearLayout empty = column();
                    empty.setGravity(Gravity.CENTER);
                    empty.setBackground(UiTheme.card(this, 0x1094a3b8, 10, 0x2294a3b8));
                    empty.setPadding(dp(6), dp(14), dp(6), dp(14));
                    TextView q = text("?", 14, UiTheme.TEXT_MUTED, true);
                    q.setGravity(Gravity.CENTER);
                    empty.addView(q);
                    TextView un = text("Unseen", 9.5f, UiTheme.TEXT_MUTED, false);
                    un.setGravity(Gravity.CENTER);
                    empty.addView(un);
                    row.addView(empty, lp);
                }
            }
        }
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = dp(5);
        wrap.addView(row, rlp);
        return wrap;
    }

    private void showHistory() {
        viewingBattle = false;
        screen("Battle History", "Recorded teams, matchups, shields & charged moves", this::finish);
        List<SessionStore.SessionRow> sessions = store.completed();

        LinearLayout countRow = new LinearLayout(this);
        countRow.setGravity(Gravity.CENTER_VERTICAL);
        countRow.addView(monoBadge(sessions.size() + " RECORDED BATTLES", UiTheme.CYAN, 0x2238bdf8, UiTheme.BORDER_CYAN));
        list.addView(countRow, full(0));

        if (sessions.isEmpty()) {
            LinearLayout empty = column();
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(18), dp(28), dp(18), dp(28));
            empty.setBackground(UiTheme.card(this, 0xff0b1220, 14, UiTheme.BORDER_CYAN));
            ImageView mark = new ImageView(this);
            mark.setImageDrawable(UiTheme.pokeballIcon(this, 36, UiTheme.CYAN));
            empty.addView(mark, new LinearLayout.LayoutParams(dp(36), dp(36)));
            TextView heading = text("No battles recorded yet", 16, UiTheme.TEXT_PRIMARY, true);
            heading.setGravity(Gravity.CENTER);
            empty.addView(heading, full(12));
            TextView detail = text("Launch the HUD before selecting your team. Complete battles appear here with PokéAPI sprites.", 12, UiTheme.TEXT_MUTED, false);
            detail.setGravity(Gravity.CENTER);
            empty.addView(detail, full(6));
            list.addView(empty, full(16));
        }

        for (SessionStore.SessionRow row : sessions) addBattleCard(row);

        if (!sessions.isEmpty()) {
            TextView clear = text("CLEAR ALL HISTORY", 11, UiTheme.ROSE, true);
            clear.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            clear.setGravity(Gravity.CENTER);
            clear.setBackground(UiTheme.card(this, 0x1afb7185, 10, 0x55fb7185));
            clear.setContentDescription("Delete all battle history");
            clear.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Delete all battle history?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (d, w) -> { store.deleteAll(); showHistory(); })
                .show());
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, dp(46));
            clp.topMargin = dp(18);
            clp.bottomMargin = dp(16);
            list.addView(clear, clp);
        }
    }

    private void addBattleCard(SessionStore.SessionRow row) {
        List<BattleEngine.Event> events = store.load(row.id);
        BattleSummary s = summarize(events);

        int resColor = "VICTORY".equals(s.result) ? UiTheme.EMERALD
            : "DEFEAT".equals(s.result) ? UiTheme.ROSE : UiTheme.TEXT_MUTED;
        int cardBorder = "VICTORY".equals(s.result) ? 0x5534d399
            : "DEFEAT".equals(s.result) ? 0x55fb7185 : UiTheme.BORDER_SUBTLE;

        LinearLayout card = column();
        card.setPadding(dp(13), dp(13), dp(13), dp(13));
        card.setBackground(UiTheme.card(this, 0xff0b1220, 14, cardBorder));

        // Header Meta Row: Timestamp · Duration · Result Pill
        LinearLayout meta = new LinearLayout(this);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        String date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(row.updated));
        meta.addView(text(date + "  ·  " + formatDuration(s.durationSec), 11, UiTheme.TEXT_MUTED, false),
            new LinearLayout.LayoutParams(0, -2, 1f));
        meta.addView(monoBadge(s.result, resColor, (resColor & 0x00ffffff) | 0x22000000,
            (resColor & 0x00ffffff) | 0x66000000));
        card.addView(meta);

        // Teams with Official Pokémon Artwork
        card.addView(teamStrip("YOUR TEAM", UiTheme.EMERALD, s.playerTeam, s.faintedPlayer, true, 48), full(10));

        LinearLayout vsDiv = new LinearLayout(this);
        vsDiv.setGravity(Gravity.CENTER_VERTICAL);
        View l1 = new View(this); l1.setBackgroundColor(0x22e2e8f0);
        View l2 = new View(this); l2.setBackgroundColor(0x22e2e8f0);
        TextView vs = text("  VS  ", 9, UiTheme.TEXT_MUTED, true);
        vs.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        vsDiv.addView(l1, new LinearLayout.LayoutParams(0, dp(1), 1f));
        vsDiv.addView(vs);
        vsDiv.addView(l2, new LinearLayout.LayoutParams(0, dp(1), 1f));
        card.addView(vsDiv, full(8));

        card.addView(teamStrip("OPPONENT TEAM", UiTheme.ROSE, s.foeTeam, null, false, 48), full(6));

        // Informative Tactical Chips Footer
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        String shieldsSummary = "SHD YOU " + s.playerShieldsUsed + "/2 · FOE " + s.foeShieldsUsed + "/2";
        TextView shChip = monoBadge(shieldsSummary, UiTheme.VIOLET, 0x1ac084fc, 0x44c084fc);
        footer.addView(shChip);

        StringBuilder movesSummary = new StringBuilder();
        if (!s.playerMoves.isEmpty() || !s.foeMoves.isEmpty()) {
            movesSummary.append("  ·  ");
            List<String> allMoves = new ArrayList<>(s.playerMoves);
            allMoves.addAll(s.foeMoves);
            movesSummary.append(TextUtils.join(", ", allMoves.subList(0, Math.min(3, allMoves.size()))));
        } else {
            movesSummary.append("  ·  ").append(events.size()).append(" events");
        }
        TextView mvText = text(movesSummary.toString(), 10, UiTheme.TEXT_MUTED, false);
        mvText.setSingleLine(true);
        mvText.setEllipsize(TextUtils.TruncateAt.END);
        footer.addView(mvText, new LinearLayout.LayoutParams(0, -2, 1f));
        card.addView(footer, full(10));

        card.setOnClickListener(v -> showBattle(row.id));
        list.addView(card, full(12));
    }

    private void showBattle(String id) {
        viewingBattle = true;
        List<BattleEngine.Event> events = store.load(id);
        BattleSummary s = summarize(events);
        String pLead = s.playerTeam.isEmpty() ? "Unknown" : s.playerTeam.get(0);
        String fLead = s.foeTeam.isEmpty() ? "Unknown" : s.foeTeam.get(0);
        screen("Battle Detail", pLead + " vs " + fLead + "  ·  " + s.result, this::showHistory);

        // Full Teams Overview Card with larger PokéAPI sprites
        LinearLayout overview = column();
        overview.setPadding(dp(13), dp(13), dp(13), dp(13));
        overview.setBackground(UiTheme.card(this, 0xff0b1220, 14, UiTheme.BORDER_CYAN));
        overview.addView(teamStrip("YOUR TEAM", UiTheme.EMERALD, s.playerTeam, s.faintedPlayer, true, 56));
        overview.addView(teamStrip("OPPONENT TEAM", UiTheme.ROSE, s.foeTeam, null, false, 56), full(10));

        LinearLayout statsRow = new LinearLayout(this);
        statsRow.setOrientation(LinearLayout.HORIZONTAL);
        statsRow.addView(monoBadge("TIME " + formatDuration(s.durationSec), UiTheme.CYAN, 0x1a38bdf8, 0x4438bdf8));
        TextView sh = monoBadge("SHD " + s.playerShieldsUsed + " vs " + s.foeShieldsUsed, UiTheme.VIOLET, 0x1ac084fc, 0x44c084fc);
        LinearLayout.LayoutParams shlp = new LinearLayout.LayoutParams(-2, -2);
        shlp.leftMargin = dp(6);
        statsRow.addView(sh, shlp);
        TextView ev = monoBadge(events.size() + " EVENTS", UiTheme.TEXT_SECONDARY, 0x1a94a3b8, 0x3394a3b8);
        LinearLayout.LayoutParams evlp = new LinearLayout.LayoutParams(-2, -2);
        evlp.leftMargin = dp(6);
        statsRow.addView(ev, evlp);
        overview.addView(statsRow, full(10));
        list.addView(overview, full(0));

        // Interactive Replay Matchup Card
        LinearLayout replayBox = column();
        replayBox.setPadding(dp(13), dp(12), dp(13), dp(12));
        replayBox.setBackground(UiTheme.card(this, 0xff0f172a, 14, UiTheme.BORDER_SUBTLE));
        TextView rTag = text("TIMELINE REPLAY", 9.5f, UiTheme.CYAN, true);
        rTag.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        replayBox.addView(rTag);

        LinearLayout activeFaceoff = new LinearLayout(this);
        activeFaceoff.setGravity(Gravity.CENTER_VERTICAL);
        ImageView leftSprite = new ImageView(this);
        ImageView rightSprite = new ImageView(this);
        TextView faceoffText = text("", 11.5f, UiTheme.TEXT_PRIMARY, true);
        faceoffText.setGravity(Gravity.CENTER);
        activeFaceoff.addView(leftSprite, new LinearLayout.LayoutParams(dp(44), dp(44)));
        activeFaceoff.addView(faceoffText, new LinearLayout.LayoutParams(0, -2, 1f));
        activeFaceoff.addView(rightSprite, new LinearLayout.LayoutParams(dp(44), dp(44)));
        replayBox.addView(activeFaceoff, full(8));

        SeekBar seek = new SeekBar(this);
        seek.setMax(events.size());
        replayBox.addView(seek, full(6));
        list.addView(replayBox, full(12));

        LinearLayout timeline = column();
        list.addView(timeline, full(8));

        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                timeline.removeAllViews();
                BattleEngine.State at = BattleEngine.replay(events.subList(0, progress), BattleEngine.STANDARD);
                String you = at.active.get(BattleEngine.Side.PLAYER);
                String foe = at.active.get(BattleEngine.Side.OPPONENT);
                PokemonSprites.load(SessionActivity.this, dex, you, UiTheme.EMERALD, leftSprite);
                PokemonSprites.load(SessionActivity.this, dex, foe, UiTheme.ROSE, rightSprite);
                faceoffText.setText("Step " + progress + "/" + events.size() + "\n"
                    + (you == null ? "?" : you) + "  vs  " + (foe == null ? "?" : foe));

                if (progress == 0) {
                    timeline.addView(text("Drag the slider to step through battle events.", 12, UiTheme.TEXT_MUTED, false));
                    return;
                }
                int first = Math.max(0, progress - 8);
                for (int i = progress - 1; i >= first; i--) {
                    addTimelineEvent(timeline, events.get(i));
                }
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        seek.setProgress(events.size());
        if (events.isEmpty()) {
            timeline.addView(text("No events were recorded in this battle.", 13, UiTheme.TEXT_MUTED, false));
        }
    }

    private void addTimelineEvent(LinearLayout timeline, BattleEngine.Event event) {
        boolean player = event.side == BattleEngine.Side.PLAYER;
        int sideAccent = event.kind == BattleEngine.Kind.END ? UiTheme.CYAN
            : event.kind == BattleEngine.Kind.SHIELD ? UiTheme.VIOLET
            : event.kind == BattleEngine.Kind.FAINT ? UiTheme.AMBER
            : player ? UiTheme.EMERALD : UiTheme.ROSE;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(10), dp(9), dp(10), dp(9));
        card.setBackground(UiTheme.card(this, 0xff0b1220, 12, (sideAccent & 0x00ffffff) | 0x44000000));

        ImageView thumb = new ImageView(this);
        PokemonSprites.load(this, dex, event.pokemon, sideAccent, thumb);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(34), dp(34));
        tlp.rightMargin = dp(10);
        card.addView(thumb, tlp);

        LinearLayout body = column();
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        String kindLabel = (player ? "YOU · " : "FOE · ") + event.kind.name();
        TextView badge = monoBadge(kindLabel, sideAccent, (sideAccent & 0x00ffffff) | 0x22000000, 0);
        top.addView(badge);
        TextView ts = text(formatDuration(event.ms / 1000), 10, UiTheme.TEXT_MUTED, false);
        ts.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
        ts.setGravity(Gravity.END);
        top.addView(ts, new LinearLayout.LayoutParams(0, -2, 1f));
        body.addView(top);

        String mon = event.pokemon == null || event.pokemon.isEmpty() ? "Battle" : event.pokemon;
        String detail = event.kind == BattleEngine.Kind.END
            ? (event.move == null || event.move.isEmpty() ? "Result not seen" : event.move)
            : mon + (event.move == null || event.move.isEmpty() ? "" : "  ·  " + event.move);
        body.addView(text(detail, 13, UiTheme.TEXT_PRIMARY, true), full(4));

        String src = event.source == BattleEngine.Source.SCREEN_OBSERVATION ? "Observed" : "Inferred";
        body.addView(text(src, 9.5f, UiTheme.TEXT_MUTED, false), full(2));

        card.addView(body, new LinearLayout.LayoutParams(0, -2, 1f));
        timeline.addView(card, full(8));
    }

    private static String formatDuration(long sec) {
        if (sec < 60) return sec + "s";
        return (sec / 60) + "m " + String.format(Locale.ROOT, "%02ds", sec % 60);
    }

    @Override
    public void onBackPressed() {
        if (viewingBattle) showHistory();
        else finish();
    }

    @Override
    protected void onDestroy() {
        store.close();
        super.onDestroy();
    }
}
