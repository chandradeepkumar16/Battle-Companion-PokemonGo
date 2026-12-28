package local.battle.companion;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.*;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.*;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import java.util.*;

public class Capture extends Service {
    final Handler main = new Handler(Looper.getMainLooper());
    HandlerThread worker;
    Handler frames;
    MediaProjection projection;
    VirtualDisplay display;
    ImageReader reader;
    TextRecognizer ocr;
    WindowManager wm;
    WindowManager.LayoutParams position;
    LinearLayout panel, headerRow, titleFlex;
    TextView action, name, shieldBadge, closeDetails, dismissHud;
    ImageView crestIcon, shieldIcon, rescanIcon;
    LinearLayout typeBadgesRow, vsRow, statsCard, ownHeaderRow, foeHeaderRow;
    TextView vsLabel, vsMeta, ownTitle, ownHpText, ownMovesText, foeTitle, foeHpText, foeMovesText;
    View ownHpTrack, foeHpTrack;
    Dex dex;
    final BattleState state = new BattleState();
    final CombatInsights insights = new CombatInsights();
    Float observedHp;
    int observedShields = -1;
    int observedFoeShields = -1, pendingFoeShields = -1, foeShieldVotes;
    volatile boolean busy, ended;
    volatile long activeFrameId;
    volatile long lastPartyScan, lastStart, lastLatency;
    long latencyTotal, latencyMax;
    int latencySamples;
    volatile long lastMoveScan, lastTopOcrAt, lastBottomMoveScan;
    volatile long chargeWindowUntil;
    int overlayHideToken;
    int collapseToken;
    long autoDetailsUntil;
    String lastObservedKey = "";
    volatile int width, height;
    int generation;
    boolean expanded;
    SessionStore recordingStore;
    volatile String recordingId;
    long recordingStart;
    long shieldPromptAt;
    volatile long shieldAdviceUntil;
    long lastChargedMoveAt;
    String lastChargedMoveKey = "";
    long lastCountedPromptAt;
    long chargeRevealHiddenAt;
    int chargePromptGoneVotes;
    int pendingShields = -1, shieldVotes;
    Float hpBeforeCharge;
    int shieldsBeforeCharge = -1;
    String playerBeforeCharge, foeBeforeCharge, moveToMeasure;
    long measureUntil;
    long measuredPromptAt;
    long ownSwitchUntil;
    Float stableHp, pendingHp;
    Float stableFoeHp, pendingFoeHp;
    int foeHpVotes;
    String lastFoeHpOwner;
    Float observedFoeHp, foeHpBeforeOwnCharge;
    String ownMoveToMeasure, ownBeforeCharge, foeBeforeOwnCharge;
    long ownMeasureUntil;
    long lastOwnChargedAt;
    String lastOwnChargedKey = "";
    int hpVotes;
    int missingHpFrames;
    String lastHpOwner;
    String observedResult;
    boolean previousIdle = true;
    String renderedKey = "";
    int nonBattleFrames;
    long lastLeftNameSig, lastRightNameSig, lastSwitchSig;
    boolean hasNameSig;
    Bitmap reusableFrame;
    int reusableStride, reusableHeight;
    volatile int overlayX, overlayY, overlayW, overlayH;
    final ArrayList<BattleEngine.Event> recorded = new ArrayList<>();

    void startObservedSession() {
        if (recordingId != null) return;
        insights.reset();
        observedHp = null;
        long now = SystemClock.elapsedRealtime();
        if (state.lastPartyAt > 0 && now - state.lastPartyAt < 15000) {
            for (String member : state.roster) insights.startAtZero(true, member, now);
            insights.startAtZero(false, state.opponent, now);
        }
        if (recordingStore == null) recordingStore = new SessionStore(this);
        recordingId = java.util.UUID.randomUUID().toString();
        recordingStart = now;
        recorded.clear();
        observedResult = null;
        for (String member : state.roster) {
            recorded.add(new BattleEngine.Event(java.util.UUID.randomUUID().toString(),
                BattleEngine.Kind.ROSTER, BattleEngine.Side.PLAYER, member, "",
                0, 0, 0, 1, BattleEngine.Source.SCREEN_OBSERVATION, 0.9, false));
        }
        observeIdentity(state.ownActive, true);
        observeIdentity(state.opponent, false);
        recordingStore.save(recordingId, recorded, false);
    }

    void rescanTeam() {
        state.roster.clear();
        state.pendingRoster.clear();
        state.rosterVotes = 0;
        state.fainted.clear();
        lastSwitchSig = 0;
        lastPartyScan = 0;
        hasNameSig = false;
        renderedKey = "";
        render();
    }

    void finishObservedSession() {
        if (recordingId == null) return;
        recorded.add(new BattleEngine.Event(java.util.UUID.randomUUID().toString(), BattleEngine.Kind.END,
            BattleEngine.Side.PLAYER, "", observedResult == null ? "Result not seen" : observedResult,
            SystemClock.elapsedRealtime() - recordingStart, 0, 0, 1,
            observedResult == null ? BattleEngine.Source.DERIVED : BattleEngine.Source.SCREEN_OBSERVATION,
            observedResult == null ? 0.3 : 0.9, false));
        recordingStore.save(recordingId, recorded, true);
        recordingId = null;
        recorded.clear();
    }

    void observeIdentity(String pokemonName, boolean player) {
        if (recordingId == null || pokemonName == null) return;
        BattleEngine.Side side = player ? BattleEngine.Side.PLAYER : BattleEngine.Side.OPPONENT;
        String previous = BattleEngine.replay(recorded, BattleEngine.STANDARD).active.get(side);
        if (pokemonName.equals(previous)) return;
        boolean first = true;
        for (BattleEngine.Event e : recorded) if (e.side == side && e.kind == BattleEngine.Kind.SWITCH) first = false;
        boolean forced = first || (previous != null && BattleEngine.replay(recorded, BattleEngine.STANDARD)
            .fainted.contains(BattleEngine.slot(side, previous)));
        recorded.add(new BattleEngine.Event(java.util.UUID.randomUUID().toString(), BattleEngine.Kind.SWITCH,
            side, pokemonName, "", SystemClock.elapsedRealtime() - recordingStart, 0, 0, 1,
            BattleEngine.Source.SCREEN_OBSERVATION, 0.85, forced));
    }

    void observeFastHit(String pokemon, boolean player, long now) {
        List<String> pool = dex.speciesFastMoves.get(Dex.key(pokemon));
        if (pool == null || pool.isEmpty()) return;
        int low = 100, high = 0;
        for (String moveName : pool) {
            Dex.Move move = dex.fastMoves.get(Dex.key(moveName));
            if (move == null) continue;
            low = Math.min(low, move.energy);
            high = Math.max(high, move.energy);
        }
        if (high == 0) return;
        insights.forPokemon(player, pokemon).fastRange(low, high, now);
        if (recordingId != null) {
            recorded.add(new BattleEngine.Event(java.util.UUID.randomUUID().toString(),
                BattleEngine.Kind.FAST, player ? BattleEngine.Side.PLAYER : BattleEngine.Side.OPPONENT,
                pokemon, "Fast hit · move unknown",
                now - recordingStart, 0, 0, 1, BattleEngine.Source.DERIVED, 0.5, false));
            recordingStore.save(recordingId, recorded, false);
        }
    }

    void recordObservedShield(boolean player, long now) {
        if (recordingId == null) return;
        recorded.add(new BattleEngine.Event(java.util.UUID.randomUUID().toString(),
            BattleEngine.Kind.SHIELD, player ? BattleEngine.Side.PLAYER : BattleEngine.Side.OPPONENT,
            player ? state.ownActive : state.opponent, "", now - recordingStart, 0, 0, 1,
            BattleEngine.Source.SCREEN_OBSERVATION, 0.8, false));
        recordingStore.save(recordingId, recorded, false);
    }

    public IBinder onBind(Intent i) { return null; }

    public int onStartCommand(Intent i, int flags, int id) {
        if (i == null || "STOP".equals(i.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (projection != null) return START_NOT_STICKY;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("capture", "Battle capture", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, Main.class),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, Capture.class).setAction("STOP"),
            PendingIntent.FLAG_IMMUTABLE);
        startForeground(42, new Notification.Builder(this, "capture").setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Battle Companion").setContentText("Battle recognition active")
            .setContentIntent(open).addAction(new Notification.Action.Builder(null, "Stop", stop).build()).build());
        try {
            dex = new Dex(this);
            worker = new HandlerThread("battle-frames");
            worker.start();
            frames = new Handler(worker.getLooper());
            projection = getSystemService(MediaProjectionManager.class)
                .getMediaProjection(i.getIntExtra("result", 0), (Intent) i.getParcelableExtra("data"));
            projection.registerCallback(new MediaProjection.Callback() { public void onStop() { stopSelf(); } }, main);
            ocr = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
            wm = getSystemService(WindowManager.class);
            overlay();
            resize();
            main.postDelayed(checkSize, 1000);
        } catch (Exception e) {
            android.util.Log.e("BattleCompanion", "Start failed", e);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    final Runnable checkSize = new Runnable() {
        public void run() {
            if (ended) return;
            android.util.DisplayMetrics m = new android.util.DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(m);
            if (m.widthPixels != width || m.heightPixels != height) {
                try { resize(); } catch (Exception e) { stopSelf(); return; }
            }
            main.postDelayed(this, 1000);
        }
    };

    void resize() {
        generation++;
        android.util.DisplayMetrics m = new android.util.DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(m);
        width = m.widthPixels;
        height = m.heightPixels;
        ImageReader previous = reader;
        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2);
        reader.setOnImageAvailableListener(this::frame, frames);
        if (display == null) {
            display = projection.createVirtualDisplay("Battle capture", width, height, m.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, frames);
        } else {
            display.resize(width, height, m.densityDpi);
            display.setSurface(reader.getSurface());
        }
        if (previous != null) previous.close();
    }

    /** Computes a fast (<0.1ms) sampled signature of a screen region for instant change detection. */
    static long regionSignature(Bitmap b, int x0, int y0, int x1, int y1) {
        long hash = 1469598103934665603L;
        int sx = Math.max(1, (x1 - x0) / 16);
        int sy = Math.max(1, (y1 - y0) / 4);
        for (int y = y0; y < y1; y += sy) {
            for (int x = x0; x < x1; x += sx) {
                int p = b.getPixel(x, y);
                int lum = (Color.red(p) * 3 + Color.green(p) * 4 + Color.blue(p)) >> 6;
                hash ^= lum;
                hash *= 1099511628211L;
            }
        }
        return hash;
    }

    /**
     * Strict battle HUD check: requires translucent white top-left & top-right cards,
     * a clear non-white center gap (rules out white/sky catch screens), AND visible
     * pokéballs or shield icons in the top cards. Takes <0.4ms.
     */
    static boolean isBattleHudVisible(Bitmap b, int w, int h) {
        if (h <= w) return false;
        int lHit = 0, lTot = 0, rHit = 0, rTot = 0, mHit = 0, mTot = 0;
        int stepX = Math.max(2, w / 50);
        for (float yf : new float[]{0.072f, 0.082f, 0.095f, 0.105f}) {
            int y = Math.round(h * yf);
            for (int x = Math.round(w * 0.04f); x < Math.round(w * 0.38f); x += stepX) {
                int p = b.getPixel(x, y);
                lTot++;
                if (Color.red(p) > 190 && Color.green(p) > 205 && Color.blue(p) > 215) lHit++;
            }
            for (int x = Math.round(w * 0.62f); x < Math.round(w * 0.96f); x += stepX) {
                int p = b.getPixel(x, y);
                rTot++;
                if (Color.red(p) > 190 && Color.green(p) > 205 && Color.blue(p) > 215) rHit++;
            }
            for (int x = Math.round(w * 0.44f); x < Math.round(w * 0.56f); x += stepX) {
                int p = b.getPixel(x, y);
                mTot++;
                if (Color.red(p) > 190 && Color.green(p) > 205 && Color.blue(p) > 215) mHit++;
            }
        }
        if (lTot == 0 || rTot == 0 || mTot == 0) return false;
        if ((float) lHit / lTot < 0.45f || (float) rHit / rTot < 0.45f || (float) mHit / mTot >= 0.45f) {
            return false;
        }
        return countBalls(b, w, h) >= 0 || readShields(b, w, h, false) >= 0 || readShields(b, w, h, true) >= 0;
    }

    /** Checks for the white "Battle Party" sheet + green "USE THIS PARTY" button. Takes <0.2ms. */
    static boolean isPartyCardVisible(Bitmap b, int w, int h) {
        if (h <= w) return false;
        int white = 0, totW = 0, green = 0, totG = 0;
        int stepX = Math.max(4, w / 35);
        for (float yf : new float[]{0.65f, 0.72f, 0.82f}) {
            int y = Math.round(h * yf);
            for (int x = Math.round(w * 0.14f); x < Math.round(w * 0.86f); x += stepX) {
                int p = b.getPixel(x, y);
                totW++;
                if (Color.red(p) > 220 && Color.green(p) > 220 && Color.blue(p) > 220) white++;
            }
        }
        for (float yf : new float[]{0.85f, 0.88f, 0.90f}) {
            int y = Math.round(h * yf);
            for (int x = Math.round(w * 0.28f); x < Math.round(w * 0.72f); x += stepX) {
                int p = b.getPixel(x, y);
                totG++;
                int r = Color.red(p), g = Color.green(p), bl = Color.blue(p);
                if (g > 160 && g > r * 1.12f && bl > 90 && bl < 215) green++;
            }
        }
        return totW > 0 && totG > 0 && (float) white / totW >= 0.55f && (float) green / totG >= 0.25f;
    }

    /** Checks for the dark "Switch in a new Pokémon?" panel shown when a Pokémon faints. Takes <0.2ms. */
    static boolean isSwitchPromptVisible(Bitmap b, int w, int h) {
        if (h <= w) return false;
        int dark = 0, tot = 0;
        int stepX = Math.max(4, w / 35);
        for (float yf : new float[]{0.74f, 0.80f, 0.90f, 0.95f}) {
            int y = Math.round(h * yf);
            for (int x = Math.round(w * 0.12f); x < Math.round(w * 0.88f); x += stepX) {
                int p = b.getPixel(x, y);
                tot++;
                int r = Color.red(p), g = Color.green(p), bl = Color.blue(p);
                if (r < 85 && g < 85 && bl < 95) dark++;
            }
        }
        return tot > 0 && (float) dark / tot >= 0.62f;
    }

    void frame(ImageReader source) {
        Image image = null;
        try {
            image = source.acquireLatestImage();
            if (image == null || ended || busy) return;
            long now = SystemClock.elapsedRealtime();
            if (now - lastStart < 24) return;
            busy = true;
            lastStart = now;

            Image.Plane plane = image.getPlanes()[0];
            int stride = plane.getRowStride() / plane.getPixelStride();
            int imgH = image.getHeight();
            int w = image.getWidth(), h = imgH;
            if (reusableFrame == null || reusableStride != stride || reusableHeight != imgH) {
                if (reusableFrame != null) reusableFrame.recycle();
                reusableFrame = Bitmap.createBitmap(stride, imgH, Bitmap.Config.ARGB_8888);
                reusableStride = stride;
                reusableHeight = imgH;
            }
            plane.getBuffer().rewind();
            reusableFrame.copyPixelsFromBuffer(plane.getBuffer());
            Bitmap padded = reusableFrame;

            // === FAST PATH (<1 ms): pure pixel detection ===
            boolean battleHud = isBattleHudVisible(padded, w, h);
            boolean partyCard = !battleHud && isPartyCardVisible(padded, w, h);
            boolean switchCard = battleHud && isSwitchPromptVisible(padded, w, h);
            int balls = battleHud ? countBalls(padded, w, h) : -1;
            if (partyCard) {
                // Entering team selection ends any previous battle window immediately.
                shieldAdviceUntil = 0;
                chargeWindowUntil = 0;
                state.lastPartyAt = now;
            }
            // Read HP bar even during shield prompt (top HUD hides, HP bar stays visible in center!).
            boolean recentlyInBattle = !partyCard && state.lastBattleAt > 0 && now - state.lastBattleAt < 8000
                && (state.ownActive != null || state.opponent != null);
            Float frameHp = (battleHud || recentlyInBattle) ? readHealth(padded, w, h, false) : null;
            Float frameFoeHp = (battleHud || recentlyInBattle) ? readHealth(padded, w, h, true) : null;
            if (battleHud && frameHp == null && frameFoeHp == null) {
                if (++missingHpFrames >= 4 && panel != null && overlayY > h * .22f
                    && overlayY < h * .72f) {
                    missingHpFrames = 0;
                    main.post(() -> {
                        if (panel == null || ended) return;
                        position.y = Math.round(height * .13f);
                        wm.updateViewLayout(panel, position);
                        panel.post(this::updateOverlayBounds);
                    });
                }
            } else missingHpFrames = 0;
            int frameShields = battleHud ? readShields(padded, w, h, false) : -1;
            int frameFoeShields = battleHud ? readShields(padded, w, h, true) : -1;

            if (battleHud) {
                nonBattleFrames = 0;
                state.lastBattleAt = now;
                updateFastSignals(frameHp, frameFoeHp, frameShields, frameFoeShields, balls, now);
            } else {
                nonBattleFrames++;
                // The game hides its name cards during some attack animations. Keep
                // the last confirmed HP rather than showing a stray pixel match.
                if (partyCard || (nonBattleFrames >= 3 && now - state.lastBattleAt > 4200 && now >= shieldAdviceUntil)) {
                    if (state.switchPromptActive) {
                        state.switchPromptActive = false;
                        state.switchChoices.clear();
                    }
                    hasNameSig = false;
                    main.post(this::render);
                }
            }

            // Compute fast pixel signatures of the two tiny name bars & switch/party card (<0.2ms).
            long leftSig = battleHud ? regionSignature(padded, Math.round(w * 0.02f), Math.round(h * 0.045f),
                Math.round(w * 0.38f), Math.round(h * 0.105f)) : 0;
            long rightSig = battleHud ? regionSignature(padded, Math.round(w * 0.60f), Math.round(h * 0.045f),
                Math.round(w * 0.98f), Math.round(h * 0.105f)) : 0;
            long switchSig = switchCard ? regionSignature(padded, Math.round(w * 0.14f), Math.round(h * 0.87f),
                Math.round(w * 0.86f), Math.round(h * 0.95f))
                : (partyCard ? regionSignature(padded, Math.round(w * 0.08f), Math.round(h * 0.72f),
                Math.round(w * 0.92f), Math.round(h * 0.84f)) : 0);


            boolean namesChanged = !hasNameSig || leftSig != lastLeftNameSig || rightSig != lastRightNameSig
                || state.ownActive == null || state.opponent == null || (now - lastTopOcrAt > 500);
            boolean switchChanged = switchCard && (switchSig != lastSwitchSig || state.switchChoices.isEmpty());

            // ONLY scan party when the actual party card is visible (zero OCR on overworld/catch screens!).
            boolean partyScan = partyCard && (switchSig != lastSwitchSig || state.roster.size() < 3
                || now - lastPartyScan > 900);
            boolean urgent = now < chargeWindowUntil || now < shieldAdviceUntil || !battleHud;
            boolean resultWindow = !partyCard && recordingId != null && state.lastBattleAt > 0
                && now - state.lastBattleAt < 25000;
            boolean inBattleOrPrompt = battleHud || recentlyInBattle;
            boolean moveScan = inBattleOrPrompt && (state.opponent != null || state.ownActive != null || resultWindow)
                && now - lastMoveScan > (urgent ? 130 : 350);

            boolean needTop = battleHud && namesChanged;
            boolean battleMoveScan = battleHud && !switchCard && now - lastBottomMoveScan > 650;
            boolean needBottom = switchChanged || partyScan || battleMoveScan;
            boolean needResult = !battleHud && resultWindow && nonBattleFrames <= 15;

            if (!needTop && !moveScan && !needBottom && !needResult) {
                lastLatency = SystemClock.elapsedRealtime() - now;
                busy = false;
                main.post(this::render);
                return;
            }

            if (partyScan) lastPartyScan = now;
            if (battleMoveScan) lastBottomMoveScan = now;
            if (moveScan) lastMoveScan = now;
            if (needTop) {
                lastTopOcrAt = now;
                lastLeftNameSig = leftSig;
                lastRightNameSig = rightSig;
                hasNameSig = true;
            }
            if (switchChanged || partyScan) lastSwitchSig = switchSig;

            // Use higher resolution (up to 900px) for party selection so small 3-column names never drop!
            int sw = (partyScan || needTop || battleMoveScan) ? Math.min(800, w) : Math.min(480, w);
            int sh = Math.round((float) h * sw / w);
            float topStartF = 0.035f, topEndF = 0.135f;
            float midStartF = 0.170f, midEndF = 0.860f;
            float botStartF = switchCard ? 0.720f : partyScan ? 0.540f : 0.845f;
            float botEndF = battleMoveScan ? 0.995f : 0.940f;

            int midScale = (now < chargeWindowUntil || (!battleHud && recentlyInBattle)) ? 1 : 2;
            int topH = needTop ? Math.round(sh * (topEndF - topStartF)) : 0;
            int midH = (moveScan || needResult) ? Math.round(sh * (midEndF - midStartF)) / midScale : 0;
            int botH = needBottom ? Math.round(sh * (botEndF - botStartF)) : 0;
            if (topH + midH + botH < 16) {
                busy = false;
                return;
            }

            Bitmap scan = Bitmap.createBitmap(sw, topH + midH + botH, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(scan);
            Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
            float scale = (float) sw / w;

            int curY = 0;
            if (needTop) {
                Rect src = new Rect(0, Math.round(h * topStartF), w, Math.round(h * topEndF));
                Rect dst = new Rect(0, curY, sw, curY + topH);
                c.drawBitmap(padded, src, dst, paint);
                maskOverlay(c, src, dst, scale);
                curY += topH;
            }
            if (moveScan || needResult) {
                Rect src = new Rect(0, Math.round(h * midStartF), w, Math.round(h * midEndF));
                Rect dst = new Rect(0, curY, sw, curY + midH);
                c.drawBitmap(padded, src, dst, paint);
                maskOverlay(c, src, dst, scale);
                curY += midH;
            }
            if (needBottom) {
                Rect src = new Rect(0, Math.round(h * botStartF), w, Math.round(h * botEndF));
                Rect dst = new Rect(0, curY, sw, curY + botH);
                c.drawBitmap(padded, src, dst, paint);
                maskOverlay(c, src, dst, scale);
            }

            int epoch = generation;
            long frameId = ++activeFrameId;
            final boolean fBattleHud = battleHud, fSwitchCard = switchCard, fPartyCard = partyCard, fInBattle = inBattleOrPrompt;
            final boolean fNeedTop = needTop, fNeedMid = (moveScan || needResult), fNeedBot = needBottom;
            final int fTopH = topH, fMidH = midH;
            final float fTopStart = topStartF, fBotStart = botStartF;
            final long fastMs = SystemClock.elapsedRealtime() - now;

            main.postDelayed(() -> { if (activeFrameId == frameId && busy) busy = false; }, 2200);
            ocr.process(InputImage.fromBitmap(scan, 0)).addOnCompleteListener(task -> {
                try {
                    if (ended || epoch != generation || frameId != activeFrameId || !task.isSuccessful()) return;
                    Text result = task.getResult();
                    List<BattleState.Observation> seen = new ArrayList<>();
                    List<String> moves = new ArrayList<>();
                    StringBuilder middleText = new StringBuilder();
                    StringBuilder bottomText = new StringBuilder();

                    for (Text.TextBlock block : result.getTextBlocks()) {
                        for (Text.Line line : block.getLines()) {
                            Rect box = line.getBoundingBox();
                            if (box == null) continue;
                            int cy = box.centerY();
                            float x = (float) box.centerX() / sw;
                            String txt = line.getText();
                            if (fNeedTop && cy < fTopH) {
                                float y = fTopStart + (float) cy / sh;
                                String species = dex.recognize(txt, Collections.emptySet());
                                if (species != null) seen.add(new BattleState.Observation(species, x, y));
                            } else if (fNeedMid && cy >= fTopH && cy < fTopH + fMidH) {
                                middleText.append(txt).append(' ');
                            } else if (fNeedBot && cy >= fTopH + fMidH) {
                                float y = fBotStart + (float) (cy - fTopH - fMidH) / sh;
                                bottomText.append(txt).append(' ');
                                if (fPartyCard || fSwitchCard) {
                                    // Extract ALL species even if ML Kit merges 2-3 party names into one line!
                                    List<String> all = dex.recognizeAll(txt);
                                    if (all.size() <= 1) {
                                        for (String sp : all) seen.add(new BattleState.Observation(sp, x, y));
                                    } else {
                                        float leftX = (float) box.left / sw;
                                        float span = Math.max(0.05f, (float) box.width() / sw);
                                        for (int idx = 0; idx < all.size(); idx++) {
                                            float sx = leftX + span * (idx + 0.5f) / all.size();
                                            seen.add(new BattleState.Observation(all.get(idx), sx, y));
                                        }
                                    }
                                }
                                if (!fSwitchCard && fBattleHud && y > 0.86f && state.ownActive != null) {
                                    String move = dex.recognizeMove(txt, state.ownActive);
                                    if (move != null) moves.add(move);
                                }
                            }
                        }
                    }

                    List<String> enemyMoves = new ArrayList<>();
                    String announcement = middleText.toString();
                    String normalized = Dex.normalizeWords(announcement);
                    long observedAt = SystemClock.elapsedRealtime();
                    String fullText = Dex.normalizeWords(result.getText());
                    String compactText = Dex.key(result.getText());

                    if (compactText.contains("youwin") || fullText.contains(" you win ")
                        || fullText.contains(" you wln ") || fullText.contains(" victory ")) {
                        observedResult = "Victory";
                    } else if (compactText.contains("goodeffort") || fullText.contains(" good effort ")
                        || fullText.contains(" you lose ")) {
                        observedResult = "Defeat";
                    }

                    // Detect shield prompt EVEN when top HUD cards are hidden during incoming attack!
                    boolean shieldPromptText = normalized.contains(" attack incoming ")
                        || normalized.contains(" protect shield ")
                        || normalized.contains(" use a protect ")
                        || normalized.contains(" not now ")
                        || (normalized.contains(" incoming ") && normalized.contains(" shield "))
                        || (normalized.contains(" protect ") && normalized.contains(" shield "));

                    if (fInBattle && shieldPromptText) {
                        if (observedAt - shieldPromptAt > 10000) {
                            shieldPromptAt = observedAt;
                            hpBeforeCharge = observedHp;
                            shieldsBeforeCharge = observedShields;
                            playerBeforeCharge = state.ownActive;
                            foeBeforeCharge = state.opponent;
                            moveToMeasure = null;
                            chargeRevealHiddenAt = 0;
                            android.util.Log.i("BattleCompanion", "Shield prompt detected! hp="
                                + observedHp + " sh=" + observedShields + " text=" + announcement.trim());
                        }
                        state.lastBattleAt = observedAt;
                        shieldAdviceUntil = observedAt + 6000;
                        chargeWindowUntil = observedAt + 9500;
                        if (expanded) closeExpanded();
                        chargePromptGoneVotes = 0;
                    } else if (fInBattle && shieldPromptAt > 0 && observedAt > shieldPromptAt + 1200
                        && observedAt < chargeWindowUntil && chargeRevealHiddenAt != shieldPromptAt) {
                        if (++chargePromptGoneVotes >= 2) {
                            chargeRevealHiddenAt = shieldPromptAt;
                            hideForCharge(2600);
                        }
                    }

                    if (fInBattle && state.opponent != null && (observedAt < chargeWindowUntil || normalized.contains(" used "))
                        && normalized.contains(" used ")) {
                        String enemyMove = dex.recognizeOpponentMove(announcement, state.opponent);
                        String ownKey = state.ownActive == null ? "" : Dex.normalizeWords(state.ownActive).trim();
                        boolean ownAnnouncement = !ownKey.isEmpty() && normalized.contains(" " + ownKey + " used ");
                        String chargedKey = state.opponent + ":" + enemyMove;
                        if (enemyMove != null && !ownAnnouncement && shieldPromptAt != lastCountedPromptAt) {
                            enemyMoves.add(enemyMove);
                            moveToMeasure = enemyMove;
                            measureUntil = observedAt + 2400;
                            shieldAdviceUntil = 0;
                            lastCountedPromptAt = shieldPromptAt;
                            lastChargedMoveKey = chargedKey;
                            lastChargedMoveAt = observedAt;
                            state.lastBattleAt = observedAt;
                            android.util.Log.i("BattleCompanion", "Confirmed opponent charged move: " + enemyMove);
                            hideForCharge(1300);
                        }
                    }

                    if (fInBattle && state.ownActive != null && normalized.contains(" used ")
                        && normalized.contains(" " + Dex.normalizeWords(state.ownActive).trim() + " used ")) {
                        String used = dex.recognizeOpponentMove(announcement, state.ownActive);
                        String key = state.ownActive + ":" + used;
                        if (used != null && (!key.equals(lastOwnChargedKey) || observedAt - lastOwnChargedAt > 8000)) {
                            lastOwnChargedKey = key;
                            lastOwnChargedAt = observedAt;
                            ownMoveToMeasure = used;
                            ownMeasureUntil = observedAt + 2400;
                            foeHpBeforeOwnCharge = observedFoeHp;
                            ownBeforeCharge = state.ownActive;
                            foeBeforeOwnCharge = state.opponent;
                            state.lastBattleAt = observedAt;
                            Dex.Move definition = dex.moves.get(Dex.key(used));
                            if (definition != null) insights.forPokemon(true, state.ownActive).charged(definition.energy, observedAt);
                            if (recordingId != null) {
                                recorded.add(new BattleEngine.Event(java.util.UUID.randomUUID().toString(),
                                    BattleEngine.Kind.CHARGED, BattleEngine.Side.PLAYER, state.ownActive, used,
                                    observedAt - recordingStart, 0, definition == null ? 0 : definition.energy, 1,
                                    BattleEngine.Source.SCREEN_OBSERVATION, 0.8, false));
                                recordingStore.save(recordingId, recorded, false);
                            }
                        }
                    }

                    String oldOwn = state.ownActive, oldFoe = state.opponent;
                    Set<String> oldRoster = new HashSet<>(state.roster);
                    Set<String> oldFainted = new HashSet<>(state.fainted);
                    String combinedText = bottomText.length() > 0 ? bottomText.toString() : result.getText();
                    state.update(seen, moves, enemyMoves, combinedText, observedAt, balls, fBattleHud, fSwitchCard, fPartyCard);

                    if (recordingId != null && state.lastPartyAt > observedAt - 1500
                        && observedAt - state.lastBattleAt > 8000) {
                        finishObservedSession();
                        observedResult = null;
                    }
                    if (observedResult != null && state.lastPartyAt > 0
                        && observedAt - state.lastPartyAt < 10000
                        && !Objects.equals(oldFoe, state.opponent)) {
                        observedResult = null;
                    }
                    if (!Objects.equals(oldOwn, state.ownActive)) {
                        stableHp = pendingHp = null; hpVotes = 0; lastHpOwner = state.ownActive;
                        observedHp = null;
                        if (oldOwn != null && state.ownActive != null && oldRoster.equals(state.roster)
                            && oldFainted.contains(oldOwn)) {
                            // A forced replacement was just chosen. Let its HP and moves
                            // settle before proposing another voluntary switch.
                            ownSwitchUntil = observedAt + 12000;
                        }
                        if (oldOwn != null && state.ownActive != null && oldRoster.equals(state.roster)
                            && !state.fainted.contains(oldOwn)
                            && (observedHp == null || observedHp > .05f)) {
                            ownSwitchUntil = observedAt + 45000;
                        }
                    }
                    if (!Objects.equals(oldFoe, state.opponent)) {
                        stableFoeHp = pendingFoeHp = null; foeHpVotes = 0; lastFoeHpOwner = state.opponent;
                        observedFoeHp = null;
                        if (state.opponent != null && !insights.forPokemon(false, state.opponent).observed
                            && recordingId != null && state.lastPartyAt > 0) {
                            insights.startAtZero(false, state.opponent, observedAt);
                        }
                    }
                    if (!oldRoster.equals(state.roster) && state.lastPartyAt > observedAt - 2000) {
                        if (recordingId != null) finishObservedSession();
                        observedResult = null;
                        insights.reset(); observedHp = null; observedShields = -1; observedFoeShields = -1; ownSwitchUntil = 0;
                    }

                    if (state.opponent != null) {
                        for (String move : enemyMoves) {
                            Dex.Move definition = dex.moves.get(Dex.key(move));
                            if (definition != null) insights.forPokemon(false, state.opponent).charged(definition.energy, observedAt);
                        }
                    }
                    if (fBattleHud && recordingId == null && observedResult == null
                        && state.ownActive != null && state.opponent != null) {
                        startObservedSession();
                    }
                    if (recordingId != null) {
                        int before = recorded.size();
                        for (String member : state.roster) {
                            if (!oldRoster.contains(member)) {
                                recorded.add(new BattleEngine.Event(java.util.UUID.randomUUID().toString(),
                                    BattleEngine.Kind.ROSTER, BattleEngine.Side.PLAYER, member, "",
                                    observedAt - recordingStart, 0, 0, 1,
                                    BattleEngine.Source.SCREEN_OBSERVATION, 0.85, false));
                            }
                        }
                        if (!Objects.equals(oldOwn, state.ownActive)) observeIdentity(state.ownActive, true);
                        if (!Objects.equals(oldFoe, state.opponent)) observeIdentity(state.opponent, false);
                        long elapsed = observedAt - recordingStart;
                        for (String faint : state.fainted) {
                            if (!oldFainted.contains(faint)) {
                                recorded.add(new BattleEngine.Event(java.util.UUID.randomUUID().toString(),
                                    BattleEngine.Kind.FAINT, BattleEngine.Side.PLAYER, faint, "", elapsed,
                                    0, 0, 1, BattleEngine.Source.SCREEN_OBSERVATION, 0.8, false));
                            }
                        }
                        if (!enemyMoves.isEmpty()) {
                            for (String move : enemyMoves) {
                                Dex.Move definition = dex.moves.get(Dex.key(move));
                                recorded.add(new BattleEngine.Event(java.util.UUID.randomUUID().toString(),
                                    BattleEngine.Kind.CHARGED, BattleEngine.Side.OPPONENT, state.opponent, move,
                                    elapsed, 0, definition == null ? 0 : definition.energy, 1,
                                    BattleEngine.Source.SCREEN_OBSERVATION, 0.85, false));
                            }
                        }
                        if (recorded.size() != before) recordingStore.save(recordingId, recorded, false);
                    }
                    if (observedResult != null && recordingId != null) finishObservedSession();

                    long totalMs = SystemClock.elapsedRealtime() - now;
                    lastLatency = totalMs;
                    latencyTotal += totalMs;
                    latencyMax = Math.max(latencyMax, totalMs);
                    if (++latencySamples >= 15) {
                        android.util.Log.i("BattleCompanion", "Perf avg=" + (latencyTotal / latencySamples)
                            + "ms max=" + latencyMax + "ms fast=" + fastMs + "ms"
                            + " hud=" + fBattleHud + " sw=" + fSwitchCard
                            + " own=" + state.ownActive + " foe=" + state.opponent
                            + " hp=" + observedHp + " sh=" + observedShields + "/" + observedFoeShields);
                        latencySamples = 0; latencyTotal = latencyMax = 0;
                    }
                    render();
                } catch (Exception e) {
                    android.util.Log.w("BattleCompanion", "Recognition failed", e);
                } finally {
                    scan.recycle();
                    if (frameId == activeFrameId) busy = false;
                }
            });
        } catch (Exception e) {
            busy = false;
            android.util.Log.w("BattleCompanion", "Frame failed", e);
        } finally {
            if (image != null) image.close();
        }
    }

    /** Paints over the overlay's own screen bounds inside a cropped OCR bitmap to prevent self-OCR feedback. */
    private void maskOverlay(Canvas c, Rect src, Rect dst, float scale) {
        if (overlayW <= 0 || overlayH <= 0) return;
        Rect ov = new Rect(overlayX, overlayY, overlayX + overlayW, overlayY + overlayH);
        if (!Rect.intersects(ov, src)) return;
        float left = dst.left + (Math.max(ov.left, src.left) - src.left) * scale;
        float verticalScale = (float) dst.height() / Math.max(1, src.height());
        float top = dst.top + (Math.max(ov.top, src.top) - src.top) * verticalScale;
        float right = dst.left + (Math.min(ov.right, src.right) - src.left) * scale;
        float bottom = dst.top + (Math.min(ov.bottom, src.bottom) - src.top) * verticalScale;
        Paint mask = new Paint();
        mask.setColor(Color.BLACK);
        c.drawRect(left, top, right, bottom, mask);
    }

    /** Updates shields, HP bars, and fast-hit tracking purely from <1 ms pixel reads. */
    private void updateFastSignals(Float frameHp, Float frameFoeHp,
                                   int frameShields, int frameFoeShields, int balls, long now) {
        if (balls == 3 && frameShields == 2 && (observedShields == 0 || (state.previousBallCount >= 0 && state.previousBallCount < 3))) {
            observedShields = 2;
            observedFoeShields = frameFoeShields >= 0 ? frameFoeShields : 2;
            shieldAdviceUntil = 0;
        }

        if (frameShields >= 0) {
            if (frameShields == pendingShields) shieldVotes++;
            else { pendingShields = frameShields; shieldVotes = 1; }
            if (shieldVotes >= 2) {
                if (observedShields > frameShields && observedShields - frameShields == 1 && now - lastChargedMoveAt < 8000) {
                    recordObservedShield(true, now);
                }
                observedShields = frameShields;
            }
        }
        if (frameFoeShields >= 0) {
            if (frameFoeShields == pendingFoeShields) foeShieldVotes++;
            else { pendingFoeShields = frameFoeShields; foeShieldVotes = 1; }
            if (foeShieldVotes >= 2) {
                if (observedFoeShields > frameFoeShields && observedFoeShields - frameFoeShields == 1 && now - lastOwnChargedAt < 8000) {
                    recordObservedShield(false, now);
                }
                observedFoeShields = frameFoeShields;
            }
        }

        if (frameHp != null && state.ownActive != null && state.opponent != null
            && Objects.equals(lastHpOwner, state.ownActive)) {
            if (pendingHp != null && Math.abs(pendingHp - frameHp) < .025f) hpVotes++;
            else { pendingHp = frameHp; hpVotes = 1; }
            if (hpVotes >= 2) {
                if (stableHp != null && stableHp - frameHp > .012f
                    && now > chargeWindowUntil && now > measureUntil) {
                    observeFastHit(state.opponent, false, now);
                }
                stableHp = frameHp;
                observedHp = stableHp;
            }
        }
        if (frameFoeHp != null && state.ownActive != null && state.opponent != null
            && Objects.equals(lastFoeHpOwner, state.opponent)) {
            if (pendingFoeHp != null && Math.abs(pendingFoeHp - frameFoeHp) < .025f) foeHpVotes++;
            else { pendingFoeHp = frameFoeHp; foeHpVotes = 1; }
            if (foeHpVotes >= 2) {
                if (stableFoeHp != null && stableFoeHp - frameFoeHp > .012f
                    && now > ownMeasureUntil && now > chargeWindowUntil) {
                    observeFastHit(state.ownActive, true, now);
                }
                stableFoeHp = frameFoeHp;
                observedFoeHp = stableFoeHp;
            }
        }

        if (shieldPromptAt > 0 && measuredPromptAt != shieldPromptAt
            && now - shieldPromptAt > 1200 && now - shieldPromptAt < 6000
            && frameHp != null && hpBeforeCharge != null
            && Objects.equals(playerBeforeCharge, state.ownActive)
            && Objects.equals(foeBeforeCharge, state.opponent)
            && shieldsBeforeCharge >= 0 && observedShields == shieldsBeforeCharge
            && hpBeforeCharge - frameHp >= .08f) {
            float loss = hpBeforeCharge - frameHp;
            String observedMove = moveToMeasure == null ? "*" : moveToMeasure;
            insights.observeDamage(foeBeforeCharge, observedMove, playerBeforeCharge, loss);
            measuredPromptAt = shieldPromptAt;
            moveToMeasure = null;
        }
        if (now >= measureUntil) moveToMeasure = null;
        if (ownMoveToMeasure != null && now < ownMeasureUntil
            && frameFoeHp != null && foeHpBeforeOwnCharge != null
            && Objects.equals(ownBeforeCharge, state.ownActive)
            && Objects.equals(foeBeforeOwnCharge, state.opponent)
            && foeHpBeforeOwnCharge - frameFoeHp >= .04f) {
            insights.observeDamage(ownBeforeCharge, ownMoveToMeasure, foeBeforeOwnCharge,
                foeHpBeforeOwnCharge - frameFoeHp);
            ownMoveToMeasure = null;
        }
        if (now >= ownMeasureUntil) ownMoveToMeasure = null;
    }

    Float readHealth(Bitmap b, int w, int h, boolean opponent) {
        if (h <= w) return null;
        int left = Math.round(w * (opponent ? .505f : .064f));
        int right = Math.round(w * (opponent ? .785f : .34f));
        int samples = Math.max(1, (right - left) / 3);
        int barHeight = Math.max(18, Math.round(w * .027f));
        float bestScore = 0, bestHealth = -1;
        for (int y = Math.round(h * .25f); y < Math.round(h * .73f) - 12; y += 3) {
            // MediaProjection includes this app's overlay. Its miniature HP bars
            // must never be mistaken for the game's bars.
            if (overlayW > 0 && overlayH > 0 && y + 8 >= overlayY && y <= overlayY + overlayH
                && overlayX < right && overlayX + overlayW > left) continue;
            int border = 0, inside = 0, filled = 0;
            for (int x = left; x < right; x += 3) {
                int edge = b.getPixel(x, y), p = b.getPixel(x, y + 8);
                int er = Color.red(edge), eg = Color.green(edge), eb = Color.blue(edge);
                if ((er > 175 && eg > 175 && eb > 175)
                    || (er > 180 && eg > 90 && eg < 210 && eb < 100)) border++;
                int r = Color.red(p), g = Color.green(p), blue = Color.blue(p);
                boolean dark = r < 110 && g < 125 && blue < 155;
                boolean health = (g > 125 && g > r * 1.18f)
                    || (r > 125 && r > g * 1.27f && r > blue * 1.3f)
                    || (r > 135 && g > 100 && blue < g * .8f);
                if (dark || health) inside++;
                if (health) filled++;
            }
            float score = (float) Math.min(border, inside) / samples;
            if (border > samples * .65f && inside > samples * .65f && score > bestScore
                && y + barHeight < h) {
                int bottomBorder = 0, whiteInside = 0;
                for (int x = left; x < right; x += 3) {
                    int bottom = b.getPixel(x, y + barHeight);
                    int center = b.getPixel(x, y + 8);
                    if (Color.red(bottom) > 175 && Color.green(bottom) > 175 && Color.blue(bottom) > 175)
                        bottomBorder++;
                    if (Color.red(center) > 175 && Color.green(center) > 175 && Color.blue(center) > 175)
                        whiteInside++;
                }
                // The real game HP bar has a white top and bottom outline with
                // colored/dark interior. A bottom edge or white UI text does not.
                if (bottomBorder > samples * .65f && whiteInside < samples * .45f) {
                    bestScore = score;
                    bestHealth = (float) filled / samples;
                }
            }
        }
        return bestHealth < 0 ? null : Math.min(1f, bestHealth);
    }

    static int readShields(Bitmap b, int w, int h, boolean opponent) {
        if (h <= w) return -1;
        int found = 0;
        int clear = 0;
        float[] centers = opponent ? new float[]{.718f, .763f} : new float[]{.237f, .282f};
        int cy = Math.round(h * .105f);
        int rx = Math.max(2, Math.round(w * .015f));
        int ry = Math.max(2, Math.round(h * .008f));
        for (float center : centers) {
            int cx = Math.round(w * center);
            int bright = 0, dim = 0, tot = 0;
            for (int y = Math.max(0, cy - ry); y < Math.min(h, cy + ry); y += 2) {
                for (int x = Math.max(0, cx - rx); x < Math.min(w, cx + rx); x += 2) {
                    int p = b.getPixel(x, y);
                    int r = Color.red(p), g = Color.green(p), bl = Color.blue(p);
                    tot++;
                    if (r > 170 && bl > 195 && bl > g * 1.12f && (r + bl) > g * 2.25f) bright++;
                    else if (r > 80 && r < 155 && bl > g * 1.08f && bl > 95 && bl < 175) dim++;
                }
            }
            if (tot == 0) return -1;
            if ((float) bright / tot >= 0.25f) { found++; clear++; }
            else if ((float) dim / tot >= 0.25f) { clear++; }
        }
        return clear == 2 ? found : -1;
    }

    static int countBalls(Bitmap b, int w, int h) {
        if (h <= w) return -1;
        int live = 0, clear = 0;
        int cy = Math.round(h * .101f);
        int rx = Math.max(2, Math.round(w * .015f));
        int ry = Math.max(2, Math.round(h * .006f));
        for (float col : new float[]{.052f, .107f, .162f}) {
            int cx = Math.round(w * col);
            int red = 0, dark = 0, tot = 0;
            for (int y = Math.max(0, cy - ry); y < Math.min(h, cy + ry); y += 2) {
                for (int x = Math.max(0, cx - rx); x < Math.min(w, cx + rx); x += 2) {
                    int p = b.getPixel(x, y);
                    int r = Color.red(p), g = Color.green(p), bl = Color.blue(p);
                    tot++;
                    if (r > 140 && r > g * 1.5f && r > bl * 1.4f) red++;
                    else if (r < 115 && g < 115 && bl < 120) dark++;
                }
            }
            if (tot == 0) return -1;
            if ((float) red / tot >= 0.25f) { live++; clear++; }
            else if ((float) dark / tot >= 0.25f) { clear++; }
        }
        return clear == 3 ? live : -1;
    }

    int dp(float n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    GradientDrawable card(int bg, int radiusDp, int stroke) {
        return UiTheme.card(this, bg, radiusDp, stroke);
    }

    TextView label(String s, float size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    void updateOverlayBounds() {
        if (panel == null) return;
        int[] screen = new int[2];
        panel.getLocationOnScreen(screen);
        overlayX = screen[0];
        overlayY = screen[1];
        overlayW = panel.getWidth();
        overlayH = panel.getHeight();
    }

    void hideForCharge(int ms) {
        if (panel == null) return;
        if (expanded) { expanded = false; ++collapseToken; render(); }
        panel.setVisibility(View.INVISIBLE);
        int token = ++overlayHideToken;
        main.postDelayed(() -> { if (!ended && token == overlayHideToken) panel.setVisibility(View.VISIBLE); }, ms);
    }

    void toggleExpanded() {
        expanded = !expanded;
        int token = ++collapseToken;
        render();
        if (expanded) main.postDelayed(() -> { if (!ended && token == collapseToken) { expanded = false; render(); } }, 5000);
    }

    void closeExpanded() {
        if (!expanded) return;
        expanded = false;
        ++collapseToken;
        render();
    }

    void overlay() {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(11), dp(8), dp(11), dp(8));
        panel.setBackground(UiTheme.card(this, UiTheme.GLASS_DARK, 14, UiTheme.BORDER_CYAN));
        panel.setOnClickListener(v -> { if (expanded) closeExpanded(); else toggleExpanded(); });

        // Header Row: [Pokéball Crest] [ACTION] [Name + TypePills (flex)] [Shield 2/2] [Rescan Icon] [×] [OFF]
        headerRow = new LinearLayout(this);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        crestIcon = new ImageView(this);
        crestIcon.setImageDrawable(UiTheme.pokeballIcon(this, 15, UiTheme.CYAN));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(15), dp(15));
        clp.rightMargin = dp(6);
        headerRow.addView(crestIcon, clp);

        action = label("BATTLE COMPANION", 10, UiTheme.TEXT_PRIMARY);
        action.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        action.setLetterSpacing(0.05f);
        action.setSingleLine(true);
        action.setPadding(dp(7), dp(2.5f), dp(7), dp(2.5f));
        action.setBackground(UiTheme.card(this, 0xff162033, 6, 0x4438bdf8));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-2, -2);
        alp.rightMargin = dp(6);
        headerRow.addView(action, alp);

        // Weighted flex container holds name + type pills so nothing ever overflows or pushes icons off!
        titleFlex = new LinearLayout(this);
        titleFlex.setOrientation(LinearLayout.HORIZONTAL);
        titleFlex.setGravity(Gravity.CENTER_VERTICAL);
        name = label("", 13.5f, UiTheme.TEXT_PRIMARY);
        name.setTypeface(null, Typeface.BOLD);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleFlex.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));

        typeBadgesRow = new LinearLayout(this);
        typeBadgesRow.setOrientation(LinearLayout.HORIZONTAL);
        typeBadgesRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tblp = new LinearLayout.LayoutParams(-2, -2);
        tblp.leftMargin = dp(5);
        titleFlex.addView(typeBadgesRow, tblp);
        headerRow.addView(titleFlex, new LinearLayout.LayoutParams(0, -2, 1f));

        // Sleek Hexagonal Shield Chip
        LinearLayout shieldChip = new LinearLayout(this);
        shieldChip.setOrientation(LinearLayout.HORIZONTAL);
        shieldChip.setGravity(Gravity.CENTER_VERTICAL);
        shieldChip.setPadding(dp(6), dp(2), dp(6), dp(2));
        shieldIcon = new ImageView(this);
        shieldIcon.setImageDrawable(UiTheme.shieldHexIcon(this, 11, UiTheme.VIOLET, true));
        LinearLayout.LayoutParams silp = new LinearLayout.LayoutParams(dp(11), dp(11));
        silp.rightMargin = dp(3.5f);
        shieldChip.addView(shieldIcon, silp);
        shieldBadge = label("", 9.5f, UiTheme.VIOLET);
        shieldBadge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        shieldBadge.setSingleLine(true);
        shieldChip.addView(shieldBadge);
        shieldChip.setTag("shieldChip");
        LinearLayout.LayoutParams sclp0 = new LinearLayout.LayoutParams(-2, -2);
        sclp0.leftMargin = dp(5);
        headerRow.addView(shieldChip, sclp0);

        // Compact Icon-Only Rescan Button (22x22dp)
        rescanIcon = new ImageView(this);
        rescanIcon.setImageDrawable(UiTheme.refreshIcon(this, 13, UiTheme.CYAN));
        rescanIcon.setPadding(dp(4), dp(4), dp(4), dp(4));
        rescanIcon.setBackground(UiTheme.card(this, 0x2238bdf8, 6, 0x5538bdf8));
        rescanIcon.setContentDescription("Rescan selected team");
        rescanIcon.setOnClickListener(v -> rescanTeam());
        LinearLayout.LayoutParams rblp = new LinearLayout.LayoutParams(dp(22), dp(22));
        rblp.leftMargin = dp(5);
        headerRow.addView(rescanIcon, rblp);

        closeDetails = label("×", 16, UiTheme.TEXT_SECONDARY);
        closeDetails.setGravity(Gravity.CENTER);
        closeDetails.setPadding(dp(7), 0, dp(2), 0);
        closeDetails.setOnTouchListener((v, e) -> { if (e.getActionMasked() == MotionEvent.ACTION_UP) closeExpanded(); return true; });
        headerRow.addView(closeDetails);

        dismissHud = label("OFF", 9, UiTheme.ROSE);
        dismissHud.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        dismissHud.setPadding(dp(6), dp(2.5f), dp(6), dp(2.5f));
        dismissHud.setBackground(UiTheme.card(this, 0x1afb7185, 5, 0x44fb7185));
        dismissHud.setContentDescription("Dismiss Battle Companion overlay");
        dismissHud.setOnClickListener(v -> stopSelf());
        LinearLayout.LayoutParams dhlp = new LinearLayout.LayoutParams(-2, -2);
        dhlp.leftMargin = dp(4);
        headerRow.addView(dismissHud, dhlp);
        panel.addView(headerRow, new LinearLayout.LayoutParams(-2, -2));

        // Subtle Opponent Sub-Header Row (VS FOE · HP% · FOE SHIELDS)
        vsRow = new LinearLayout(this);
        vsRow.setOrientation(LinearLayout.HORIZONTAL);
        vsRow.setGravity(Gravity.CENTER_VERTICAL);
        vsRow.setPadding(0, dp(4), 0, 0);
        vsLabel = label("", 10, UiTheme.TEXT_SECONDARY);
        vsLabel.setTypeface(null, Typeface.BOLD);
        vsRow.addView(vsLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        vsMeta = label("", 9.5f, UiTheme.TEXT_MUTED);
        vsMeta.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
        vsRow.addView(vsMeta);
        panel.addView(vsRow);

        // Minimalist 2-Column Matchup Glass Card
        statsCard = new LinearLayout(this);
        statsCard.setOrientation(LinearLayout.HORIZONTAL);
        statsCard.setPadding(dp(8), dp(6), dp(8), dp(6));
        statsCard.setBackground(UiTheme.card(this, UiTheme.GLASS_INNER, 9, UiTheme.BORDER_SUBTLE));
        statsCard.setOnClickListener(v -> toggleExpanded());

        LinearLayout ownCol = new LinearLayout(this);
        ownCol.setOrientation(LinearLayout.VERTICAL);
        ownHeaderRow = new LinearLayout(this);
        ownHeaderRow.setGravity(Gravity.CENTER_VERTICAL);
        ownTitle = label("YOU", 9.5f, UiTheme.EMERALD);
        ownTitle.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        ownHeaderRow.addView(ownTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        ownHpText = label("", 9, UiTheme.TEXT_MUTED);
        ownHpText.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        ownHeaderRow.addView(ownHpText);
        ownCol.addView(ownHeaderRow);
        ownHpTrack = UiTheme.hpBar(this, null);
        LinearLayout.LayoutParams ohp = (LinearLayout.LayoutParams) ownHpTrack.getLayoutParams();
        ohp.topMargin = dp(2); ohp.bottomMargin = dp(4);
        ownCol.addView(ownHpTrack, ohp);
        ownMovesText = label("", 10, UiTheme.TEXT_PRIMARY);
        ownMovesText.setLineSpacing(dp(1.5f), 1f);
        ownCol.addView(ownMovesText);

        View divider = new View(this);
        divider.setBackgroundColor(0x22e2e8f0);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(1), -1);
        dlp.leftMargin = dp(8); dlp.rightMargin = dp(8);

        LinearLayout foeCol = new LinearLayout(this);
        foeCol.setOrientation(LinearLayout.VERTICAL);
        foeHeaderRow = new LinearLayout(this);
        foeHeaderRow.setGravity(Gravity.CENTER_VERTICAL);
        foeTitle = label("FOE", 9.5f, UiTheme.ROSE);
        foeTitle.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        foeHeaderRow.addView(foeTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        foeHpText = label("", 9, UiTheme.TEXT_MUTED);
        foeHpText.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        foeHeaderRow.addView(foeHpText);
        foeCol.addView(foeHeaderRow);
        foeHpTrack = UiTheme.hpBar(this, null);
        LinearLayout.LayoutParams fhp = (LinearLayout.LayoutParams) foeHpTrack.getLayoutParams();
        fhp.topMargin = dp(2); fhp.bottomMargin = dp(4);
        foeCol.addView(foeHpTrack, fhp);
        foeMovesText = label("", 10, UiTheme.TEXT_PRIMARY);
        foeMovesText.setLineSpacing(dp(1.5f), 1f);
        foeCol.addView(foeMovesText);

        statsCard.addView(ownCol, new LinearLayout.LayoutParams(0, -2, 1f));
        statsCard.addView(divider, dlp);
        statsCard.addView(foeCol, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(dp(298), -2);
        sclp.topMargin = dp(6);
        panel.addView(statsCard, sclp);

        position = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        position.gravity = Gravity.TOP | Gravity.LEFT;
        SharedPreferences prefs = getSharedPreferences("overlay", 0);
        position.x = prefs.getInt("x", dp(10));
        position.y = prefs.getInt("y", dp(145));
        headerRow.setOnTouchListener(new View.OnTouchListener() {
            float x, y; int ox, oy; boolean moved;
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        x = e.getRawX(); y = e.getRawY(); ox = position.x; oy = position.y; moved = false; return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = Math.round(e.getRawX() - x), dy = Math.round(e.getRawY() - y);
                        if (Math.abs(dx) + Math.abs(dy) > dp(5)) moved = true;
                        if (moved) {
                            position.x = Math.max(0, Math.min(width - panel.getWidth(), ox + dx));
                            position.y = Math.max(0, Math.min(height - panel.getHeight(), oy + dy));
                            wm.updateViewLayout(panel, position);
                            updateOverlayBounds();
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (moved) prefs.edit().putInt("x", position.x).putInt("y", position.y).apply();
                        else toggleExpanded();
                        return true;
                    default: return true;
                }
            }
        });
        wm.addView(panel, position);
        render();
    }

    void render() {
        if (panel == null || ended) return;
        long now = SystemClock.elapsedRealtime();
        boolean hasMatchup = state.ownActive != null && state.opponent != null;
        long idleTimeout = (now < shieldAdviceUntil) ? 6500 : (hasMatchup ? 4200 : 1800);
        boolean idle = state.lastBattleAt == 0 || now - state.lastBattleAt > idleTimeout;
        String best = idle ? null : state.recommendation(dex, insights, now, ownSwitchUntil);
        boolean stay = best != null && best.equals(state.ownActive) && !state.switchPromptActive;
        boolean shieldWindow = !idle && now < shieldAdviceUntil && (state.opponent != null || state.ownActive != null);

        String observedKey = state.observedOpponentMoves.toString();
        if (!observedKey.equals(lastObservedKey)) {
            lastObservedKey = observedKey;
            if (!state.observedOpponentMoves.isEmpty()) {
                autoDetailsUntil = now + 4500;
                main.postDelayed(this::render, 4600);
            }
        }
        if (recordingId != null && state.lastBattleAt > 0 && now - state.lastBattleAt > 10000) finishObservedSession();
        if (idle && !previousIdle) { expanded = false; ++collapseToken; }
        previousIdle = idle;
        boolean details = expanded || now < autoDetailsUntil;

        boolean partyWindow = idle && state.lastPartyAt > 0 && now - state.lastPartyAt < 1800 && state.lastBattleAt < state.lastPartyAt;

        String key = best + "|" + stay + "|" + expanded + "|" + details + "|" + idle + "|" + partyWindow
            + "|" + state.switchPromptActive + "|" + state.switchChoices
            + "|" + state.opponent + "|" + state.roster + "|" + state.fainted
            + "|" + state.ownActive + "|" + state.ownChargedMoves + "|" + state.observedOpponentMoves
            + "|" + recordingId + "|" + observedShields + "|" + observedFoeShields
            + "|" + (observedHp == null ? -1 : Math.round(observedHp * 100))
            + "|" + (observedFoeHp == null ? -1 : Math.round(observedFoeHp * 100))
            + "|" + shieldWindow + "|" + (now / 1000);
        if (key.equals(renderedKey)) return;
        renderedKey = key;

        CombatInsights.ShieldDecision shieldDecision = null;
        if (shieldWindow && state.opponent != null && state.ownActive != null) {
            List<Dex.MoveThreat> threats = dex.predictOpponentMoves(state.opponent, state.ownActive,
                state.observedMovesFor(state.opponent), 3);
            int living = Math.max(1, state.roster.size() - state.fainted.size());
            Float measured = null;
            for (Dex.MoveThreat threat : threats) {
                Float value = insights.knownDamage(state.opponent, threat.move.name, state.ownActive);
                if (value != null && (measured == null || value > measured)) measured = value;
            }
            if (measured == null) measured = insights.knownDamage(state.opponent, "*", state.ownActive);
            shieldDecision = CombatInsights.evaluateShield(observedShields, observedHp, threats, living, measured);
        } else if (shieldWindow) {
            shieldDecision = CombatInsights.evaluateShield(observedShields, observedHp, null,
                Math.max(1, state.roster.size() - state.fainted.size()), null);
        }

        View shieldChip = panel.findViewWithTag("shieldChip");
        boolean compactIdle = idle && !partyWindow && !expanded;
        LinearLayout.LayoutParams hlp = (LinearLayout.LayoutParams) headerRow.getLayoutParams();
        hlp.width = compactIdle ? -2 : dp(298);
        headerRow.setLayoutParams(hlp);
        titleFlex.setVisibility(compactIdle ? View.GONE : View.VISIBLE);

        if (partyWindow) {
            boolean locked = state.roster.size() == 3;
            int accent = locked ? UiTheme.EMERALD : UiTheme.CYAN;
            panel.setBackground(UiTheme.card(this, 0xb8080e1a, 14, (accent & 0x00ffffff) | 0x66000000));
            crestIcon.setImageDrawable(UiTheme.pokeballIcon(this, 15, accent));
            action.setText(locked ? "TEAM 3/3" : "PARTY");
            action.setTextColor(0xff060a13);
            action.setBackground(UiTheme.card(this, accent, 6, 0));
            name.setText(locked ? String.join(" · ", state.roster) : "Scanning party...");
            name.setTextSize(12);
            name.setVisibility(View.VISIBLE);
            typeBadgesRow.setVisibility(View.GONE);
            if (shieldChip != null) shieldChip.setVisibility(View.GONE);
            vsRow.setVisibility(View.GONE);
        } else if (idle) {
            panel.setBackground(UiTheme.card(this, UiTheme.GLASS_IDLE, 14, 0x3364748b));
            crestIcon.setImageDrawable(UiTheme.pokeballIcon(this, 15, UiTheme.CYAN));
            action.setText("BATTLE COMPANION");
            action.setTextColor(UiTheme.TEXT_SECONDARY);
            action.setBackground(UiTheme.card(this, 0x00000000, 6, 0));
            name.setVisibility(View.GONE);
            typeBadgesRow.setVisibility(View.GONE);
            if (shieldChip != null) shieldChip.setVisibility(View.GONE);
            vsRow.setVisibility(View.GONE);
        } else if (shieldDecision != null) {
            boolean useShield = shieldDecision.verdict == CombatInsights.ShieldDecision.Verdict.USE_SHIELD;
            boolean takeHit = shieldDecision.verdict == CombatInsights.ShieldDecision.Verdict.TAKE_HIT;
            int accent = useShield ? UiTheme.AMBER : takeHit ? UiTheme.EMERALD : UiTheme.CYAN;
            panel.setBackground(UiTheme.card(this, UiTheme.GLASS_DARK, 14, accent));
            crestIcon.setImageDrawable(UiTheme.pokeballIcon(this, 15, accent));
            action.setText(useShield ? "SHIELD" : takeHit ? "TAKE HIT" : "INCOMING");
            action.setTextColor(0xff060a13);
            action.setBackground(UiTheme.card(this, accent, 6, 0));
            name.setText(state.ownActive == null ? "" : state.ownActive);
            name.setTextSize(13.5f);
            name.setVisibility(state.ownActive == null ? View.GONE : View.VISIBLE);
            UiTheme.populateTypes(this, typeBadgesRow, state.ownActive == null ? "" : dex.typesOf(state.ownActive));
            updateShieldChip(shieldChip);
            vsRow.setVisibility(View.GONE);
        } else if (state.switchPromptActive) {
            panel.setBackground(UiTheme.card(this, UiTheme.GLASS_DARK, 14, UiTheme.AMBER));
            crestIcon.setImageDrawable(UiTheme.pokeballIcon(this, 15, UiTheme.AMBER));
            action.setText(best != null ? "SWITCH IN" : "FAINTED");
            action.setTextColor(0xff060a13);
            action.setBackground(UiTheme.card(this, UiTheme.AMBER, 6, 0));
            name.setText(best != null ? best : "Scanning options");
            name.setTextSize(13.5f);
            name.setVisibility(View.VISIBLE);
            UiTheme.populateTypes(this, typeBadgesRow, best == null ? "" : dex.typesOf(best));
            updateShieldChip(shieldChip);
            if (state.opponent != null) {
                vsLabel.setText("VS  " + state.opponent.toUpperCase(Locale.ROOT));
                vsMeta.setText((observedFoeHp != null ? Math.round(observedFoeHp * 100) + "% HP" : "")
                    + (observedFoeShields >= 0 ? "  ·  SHD " + observedFoeShields + "/2" : ""));
                vsRow.setVisibility(View.VISIBLE);
            } else vsRow.setVisibility(View.GONE);
        } else {
            int accent = best == null ? UiTheme.CYAN : stay ? UiTheme.EMERALD : UiTheme.AMBER;
            panel.setBackground(UiTheme.card(this, UiTheme.GLASS_DARK, 14, (accent & 0x00ffffff) | 0x66000000));
            crestIcon.setImageDrawable(UiTheme.pokeballIcon(this, 15, accent));
            action.setText(best == null ? "SCAN" : stay ? "KEEP" : "SWITCH");
            action.setTextColor(0xff060a13);
            action.setBackground(UiTheme.card(this, accent, 6, 0));
            name.setText(best == null
                ? (state.opponent == null ? "Scanning foe" : state.roster.size() < 3 ? "Team " + state.roster.size() + "/3" : "Analyzing")
                : best);
            name.setTextSize(13.5f);
            name.setVisibility(View.VISIBLE);
            UiTheme.populateTypes(this, typeBadgesRow, best == null ? "" : dex.typesOf(best));
            updateShieldChip(shieldChip);
            if (state.opponent != null) {
                vsLabel.setText("VS  " + state.opponent + "  [" + dex.formatTypes(state.opponent).toUpperCase(Locale.ROOT) + "]");
                vsMeta.setText((observedFoeShields >= 0 ? "FOE " + observedFoeShields + "/2" : ""));
                vsRow.setVisibility(View.VISIBLE);
            } else vsRow.setVisibility(View.GONE);
        }

        closeDetails.setVisibility(expanded ? View.VISIBLE : View.GONE);
        dismissHud.setVisibility(expanded ? View.VISIBLE : View.GONE);
        if (rescanIcon != null) rescanIcon.setVisibility(partyWindow ? View.VISIBLE : View.GONE);

        boolean showMatchup = !idle && !state.switchPromptActive && shieldDecision == null
            && state.ownActive != null && state.opponent != null;
        statsCard.setVisibility(showMatchup ? View.VISIBLE : View.GONE);
        if (showMatchup) {
            String own = state.ownActive, foe = state.opponent;
            ownTitle.setText("YOU · " + own);
            ownHpText.setText(observedHp != null ? Math.round(observedHp * 100) + "%" : "");
            refreshHpBar(ownHpTrack, observedHp);

            foeTitle.setText("FOE · " + foe);
            foeHpText.setText(observedFoeHp != null ? Math.round(observedFoeHp * 100) + "%" : "");
            refreshHpBar(foeHpTrack, observedFoeHp);

            Dex.FastMatch myFast = dex.bestFastMove(own, foe);
            Dex.FastMatch theirFast = dex.bestFastMove(foe, own);
            List<Dex.MoveThreat> myCharged = dex.evaluateOwnMoves(own, foe, state.movesFor(own));
            if (myCharged.isEmpty()) myCharged = dex.predictOpponentMoves(own, foe, Collections.emptySet(), 1);
            List<Dex.MoveThreat> theirCharged = dex.predictOpponentMoves(foe, own, state.observedMovesFor(foe), 1);

            ownMovesText.setText(moveBlock(own, myFast, myCharged, details, true));
            foeMovesText.setText(moveBlock(foe, theirFast, theirCharged, details, false));
        }

        // Dynamic sub-cards (keep header, vsRow, statsCard = indices 0..2)
        while (panel.getChildCount() > 3) panel.removeViewAt(3);

        if (shieldDecision != null) {
            LinearLayout banner = new LinearLayout(this);
            banner.setOrientation(LinearLayout.VERTICAL);
            banner.setPadding(dp(10), dp(7), dp(10), dp(7));
            boolean useShield = shieldDecision.verdict == CombatInsights.ShieldDecision.Verdict.USE_SHIELD;
            boolean takeHit = shieldDecision.verdict == CombatInsights.ShieldDecision.Verdict.TAKE_HIT;
            int bgColor = useShield ? 0xd02a1804 : takeHit ? 0xd004261d : 0xd00f172a;
            int stroke = useShield ? UiTheme.AMBER : takeHit ? UiTheme.EMERALD : UiTheme.CYAN;
            banner.setBackground(UiTheme.card(this, bgColor, 9, stroke));

            TextView h1 = label(shieldDecision.headline, 11.5f, UiTheme.TEXT_PRIMARY);
            h1.setTypeface(null, Typeface.BOLD);
            h1.setMaxWidth(dp(286));
            banner.addView(h1);
            if (!shieldDecision.detail.isEmpty()) {
                TextView h2 = label(shieldDecision.detail, 10, UiTheme.TEXT_SECONDARY);
                h2.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
                h2.setPadding(0, dp(2), 0, 0);
                h2.setMaxWidth(dp(286));
                banner.addView(h2);
            }
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(298), -2);
            blp.topMargin = dp(6);
            panel.addView(banner, blp);
        }

        if (!idle && state.switchPromptActive && state.opponent != null) {
            String summary = state.switchSummary(dex, best);
            if (!summary.isEmpty()) {
                LinearLayout pickCard = new LinearLayout(this);
                pickCard.setOrientation(LinearLayout.VERTICAL);
                pickCard.setPadding(dp(10), dp(7), dp(10), dp(7));
                pickCard.setBackground(UiTheme.card(this, 0xd01c1607, 9, UiTheme.AMBER));
                TextView tag = label("RECOMMENDED COUNTER", 8.5f, UiTheme.AMBER);
                tag.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
                pickCard.addView(tag);
                TextView pickLine = label(summary, 11, UiTheme.TEXT_PRIMARY);
                pickLine.setTypeface(null, Typeface.BOLD);
                pickLine.setPadding(0, dp(2), 0, 0);
                pickLine.setMaxWidth(dp(280));
                pickCard.addView(pickLine);
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(298), -2);
                plp.topMargin = dp(6);
                panel.addView(pickCard, plp);
            }
        }

        if (!idle && state.ownActive != null && state.opponent != null && !state.switchPromptActive && expanded) {
            CombatInsights.Energy ownEnergy = insights.forPokemon(true, state.ownActive);
            CombatInsights.Energy foeEnergy = insights.forPokemon(false, state.opponent);
            TextView energyView = label("ENERGY  YOU " + ownEnergy.display(now)
                + "  ·  FOE " + foeEnergy.display(now), 9.5f, UiTheme.CYAN);
            energyView.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            energyView.setPadding(0, dp(5), 0, 0);
            panel.addView(energyView);
        }

        if (expanded) {
            if (idle) {
                String joined = state.roster.isEmpty() ? "Waiting for team selection" : String.join("  ·  ", state.roster);
                boolean recent = state.lastPartyAt > 0 && now - state.lastPartyAt < 8000;
                TextView team = label((recent ? "TEAM  " : "LAST  ") + joined, 10, UiTheme.TEXT_SECONDARY);
                team.setPadding(0, dp(5), 0, 0);
                team.setMaxWidth(dp(298));
                panel.addView(team);
                LinearLayout idleTools = new LinearLayout(this);
                idleTools.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams itlp = new LinearLayout.LayoutParams(dp(298), -2);
                itlp.topMargin = dp(6);
                idleTools.addView(compactPillButton("RESCAN TEAM", UiTheme.CYAN, 0x1a38bdf8, 0x5538bdf8, v -> rescanTeam()),
                    new LinearLayout.LayoutParams(0, -2, 1f));
                LinearLayout.LayoutParams stp = new LinearLayout.LayoutParams(0, -2, 1f);
                stp.leftMargin = dp(6);
                idleTools.addView(compactPillButton("STOP HUD", UiTheme.ROSE, 0x1afb7185, 0x55fb7185, v -> stopSelf()), stp);
                panel.addView(idleTools, itlp);
            } else {
                TextView info = label("P = eff power · ? predicted · ✓ seen · " + lastLatency + "ms", 9, UiTheme.TEXT_MUTED);
                info.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
                info.setPadding(0, dp(4), 0, 0);
                panel.addView(info);
                if (!state.roster.isEmpty()) {
                    LinearLayout teamRow = new LinearLayout(this);
                    teamRow.setOrientation(LinearLayout.HORIZONTAL);
                    int idx = 0;
                    for (String member : state.roster) {
                        boolean isFainted = state.fainted.contains(member);
                        int color = isFainted ? UiTheme.ROSE : UiTheme.EMERALD;
                        TextView pill = compactPillButton((isFainted ? "KO " : "OK ") + member,
                            color, (color & 0x00ffffff) | 0x1a000000, (color & 0x00ffffff) | 0x55000000,
                            v -> { state.toggleFaint(member); render(); });
                        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -2, 1f);
                        if (idx++ > 0) mlp.leftMargin = dp(4);
                        teamRow.addView(pill, mlp);
                    }
                    LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(dp(298), -2);
                    trlp.topMargin = dp(5);
                    panel.addView(teamRow, trlp);
                }
                LinearLayout tools = new LinearLayout(this);
                tools.setOrientation(LinearLayout.HORIZONTAL);
                tools.addView(compactPillButton("RESCAN", UiTheme.CYAN, 0x1a38bdf8, 0x5538bdf8, v -> rescanTeam()),
                    new LinearLayout.LayoutParams(0, -2, 1f));
                LinearLayout.LayoutParams rslp = new LinearLayout.LayoutParams(0, -2, 1f);
                rslp.leftMargin = dp(5);
                tools.addView(compactPillButton("RESET", UiTheme.AMBER, 0x1afbbf24, 0x55fbbf24, v -> {
                    state.reset(); hasNameSig = false;
                    observedShields = -1; observedFoeShields = -1; shieldAdviceUntil = 0;
                    render();
                }), rslp);
                LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(0, -2, 1f);
                stlp.leftMargin = dp(5);
                tools.addView(compactPillButton("STOP", UiTheme.ROSE, 0x1afb7185, 0x55fb7185, v -> stopSelf()), stlp);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(298), -2);
                tlp.topMargin = dp(5);
                panel.addView(tools, tlp);
            }
        }
        if (expanded) {
            int opacity = getSharedPreferences("overlay", 0).getInt("hud_opacity", 70);
            TextView opacityControl = compactPillButton("HUD BACKGROUND " + opacity + "%", UiTheme.CYAN,
                0x1a38bdf8, 0x5538bdf8, v -> {
                    int next = opacity == 70 ? 55 : opacity == 55 ? 85 : 70;
                    getSharedPreferences("overlay", 0).edit().putInt("hud_opacity", next).apply();
                    renderedKey = "";
                    render();
                });
            LinearLayout.LayoutParams opacityParams = new LinearLayout.LayoutParams(dp(298), -2);
            opacityParams.topMargin = dp(5);
            panel.addView(opacityControl, opacityParams);
        }
        if (panel.getBackground() != null) {
            int opacity = getSharedPreferences("overlay", 0).getInt("hud_opacity", 70);
            panel.getBackground().setAlpha(Math.round(255 * opacity / 100f));
        }
        panel.post(() -> {
            int nx = Math.max(0, Math.min(width - panel.getWidth(), position.x));
            int ny = Math.max(0, Math.min(height - panel.getHeight(), position.y));
            if (nx != position.x || ny != position.y) {
                position.x = nx;
                position.y = ny;
                wm.updateViewLayout(panel, position);
            }
            updateOverlayBounds();
        });
    }

    private TextView compactPillButton(String text, int color, int bg, int stroke, View.OnClickListener onClick) {
        TextView btn = label(text, 9.5f, color);
        btn.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setSingleLine(true);
        btn.setEllipsize(android.text.TextUtils.TruncateAt.END);
        btn.setPadding(dp(6), dp(5), dp(6), dp(5));
        btn.setBackground(UiTheme.card(this, bg, 7, stroke));
        btn.setOnClickListener(onClick);
        return btn;
    }

    private void updateShieldChip(View shieldChip) {
        if (shieldChip == null) return;
        if (observedShields < 0) {
            shieldChip.setVisibility(View.GONE);
            return;
        }
        shieldChip.setVisibility(View.VISIBLE);
        shieldBadge.setText(observedShields + "/2");
        int color = observedShields == 0 ? UiTheme.TEXT_MUTED : observedShields == 1 ? UiTheme.AMBER : UiTheme.VIOLET;
        int bg = observedShields == 0 ? 0x2664748b : observedShields == 1 ? 0x26f59e0b : 0x26a855f7;
        int stroke = (color & 0x00ffffff) | 0x55000000;
        shieldBadge.setTextColor(color);
        shieldIcon.setImageDrawable(UiTheme.shieldHexIcon(this, 11, color, observedShields > 0));
        shieldChip.setBackground(UiTheme.card(this, bg, 6, stroke));
    }

    private void refreshHpBar(View barView, Float hp) {
        if (!(barView instanceof LinearLayout)) return;
        LinearLayout track = (LinearLayout) barView;
        track.removeAllViews();
        if (hp == null) return;
        float f = Math.max(0.02f, Math.min(1f, hp));
        int fillColor = f > 0.50f ? UiTheme.EMERALD : f > 0.25f ? UiTheme.AMBER : UiTheme.ROSE;
        View fill = new View(this);
        fill.setBackground(UiTheme.card(this, fillColor, 2, 0));
        track.addView(fill, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, f));
        if (f < 0.99f) {
            View rest = new View(this);
            track.addView(rest, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f - f));
        }
    }

    String moveBlock(String mon, Dex.FastMatch fast, List<Dex.MoveThreat> charged, boolean details, boolean isOwn) {
        String f = fast == null ? "F  ?" : "F  ~" + fast.move.name + "  " + String.format(Locale.ROOT, "%.1f/t", fast.dpt);
        StringBuilder c = new StringBuilder();
        int count = details ? Math.min(2, charged.size()) : Math.min(1, charged.size());
        for (int i = 0; i < count; i++) {
            Dex.MoveThreat hit = charged.get(i);
            if (i > 0) c.append('\n');
            c.append(i == 0 ? "C  " : "   ")
                .append(hit.confirmed ? "✓" : "?")
                .append(hit.move.name)
                .append(" P").append(Math.round(hit.effDamage));
            if (hit.mult >= 1.55) c.append(" SE");
            else if (hit.mult <= 0.65) c.append(" RES");
            if (state.opponent != null && state.ownActive != null) {
                Float hp = isOwn
                    ? insights.knownDamage(state.ownActive, hit.move.name, state.opponent)
                    : insights.knownDamage(state.opponent, hit.move.name, state.ownActive);
                if (hp != null) c.append(" ").append(Math.round(hp * 100)).append("%");
            }
        }
        if (c.length() == 0) c.append("C  ?");
        return f + "\n" + c;
    }

    public void onDestroy() {
        ended = true;
        main.removeCallbacks(checkSize);
        if (recordingStore != null) {
            if (recordingId != null) finishObservedSession();
            recordingStore.close();
        }
        if (panel != null && wm != null) try { wm.removeView(panel); } catch (Exception ignored) {}
        if (display != null) display.release();
        if (reader != null) reader.close();
        if (projection != null) projection.stop();
        if (ocr != null) ocr.close();
        if (reusableFrame != null) { reusableFrame.recycle(); reusableFrame = null; }
        if (worker != null) worker.quitSafely();
        stopForeground(true);
        super.onDestroy();
    }
}
