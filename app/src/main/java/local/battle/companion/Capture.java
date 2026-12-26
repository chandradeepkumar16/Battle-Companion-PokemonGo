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
    final Handler main=new Handler(Looper.getMainLooper());
    HandlerThread worker;
    Handler frames;
    MediaProjection projection;
    VirtualDisplay display;
    ImageReader reader;
    TextRecognizer ocr;
    WindowManager wm;
    WindowManager.LayoutParams position;
    LinearLayout panel;
    TextView action, name, ownDamage, foeDamage, closeDetails, dismissHud;
    LinearLayout statsRow;
    Dex dex;
    final BattleState state=new BattleState();
    final CombatInsights insights=new CombatInsights();
    Float observedHp;
    int observedShields=-1;
    int observedFoeShields=-1,pendingFoeShields=-1,foeShieldVotes;
    volatile boolean busy, ended;
    volatile long activeFrameId;
    volatile long lastPartyScan, lastStart, lastLatency;
    long latencyTotal,latencyMax;
    int latencySamples;
    volatile long lastMoveScan;
    volatile long chargeWindowUntil;
    int overlayHideToken;
    int collapseToken;
    long autoDetailsUntil;
    String lastObservedKey="";
    volatile int width,height;
    int generation;
    long lastRender;
    boolean expanded;
    SessionStore recordingStore;
    volatile String recordingId;
    long recordingStart;
    long shieldPromptAt;
    volatile long shieldAdviceUntil;
    long lastChargedMoveAt;
    String lastChargedMoveKey="";
    long lastCountedPromptAt;
    int pendingShields=-1,shieldVotes;
    Float hpBeforeCharge;
    int shieldsBeforeCharge=-1;
    String playerBeforeCharge,foeBeforeCharge,moveToMeasure;
    long measureUntil;
    long measuredPromptAt;
    String recordedFast;
    long ownSwitchUntil;
    Float stableHp,pendingHp;
    Float stableFoeHp,pendingFoeHp;
    int foeHpVotes;
    String lastFoeHpOwner;
    Float observedFoeHp,foeHpBeforeOwnCharge;
    String ownMoveToMeasure,ownBeforeCharge,foeBeforeOwnCharge;
    long ownMeasureUntil;
    long lastOwnChargedAt;
    String lastOwnChargedKey="";
    int hpVotes;
    String lastHpOwner;
    String observedResult;
    final ArrayList<BattleEngine.Event> recorded=new ArrayList<>();
    void startObservedSession() {
        if(recordingId!=null)return;
        insights.reset();observedHp=null;observedShields=-1;
        observedFoeShields=-1;
        long now=SystemClock.elapsedRealtime();
        if(state.lastPartyAt>0 && now-state.lastPartyAt<15000){
            for(String member:state.roster)insights.startAtZero(true,member,now);
            insights.startAtZero(false,state.opponent,now);
        }
        if(recordingStore==null)recordingStore=new SessionStore(this);
        recordingId=java.util.UUID.randomUUID().toString();
        recordingStart=SystemClock.elapsedRealtime();recorded.clear();
        observedResult=null;
        observeIdentity(state.ownActive,true);observeIdentity(state.opponent,false);
        recordingStore.save(recordingId,recorded,false);
    }
    void finishObservedSession() {
        if(recordingId==null)return;
        recorded.add(new BattleEngine.Event(java.util.UUID.randomUUID().toString(),BattleEngine.Kind.END,
            BattleEngine.Side.PLAYER,"",observedResult==null?"Result not seen":observedResult,
            SystemClock.elapsedRealtime()-recordingStart,0,0,1,
            observedResult==null?BattleEngine.Source.DERIVED:BattleEngine.Source.SCREEN_OBSERVATION,
            observedResult==null?0.3:0.9,false));
        recordingStore.save(recordingId,recorded,true);recordingId=null;recorded.clear();
    }
    void toggleRecording() {
        if(recordingId!=null) {
            recordingStore.save(recordingId,recorded,true);
            recordingId=null;recorded.clear();
        } else {
            if(recordingStore==null)recordingStore=new SessionStore(this);
            recordingId=java.util.UUID.randomUUID().toString();
            recordingStart=SystemClock.elapsedRealtime();recorded.clear();
            observeIdentity(state.ownActive,true);
            observeIdentity(state.opponent,false);
            recordingStore.save(recordingId,recorded,false);
        }
        renderedKey="";render();
    }
    void observeIdentity(String name,boolean player) {
        if(recordingId==null || name==null)return;
        BattleEngine.Side side=player?BattleEngine.Side.PLAYER:BattleEngine.Side.OPPONENT;
        String previous=BattleEngine.replay(recorded,BattleEngine.STANDARD).active.get(side);
        if(name.equals(previous))return;
        boolean first=true;
        for(BattleEngine.Event e:recorded)if(e.side==side && e.kind==BattleEngine.Kind.SWITCH)first=false;
        boolean forced=first || (previous!=null && BattleEngine.replay(recorded,BattleEngine.STANDARD)
            .fainted.contains(BattleEngine.slot(side,previous)));
        recorded.add(new BattleEngine.Event(java.util.UUID.randomUUID().toString(),BattleEngine.Kind.SWITCH,
            side,name,"",SystemClock.elapsedRealtime()-recordingStart,0,0,1,
            BattleEngine.Source.SCREEN_OBSERVATION,0.85,forced));
    }
    String sessionSummary() {
        BattleEngine.State s=BattleEngine.replay(recorded,BattleEngine.STANDARD);
        long ms=SystemClock.elapsedRealtime()-recordingStart;
        StringBuilder out=new StringBuilder("Recorded energy estimates");
        for(BattleEngine.Side side:BattleEngine.Side.values()) {
            String mon=s.active.get(side);
            out.append("\n").append(side==BattleEngine.Side.PLAYER?"You":"Foe").append(" · ")
                .append(mon==null?"Unknown":mon).append(" · ").append(s.energy(side)).append(" energy");
            List<String> pool=mon==null?null:dex.speciesMoves.get(Dex.key(mon));
            if(pool!=null)for(String name:pool) {
                Dex.Move move=dex.moves.get(Dex.key(name));if(move==null)continue;
                List<String> fast=dex.speciesFastMoves.get(Dex.key(mon));
                if(fast==null || fast.isEmpty())continue;
                Dex.Move f=dex.fastMoves.get(Dex.key(fast.get(0)));
                if(f!=null)out.append("\n").append(move.name).append(" ~")
                    .append(BattleEngine.fastMovesNeeded(s.energy(side),move.energy,f.energy))
                    .append(" fast moves (").append(f.name).append(")");
            }
            long remaining=s.remaining(side,ms);
            if(remaining>0)out.append("\nSwitch ~").append((remaining+999)/1000).append("s");
        }
        return out.toString();
    }
    void recordFast(Dex.Move move,boolean player) {
        String mon=player?state.ownActive:state.opponent;
        if(recordingId==null || mon==null)return;
        recorded.add(BattleEngine.Event.manual(BattleEngine.Kind.FAST,
            player?BattleEngine.Side.PLAYER:BattleEngine.Side.OPPONENT,mon,move.name,
            SystemClock.elapsedRealtime()-recordingStart,0,move.energy,move.turns,false));
        recordingStore.save(recordingId,recorded,false);
        renderedKey="";render();
    }
    void recordShield() {
        if(recordingId==null)return;
        recorded.add(BattleEngine.Event.manual(BattleEngine.Kind.SHIELD,BattleEngine.Side.PLAYER,
            state.ownActive,"",SystemClock.elapsedRealtime()-recordingStart,0,0,1,false));
        recordingStore.save(recordingId,recorded,false);renderedKey="";render();
    }
    void observeFastHit(String pokemon,boolean player,long now){
        List<String> pool=dex.speciesFastMoves.get(Dex.key(pokemon));
        if(pool==null || pool.isEmpty())return;
        int low=100,high=0;
        for(String name:pool){
            Dex.Move move=dex.fastMoves.get(Dex.key(name));
            if(move==null)continue;
            low=Math.min(low,move.energy);high=Math.max(high,move.energy);
        }
        if(high==0)return;
        insights.forPokemon(player,pokemon).fastRange(low,high,now);
        if(recordingId!=null){
            recorded.add(new BattleEngine.Event(java.util.UUID.randomUUID().toString(),
                BattleEngine.Kind.FAST,player?BattleEngine.Side.PLAYER:BattleEngine.Side.OPPONENT,
                pokemon,"Fast hit · move unknown",
                now-recordingStart,0,0,1,BattleEngine.Source.DERIVED,0.5,false));
            recordingStore.save(recordingId,recorded,false);
        }
    }
    void recordObservedShield(boolean player,long now){
        if(recordingId==null)return;
        recorded.add(new BattleEngine.Event(java.util.UUID.randomUUID().toString(),
            BattleEngine.Kind.SHIELD,player?BattleEngine.Side.PLAYER:BattleEngine.Side.OPPONENT,
            player?state.ownActive:state.opponent,"",now-recordingStart,0,0,1,
            BattleEngine.Source.SCREEN_OBSERVATION,0.8,false));
        recordingStore.save(recordingId,recorded,false);
    }
    void addFastControls(boolean player) {
        String mon=player?state.ownActive:state.opponent;
        if(mon==null)return;
        List<String> pool=dex.speciesFastMoves.get(Dex.key(mon));
        if(pool==null)return;
        LinearLayout row=new LinearLayout(this);
        for(String name:pool) {
            Dex.Move move=dex.fastMoves.get(Dex.key(name));if(move==null)continue;
            Button b=new Button(this);b.setAllCaps(false);b.setTextSize(10);b.setText((player?"+ YOU ":"+ FOE ")+move.name);
            b.setOnClickListener(v->recordFast(move,player));row.addView(b,new LinearLayout.LayoutParams(0,-2,1));
        }
        panel.addView(row,new LinearLayout.LayoutParams(dp(310),-2));
    }
    boolean previousIdle=true;
    String renderedKey="";
    public IBinder onBind(Intent i){return null;}
    public int onStartCommand(Intent i,int flags,int id) {
        if(i==null || "STOP".equals(i.getAction())){stopSelf();return START_NOT_STICKY;}
        if(projection!=null)return START_NOT_STICKY;
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("capture","Battle capture",NotificationManager.IMPORTANCE_LOW));
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,Main.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,Capture.class).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE);
        startForeground(42,new Notification.Builder(this,"capture").setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Battle Companion").setContentText("Battle recognition active")
            .setContentIntent(open).addAction(new Notification.Action.Builder(null,"Stop",stop).build()).build());
        try {
            dex=new Dex(this);
            worker=new HandlerThread("battle-frames");worker.start();frames=new Handler(worker.getLooper());
            projection=getSystemService(MediaProjectionManager.class).getMediaProjection(i.getIntExtra("result",0),(Intent)i.getParcelableExtra("data"));
            projection.registerCallback(new MediaProjection.Callback(){public void onStop(){stopSelf();}},main);
            ocr=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
            wm=getSystemService(WindowManager.class);
            overlay();resize();
            main.postDelayed(checkSize,1000);
        } catch(Exception e){android.util.Log.e("BattleCompanion","Start failed",e);stopSelf();}
        return START_NOT_STICKY;
    }
    final Runnable checkSize=new Runnable(){public void run(){
        if(ended)return;
        android.util.DisplayMetrics m=new android.util.DisplayMetrics();wm.getDefaultDisplay().getRealMetrics(m);
        if(m.widthPixels!=width || m.heightPixels!=height)try{resize();}catch(Exception e){stopSelf();return;}
        main.postDelayed(this,1000);
    }};
    void resize() {
        generation++;
        android.util.DisplayMetrics m=new android.util.DisplayMetrics();wm.getDefaultDisplay().getRealMetrics(m);
        width=m.widthPixels;height=m.heightPixels;
        ImageReader previous=reader;
        reader=ImageReader.newInstance(width,height,PixelFormat.RGBA_8888,2);
        reader.setOnImageAvailableListener(this::frame,frames);
        if(display==null)display=projection.createVirtualDisplay("Battle capture",width,height,m.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader.getSurface(),null,frames);
        else {display.resize(width,height,m.densityDpi);display.setSurface(reader.getSurface());}
        if(previous!=null)previous.close();
    }
    void frame(ImageReader source) {
        Image image=null;
        try {
            image=source.acquireLatestImage();
            if(image==null || ended || busy)return;
            long now=SystemClock.elapsedRealtime();
            if(now-lastStart<90)return;
            busy=true;lastStart=now;
            Image.Plane plane=image.getPlanes()[0];
            int stride=plane.getRowStride()/plane.getPixelStride();
            Bitmap padded=Bitmap.createBitmap(stride,image.getHeight(),Bitmap.Config.ARGB_8888);
            padded.copyPixelsFromBuffer(plane.getBuffer());
            int w=image.getWidth(),h=image.getHeight();
            // The HUD is stable in portrait. Scan the party area at a lower rate.
            boolean party=now-lastPartyScan>(state.roster.size()<3?300:2200);
            if(party)lastPartyScan=now;
            int sw=Math.min(720,w),sh=Math.round((float)h*sw/w);
            int top=Math.round(sh*.16f);
            int start=Math.round(sh*.56f);
            int end=state.roster.size()<3?Math.round(sh*.94f):sh;
            boolean urgent=now<chargeWindowUntil || now<shieldAdviceUntil;
            boolean resultWindow=recordingId!=null && state.lastBattleAt>0 &&
                now-state.lastBattleAt<30000;
            boolean moveScan=(state.opponent!=null || resultWindow) &&
                now-lastMoveScan>(urgent?150:600);
            if(moveScan)lastMoveScan=now;
            int middleStart=Math.round(sh*.16f),middleEnd=Math.round(sh*.86f);
            int middleScale=resultWindow && state.opponent==null?1:2;
            int middle=moveScan?(middleEnd-middleStart)/middleScale:0;
            int extra=party?end-start:0;
            Bitmap scan=Bitmap.createBitmap(sw,top+middle+extra,Bitmap.Config.ARGB_8888);
            Canvas c=new Canvas(scan);
            Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
            c.drawBitmap(padded,new Rect(0,0,w,Math.round(h*.16f)),new Rect(0,0,sw,top),paint);
            if(moveScan)c.drawBitmap(padded,new Rect(0,Math.round(h*.16f),w,Math.round(h*.86f)),new Rect(0,top,sw,top+middle),paint);
            if(party)c.drawBitmap(padded,new Rect(0,Math.round(h*.56f),w,Math.round((float)h*end/sh)),new Rect(0,top+middle,sw,top+middle+extra),paint);
            int balls=countBalls(padded,w,h);
            Float frameHp=readHealth(padded,w,h);
            Float frameFoeHp=readHealth(padded,w,h,true);
            int frameShields=readShields(padded,w,h);
            int frameFoeShields=readShields(padded,w,h,true);
            padded.recycle();
            int epoch=generation;
            long frameId=++activeFrameId;
            main.postDelayed(()->{if(activeFrameId==frameId && busy)busy=false;},2500);
            ocr.process(InputImage.fromBitmap(scan,0)).addOnCompleteListener(task->{
                try {
                    if(ended || epoch!=generation || frameId!=activeFrameId || !task.isSuccessful())return;
                    Text result=task.getResult();
                    List<BattleState.Observation> seen=new ArrayList<>();
                    List<String> moves=new ArrayList<>();
                    StringBuilder middleText=new StringBuilder();
                    for(Text.TextBlock block:result.getTextBlocks())for(Text.Line line:block.getLines()) {
                        Rect box=line.getBoundingBox();if(box==null)continue;
                        boolean isTop=box.centerY()<top;
                        boolean isMiddle=moveScan && box.centerY()>=top && box.centerY()<top+middle;
                        float y=isTop?(float)box.centerY()/sh:isMiddle?
                            (float)(middleStart+(box.centerY()-top)*middleScale)/sh:
                            (float)(start+box.centerY()-top-middle)/sh;
                        float x=(float)box.centerX()/sw;
                        if(isMiddle)middleText.append(line.getText()).append(' ');
                        // Only identify species in the name bar or party label row.
                        if((isTop && y>.04f && y<.145f) || (!isTop && !isMiddle && y>.65f && y<.92f)) {
                            String species=dex.recognize(line.getText(),Collections.emptySet());
                            if(species!=null)seen.add(new BattleState.Observation(species,x,y));
                        }
                        if(!isTop && !isMiddle && y>.86f) {
                            String move=dex.recognizeMove(line.getText());
                            if(move!=null)moves.add(move);
                        }
                    }
                    List<String> enemyMoves=new ArrayList<>();
                    String announcement=middleText.toString();
                    String normalized=Dex.normalizeWords(announcement);
                    long observedAt=SystemClock.elapsedRealtime();
                    String fullText=Dex.normalizeWords(result.getText());
                    String compactText=Dex.key(result.getText());
                    if(compactText.contains("youwin") || fullText.contains(" you win ") ||
                        fullText.contains(" you wln ") ||
                        fullText.contains(" victory "))observedResult="Victory";
                    else if(compactText.contains("goodeffort") || fullText.contains(" good effort ") ||
                        fullText.contains(" you lose ") ||
                        fullText.contains(" effort "))observedResult="Defeat";
                    if(normalized.contains(" attack incoming ") || normalized.contains(" protect shield ")) {
                        if(observedAt-shieldPromptAt>12000){
                            shieldPromptAt=observedAt;
                            hpBeforeCharge=observedHp;
                            shieldsBeforeCharge=observedShields;
                            playerBeforeCharge=state.ownActive;
                            foeBeforeCharge=state.opponent;
                            moveToMeasure=null;
                        }
                        shieldAdviceUntil=observedAt+5500;
                        chargeWindowUntil=observedAt+9000;
                        if(expanded)closeExpanded();
                    }
                    if(state.opponent!=null && observedAt<chargeWindowUntil && normalized.contains(" used ")) {
                        String enemyMove=dex.recognizeOpponentMove(announcement,state.opponent);
                        String ownKey=state.ownActive==null?"":Dex.normalizeWords(state.ownActive).trim();
                        boolean ownAnnouncement=!ownKey.isEmpty() && normalized.contains(" "+ownKey+" used ");
                        String chargedKey=state.opponent+":"+enemyMove;
                        if(enemyMove!=null && !ownAnnouncement && shieldPromptAt!=lastCountedPromptAt) {
                            enemyMoves.add(enemyMove);
                            moveToMeasure=enemyMove;measureUntil=observedAt+2400;
                            shieldAdviceUntil=0;
                            lastCountedPromptAt=shieldPromptAt;
                            lastChargedMoveKey=chargedKey;lastChargedMoveAt=observedAt;
                            android.util.Log.i("BattleCompanion","Confirmed opponent charged move: "+enemyMove);
                            hideForCharge(1400);
                        }
                    }
                    if(state.ownActive!=null && normalized.contains(" used ") &&
                        normalized.contains(" "+Dex.normalizeWords(state.ownActive).trim()+" used ")){
                        String used=dex.recognizeOpponentMove(announcement,state.ownActive);
                        String key=state.ownActive+":"+used;
                        if(used!=null && (!key.equals(lastOwnChargedKey) || observedAt-lastOwnChargedAt>8000)){
                            lastOwnChargedKey=key;lastOwnChargedAt=observedAt;
                            ownMoveToMeasure=used;ownMeasureUntil=observedAt+2400;
                            foeHpBeforeOwnCharge=observedFoeHp;
                            ownBeforeCharge=state.ownActive;foeBeforeOwnCharge=state.opponent;
                            Dex.Move definition=dex.moves.get(Dex.key(used));
                            if(definition!=null)insights.forPokemon(true,state.ownActive).charged(definition.energy,observedAt);
                            if(recordingId!=null){
                                recorded.add(new BattleEngine.Event(java.util.UUID.randomUUID().toString(),
                                    BattleEngine.Kind.CHARGED,BattleEngine.Side.PLAYER,state.ownActive,used,
                                    observedAt-recordingStart,0,definition==null?0:definition.energy,1,
                                    BattleEngine.Source.SCREEN_OBSERVATION,0.8,false));
                                recordingStore.save(recordingId,recorded,false);
                            }
                        }
                    }
                    String oldOwn=state.ownActive,oldFoe=state.opponent;
                    Set<String> oldRoster=new HashSet<>(state.roster);
                    Set<String> oldFainted=new HashSet<>(state.fainted);
                    state.update(seen,moves,enemyMoves,result.getText(),SystemClock.elapsedRealtime(),balls);
                    if(recordingId!=null && state.lastPartyAt>observedAt-1500 &&
                        observedAt-state.lastBattleAt>8000){
                        finishObservedSession();observedResult=null;
                    }
                    if(observedResult!=null && state.lastPartyAt>0 &&
                        observedAt-state.lastPartyAt<10000 &&
                        !Objects.equals(oldFoe,state.opponent))observedResult=null;
                    if(!Objects.equals(oldOwn,state.ownActive)){
                        stableHp=pendingHp=null;hpVotes=0;lastHpOwner=state.ownActive;
                        if(oldOwn!=null && state.ownActive!=null && oldRoster.equals(state.roster)
                            && !state.fainted.contains(oldOwn)
                            && (observedHp==null || observedHp>.05f))
                            ownSwitchUntil=observedAt+45000;
                    }
                    if(!Objects.equals(oldFoe,state.opponent)){
                        stableFoeHp=pendingFoeHp=null;foeHpVotes=0;
                        lastFoeHpOwner=state.opponent;
                        if(state.opponent!=null && !insights.forPokemon(false,state.opponent).observed
                            && recordingId!=null && state.lastPartyAt>0)
                            insights.startAtZero(false,state.opponent,observedAt);
                    }
                    if(!oldRoster.equals(state.roster) && state.lastPartyAt>observedAt-2000){
                        if(recordingId!=null)finishObservedSession();
                        observedResult=null;
                        insights.reset();observedHp=null;observedShields=-1;ownSwitchUntil=0;
                    }
                    if(state.ownActive!=null && state.opponent!=null){
                        if(frameHp!=null)observedHp=frameHp;
                        if(frameFoeHp!=null)observedFoeHp=frameFoeHp;
                        if(frameShields==pendingShields)shieldVotes++;
                        else {pendingShields=frameShields;shieldVotes=1;}
                        if(frameShields>=0 && shieldVotes>=5){
                            if(observedShields<0 && frameShields>0)observedShields=frameShields;
                            else if(frameShields==observedShields-1 &&
                                lastCountedPromptAt==shieldPromptAt &&
                                observedAt-lastChargedMoveAt>300 && observedAt-lastChargedMoveAt<6000){
                                recordObservedShield(true,observedAt);
                                observedShields=frameShields;
                            }
                        }
                        if(frameFoeShields==pendingFoeShields)foeShieldVotes++;
                        else {pendingFoeShields=frameFoeShields;foeShieldVotes=1;}
                        if(frameFoeShields>=0 && foeShieldVotes>=5){
                            if(observedFoeShields<0 && frameFoeShields>0)observedFoeShields=frameFoeShields;
                            else if(frameFoeShields==observedFoeShields-1 &&
                                observedAt-lastOwnChargedAt>300 && observedAt-lastOwnChargedAt<6000){
                                recordObservedShield(false,observedAt);
                                observedFoeShields=frameFoeShields;
                            }
                        }
                    }
                    if(frameHp!=null && state.ownActive!=null && state.opponent!=null
                        && Objects.equals(lastHpOwner,state.ownActive)){
                        if(pendingHp!=null && Math.abs(pendingHp-frameHp)<.025f)hpVotes++;
                        else {pendingHp=frameHp;hpVotes=1;}
                        if(hpVotes>=2){
                            if(stableHp!=null && stableHp-frameHp>.012f
                                && observedAt>chargeWindowUntil && observedAt>measureUntil)
                                observeFastHit(state.opponent,false,observedAt);
                            stableHp=frameHp;
                        }
                    }
                    if(frameFoeHp!=null && state.ownActive!=null && state.opponent!=null
                        && Objects.equals(lastFoeHpOwner,state.opponent)){
                        if(pendingFoeHp!=null && Math.abs(pendingFoeHp-frameFoeHp)<.025f)foeHpVotes++;
                        else {pendingFoeHp=frameFoeHp;foeHpVotes=1;}
                        if(foeHpVotes>=2){
                            if(stableFoeHp!=null && stableFoeHp-frameFoeHp>.012f &&
                                observedAt>ownMeasureUntil && observedAt>chargeWindowUntil)
                                observeFastHit(state.ownActive,true,observedAt);
                            stableFoeHp=frameFoeHp;
                        }
                    }
                    if(shieldPromptAt>0 && measuredPromptAt!=shieldPromptAt &&
                        observedAt-shieldPromptAt>1200 && observedAt-shieldPromptAt<6000 &&
                        frameHp!=null
                        && hpBeforeCharge!=null && Objects.equals(playerBeforeCharge,state.ownActive)
                        && Objects.equals(foeBeforeCharge,state.opponent)
                        && shieldsBeforeCharge>=0 && observedShields==shieldsBeforeCharge
                        && hpBeforeCharge-frameHp>=.08f){
                        float loss=hpBeforeCharge-frameHp;
                        String observedMove=moveToMeasure==null?"*":moveToMeasure;
                        insights.observeDamage(foeBeforeCharge,observedMove,playerBeforeCharge,loss);
                        measuredPromptAt=shieldPromptAt;
                        moveToMeasure=null;
                    }
                    if(observedAt>=measureUntil)moveToMeasure=null;
                    if(ownMoveToMeasure!=null && observedAt<ownMeasureUntil &&
                        frameFoeHp!=null && foeHpBeforeOwnCharge!=null &&
                        Objects.equals(ownBeforeCharge,state.ownActive) &&
                        Objects.equals(foeBeforeOwnCharge,state.opponent) &&
                        foeHpBeforeOwnCharge-frameFoeHp>=.04f){
                        insights.observeDamage(ownBeforeCharge,ownMoveToMeasure,foeBeforeOwnCharge,
                            foeHpBeforeOwnCharge-frameFoeHp);
                        ownMoveToMeasure=null;
                    }
                    if(observedAt>=ownMeasureUntil)ownMoveToMeasure=null;
                    if(state.opponent!=null)for(String move:enemyMoves){
                        Dex.Move definition=dex.moves.get(Dex.key(move));
                        if(definition!=null)insights.forPokemon(false,state.opponent).charged(definition.energy,observedAt);
                    }
                    if(recordingId==null && observedResult==null && state.ownActive!=null && state.opponent!=null
                        && SystemClock.elapsedRealtime()-state.lastBattleAt<2000)startObservedSession();
                    if(recordingId!=null) {
                        int before=recorded.size();
                        if(!Objects.equals(oldOwn,state.ownActive))observeIdentity(state.ownActive,true);
                        if(!Objects.equals(oldFoe,state.opponent))observeIdentity(state.opponent,false);
                        long elapsed=SystemClock.elapsedRealtime()-recordingStart;
                        for(String faint:state.fainted)if(!oldFainted.contains(faint))
                            recorded.add(new BattleEngine.Event(java.util.UUID.randomUUID().toString(),BattleEngine.Kind.FAINT,
                                BattleEngine.Side.PLAYER,faint,"",elapsed,0,0,1,BattleEngine.Source.SCREEN_OBSERVATION,0.8,false));
                        if(!Objects.equals(oldFoe,state.opponent) || !enemyMoves.isEmpty()) {
                            // Store observed move names without assuming an energy cost.
                            for(String move:enemyMoves) {
                                Dex.Move definition=dex.moves.get(Dex.key(move));
                                recorded.add(new BattleEngine.Event(java.util.UUID.randomUUID().toString(),
                                    BattleEngine.Kind.CHARGED,BattleEngine.Side.OPPONENT,state.opponent,move,elapsed,0,
                                    definition==null?0:definition.energy,1,BattleEngine.Source.SCREEN_OBSERVATION,0.85,false));
                            }
                        }
                        if(recorded.size()!=before)recordingStore.save(recordingId,recorded,false);
                    }
                    if(observedResult!=null && recordingId!=null)finishObservedSession();
                    lastLatency=SystemClock.elapsedRealtime()-now;
                    latencyTotal+=lastLatency;latencyMax=Math.max(latencyMax,lastLatency);
                    if(++latencySamples>=30){
                        android.util.Log.i("BattleCompanion","Capture-to-state ms avg="+
                            (latencyTotal/latencySamples)+" max="+latencyMax+
                            " foe="+state.opponent+" hp="+observedHp+
                            " shields="+observedShields);
                        latencySamples=0;latencyTotal=latencyMax=0;
                    }
                    render();
                } catch(Exception e){android.util.Log.w("BattleCompanion","Recognition failed",e);}
                finally{scan.recycle();if(frameId==activeFrameId)busy=false;}
            });
        } catch(Exception e){busy=false;android.util.Log.w("BattleCompanion","Frame failed",e);}
        finally{if(image!=null)image.close();}
    }
    Float readHealth(Bitmap b,int w,int h) {
        return readHealth(b,w,h,false);
    }
    Float readHealth(Bitmap b,int w,int h,boolean opponent) {
        if(h<=w)return null;
        int left=Math.round(w*(opponent?.505f:.064f));
        int right=Math.round(w*(opponent?.785f:.34f));
        int samples=Math.max(1,(right-left)/3);
        float bestScore=0,bestHealth=-1;
        for(int y=Math.round(h*.25f);y<Math.round(h*.73f)-12;y+=3){
            int border=0,inside=0,filled=0;
            for(int x=left;x<right;x+=3){
                int edge=b.getPixel(x,y),p=b.getPixel(x,y+8);
                int er=Color.red(edge),eg=Color.green(edge),eb=Color.blue(edge);
                if((er>175 && eg>175 && eb>175) ||
                    (er>180 && eg>90 && eg<210 && eb<100))border++;
                int r=Color.red(p),g=Color.green(p),blue=Color.blue(p);
                boolean dark=r<110 && g<125 && blue<155;
                boolean health=(g>125 && g>r*1.18f) ||
                    (r>125 && r>g*1.27f && r>blue*1.3f) ||
                    (r>135 && g>100 && blue<g*.8f);
                if(dark || health)inside++;
                if(health)filled++;
            }
            float score=(float)Math.min(border,inside)/samples;
            if(border>samples*.65f && inside>samples*.65f && score>bestScore){
                bestScore=score;bestHealth=(float)filled/Math.max(1,inside);
            }
        }
        return bestHealth<0?null:Math.min(1f,bestHealth);
    }
    int readShields(Bitmap b,int w,int h) {
        return readShields(b,w,h,false);
    }
    int readShields(Bitmap b,int w,int h,boolean opponent) {
        if(h<=w)return -1;
        int found=0;
        for(float center:opponent?new float[]{.718f,.763f}:new float[]{.237f,.282f}){
            int purple=0,cx=Math.round(w*center),cy=Math.round(h*.106f);
            for(int y=Math.max(0,cy-h/170);y<Math.min(h,cy+h/170);y+=3)
                for(int x=Math.max(0,cx-w/90);x<Math.min(w,cx+w/90);x+=3){
                    int p=b.getPixel(x,y);
                    if(Color.red(p)>100 && Color.blue(p)>Color.green(p)*1.15f
                        && Color.blue(p)>Color.red(p)*.9f)purple++;
                }
            if(purple>8)found++;
        }
        return found;
    }
    int countBalls(Bitmap b,int w,int h) {
        if(h<=w)return -1;
        int count=0;
        for(float col:new float[]{.052f,.107f,.162f}) {
            int cx=Math.round(w*col),cy=Math.round(h*.101f),rx=Math.max(2,Math.round(w*.012f)),ry=Math.max(2,Math.round(h*.005f)),red=0;
            for(int y=Math.max(0,cy-ry);y<Math.min(h,cy+ry);y+=3)
                for(int x=Math.max(0,cx-rx);x<Math.min(w,cx+rx);x+=3) {
                    int p=b.getPixel(x,y);
                    if(Color.red(p)>110 && Color.red(p)>Color.green(p)*1.4f && Color.red(p)>Color.blue(p)*1.3f)red++;
                }
            if(red>5)count++;
        }
        return count;
    }
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    GradientDrawable pill(int color) {
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(12));return d;
    }
    TextView label(String s,int size,int color) {
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;
    }
    void hideForCharge(int ms) {
        if(panel==null)return;
        if(expanded){expanded=false;++collapseToken;render();}
        panel.setVisibility(View.INVISIBLE);
        int token=++overlayHideToken;
        main.postDelayed(()->{if(!ended && token==overlayHideToken)panel.setVisibility(View.VISIBLE);},ms);
    }
    void toggleExpanded() {
        expanded=!expanded;
        int token=++collapseToken;
        render();
        if(expanded)main.postDelayed(()->{if(!ended && token==collapseToken){expanded=false;render();}},5000);
    }
    void closeExpanded() {
        if(!expanded)return;
        expanded=false;++collapseToken;render();
    }
    void overlay() {
        panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(10),dp(6),dp(10),dp(6));panel.setBackground(pill(0xf0182433));
        panel.setOnClickListener(v->{if(expanded)closeExpanded();else toggleExpanded();});
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
        action=label("SCAN",11,0xff7dd3fc);action.setTypeface(null,Typeface.BOLD);
        action.setPadding(0,0,dp(7),0);row.addView(action);
        name=label("Identifying…",15,0xffffffff);name.setTypeface(null,Typeface.BOLD);row.addView(name);
        closeDetails=label("×",20,0xffcbd5e1);closeDetails.setPadding(dp(12),0,dp(2),0);
        closeDetails.setOnTouchListener((v,e)->{if(e.getActionMasked()==MotionEvent.ACTION_UP)closeExpanded();return true;});row.addView(closeDetails);
        dismissHud=label("Dismiss",11,0xfffda4af);
        dismissHud.setPadding(dp(10),dp(6),dp(4),dp(6));
        dismissHud.setContentDescription("Dismiss Battle Companion overlay");
        dismissHud.setOnClickListener(v->stopSelf());row.addView(dismissHud);
        panel.addView(row);
        statsRow=new LinearLayout(this);statsRow.setOrientation(LinearLayout.HORIZONTAL);
        statsRow.setPadding(0,dp(2),0,0);
        ownDamage=label("",10,0xffa7f3d0);
        foeDamage=label("",10,0xfffda4af);
        LinearLayout.LayoutParams half=new LinearLayout.LayoutParams(0,-2,1);
        half.rightMargin=dp(8);statsRow.addView(ownDamage,half);
        statsRow.addView(foeDamage,new LinearLayout.LayoutParams(0,-2,1));
        statsRow.setOnClickListener(v->toggleExpanded());
        panel.addView(statsRow,new LinearLayout.LayoutParams(dp(310),-2));
        position=new WindowManager.LayoutParams(-2,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT);
        position.gravity=Gravity.TOP|Gravity.LEFT;
        SharedPreferences prefs=getSharedPreferences("overlay",0);
        position.x=prefs.getInt("x",dp(10));position.y=prefs.getInt("y",dp(155));
        row.setOnTouchListener(new View.OnTouchListener(){
            float x,y;int ox,oy;boolean moved;
            public boolean onTouch(View v,MotionEvent e) {
                switch(e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        x=e.getRawX();y=e.getRawY();ox=position.x;oy=position.y;moved=false;return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx=Math.round(e.getRawX()-x),dy=Math.round(e.getRawY()-y);
                        if(Math.abs(dx)+Math.abs(dy)>dp(5))moved=true;
                        if(moved){position.x=Math.max(0,Math.min(width-panel.getWidth(),ox+dx));
                            position.y=Math.max(0,Math.min(height-panel.getHeight(),oy+dy));wm.updateViewLayout(panel,position);}
                        return true;
                    case MotionEvent.ACTION_UP:
                        if(moved)prefs.edit().putInt("x",position.x).putInt("y",position.y).apply();
                        else toggleExpanded();
                        return true;
                    default:return true;
                }
            }
        });
        wm.addView(panel,position);render();
    }
    void render() {
        if(panel==null || ended)return;
        long now=SystemClock.elapsedRealtime();
        String best=state.recommendation(dex,insights,now,ownSwitchUntil);
        boolean stay=best!=null && best.equals(state.ownActive);
        String observedKey=state.observedOpponentMoves.toString();
        if(!observedKey.equals(lastObservedKey)) {
            lastObservedKey=observedKey;
            if(!state.observedOpponentMoves.isEmpty()) {
                autoDetailsUntil=now+4500;
                main.postDelayed(this::render,4600);
            }
        }
        boolean idle=state.lastBattleAt==0 || now-state.lastBattleAt>8000;
        if(recordingId!=null && state.lastBattleAt>0 && now-state.lastBattleAt>30000)
            finishObservedSession();
        if(idle && !previousIdle){expanded=false;++collapseToken;}
        previousIdle=idle;
        boolean details=expanded || now<autoDetailsUntil;
        String key=String.valueOf(best)+"|"+stay+"|"+expanded+"|"+details+"|"+idle+"|"+state.opponent+"|"+state.roster+"|"+state.fainted+"|"+state.ownActive+"|"+state.ownChargedMoves+"|"+state.observedOpponentMoves+"|"+recordingId+"|"+observedShields+"|"+observedHp+"|"+shieldAdviceUntil+"|"+(now/1000);
        if(key.equals(renderedKey))return;
        renderedKey=key;
        action.setText(idle?"Battle Companion Mode":best==null?"READING":stay?"KEEP":"SWITCH");
        action.setTextColor(best==null?0xff7dd3fc:stay?0xff6ee7b7:0xfffbbf24);
        name.setText(best==null?(state.roster.size()<3?"team "+state.roster.size()+"/3…":state.opponent==null?"opponent…":"Identifying…"):best);
        name.setVisibility(idle?View.GONE:View.VISIBLE);
        closeDetails.setVisibility(expanded?View.VISIBLE:View.GONE);
        dismissHud.setVisibility(expanded?View.VISIBLE:View.GONE);
        statsRow.setVisibility(idle || state.ownActive==null || state.opponent==null?View.GONE:View.VISIBLE);
        LinearLayout.LayoutParams statsSize=(LinearLayout.LayoutParams)statsRow.getLayoutParams();
        statsSize.width=-2;statsRow.setLayoutParams(statsSize);
        String own=state.ownActive, foe=state.opponent;
        if(own!=null && foe!=null) {
            Dex.FastMatch myFast=dex.bestFastMove(own,foe);
            Dex.FastMatch theirFast=dex.bestFastMove(foe,own);
            List<Dex.MoveThreat> myCharged=dex.evaluateOwnMoves(own,foe,state.movesFor(own));
            if(myCharged.isEmpty())myCharged=dex.predictOpponentMoves(own,foe,Collections.emptySet(),1);
            List<Dex.MoveThreat> theirCharged=dex.predictOpponentMoves(foe,own,state.observedMovesFor(foe),1);
            ownDamage.setText(details?damageLine("YOU",myFast,myCharged,true):compactLine("YOU",myFast,myCharged));
            foeDamage.setText(details?damageLine("FOE",theirFast,theirCharged,true):compactLine("FOE",theirFast,theirCharged));
        } else {ownDamage.setText("");foeDamage.setText("");}
        sizeMoveLabels();
        while(panel.getChildCount()>2)panel.removeViewAt(2);
        if(!idle && state.ownActive!=null && state.opponent!=null){
            CombatInsights.Energy ownEnergy=insights.forPokemon(true,state.ownActive);
            CombatInsights.Energy foeEnergy=insights.forPokemon(false,state.opponent);
            String energyText="Energy  you "+ownEnergy.display(now)+" · foe "+foeEnergy.display(now);
            if(expanded)panel.addView(label(energyText,10,0xff67e8f9));
            if(now<shieldAdviceUntil){
                List<Dex.MoveThreat> threats=dex.predictOpponentMoves(state.opponent,state.ownActive,
                    state.observedMovesFor(state.opponent),99);
                int living=state.roster.size()-state.fainted.size();
                Float measured=null;
                for(Dex.MoveThreat threat:threats){
                    Float value=insights.knownDamage(state.opponent,threat.move.name,state.ownActive);
                    if(value!=null && (measured==null || value>measured))measured=value;
                }
                if(measured==null)measured=insights.knownDamage(state.opponent,"*",state.ownActive);
                String advice=CombatInsights.shieldAdvice(observedShields,observedHp,threats,living,measured);
                panel.addView(label(advice,10,0xfffbbf24));
            }
        }
        if(expanded) {
            if(idle) {
                String joined=state.roster.isEmpty()?"Waiting for team selection":String.join(" · ",state.roster);
                boolean recent=state.lastPartyAt>0 && now-state.lastPartyAt<8000;
                TextView team=label((recent?"Selected team: ":"Last team: ")+joined,11,0xffcbd5e1);
                team.setMaxWidth(dp(310));panel.addView(team);
            } else {
            TextView info=label("Foe: "+(state.opponent==null?"identifying":state.opponent)+
                "  ·  Team "+state.roster.size()+"/3",12,0xffcbd5e1);
            panel.addView(info);
            TextView estimate=label("P = effective power, not HP damage · ? predicted · ✓ seen",10,0xff94a3b8);
            panel.addView(estimate);
            LinearLayout teamRow=new LinearLayout(this);teamRow.setOrientation(LinearLayout.HORIZONTAL);
            for(String member:state.roster) {
                Button b=new Button(this);b.setAllCaps(false);
                b.setTextSize(10);b.setSingleLine(true);b.setEllipsize(android.text.TextUtils.TruncateAt.END);
                b.setText((state.fainted.contains(member)?"✕ ":"✓ ")+member);
                b.setOnClickListener(v->{state.toggleFaint(member);render();});
                teamRow.addView(b,new LinearLayout.LayoutParams(0,-2,1));
            }
            panel.addView(teamRow,new LinearLayout.LayoutParams(dp(310),-2));
            LinearLayout tools=new LinearLayout(this);tools.setOrientation(LinearLayout.HORIZONTAL);
            Button reset=new Button(this);reset.setText("Reset");reset.setOnClickListener(v->{state.reset();render();});tools.addView(reset,new LinearLayout.LayoutParams(0,-2,1));
            Button stop=new Button(this);stop.setText("Stop");stop.setOnClickListener(v->stopSelf());tools.addView(stop,new LinearLayout.LayoutParams(0,-2,1));
            panel.addView(tools,new LinearLayout.LayoutParams(dp(310),-2));
            }
            if(recordingId!=null && !idle)
                panel.addView(label("Battle saved automatically · move counts require visible evidence",11,0xffa7f3d0));
        }
        panel.post(()->{
            int nx=Math.max(0,Math.min(width-panel.getWidth(),position.x));
            int ny=Math.max(0,Math.min(height-panel.getHeight(),position.y));
            if(nx!=position.x || ny!=position.y){position.x=nx;position.y=ny;wm.updateViewLayout(panel,position);}
        });
    }
    String damageLine(String side,Dex.FastMatch fast,List<Dex.MoveThreat> charged,boolean details) {
        String f=fast==null?"?":"?"+fast.move.name+" ~"+String.format(Locale.ROOT,"%.1f/t",fast.dpt);
        StringBuilder c=new StringBuilder();
        int count=details?Math.min(2,charged.size()):Math.min(1,charged.size());
        for(int i=0;i<count;i++) {
            Dex.MoveThreat hit=charged.get(i);
            if(i>0)c.append(" / ");
            c.append(hit.confirmed?"✓":"?").append(hit.move.name).append(" P").append(Math.round(hit.effDamage));
            if(state.opponent!=null && state.ownActive!=null){
                Float hp="FOE".equals(side)?
                    insights.knownDamage(state.opponent,hit.move.name,state.ownActive):
                    insights.knownDamage(state.ownActive,hit.move.name,state.opponent);
                if(hp!=null)c.append(" · hit ~").append(Math.round(hp*100)).append("% HP");
            }
        }
        if(c.length()==0)c.append('?');
        return side+"  F "+f+"\nC "+c;
    }
    void sizeMoveLabels() {
        int available=Math.max(dp(120),width-dp(44));
        int a=labelWidth(ownDamage),b=labelWidth(foeDamage);
        int budget=Math.max(dp(80),available-dp(8));
        if(a+b>budget){
            int first=Math.min(a,Math.max(budget/2,budget-b));
            a=first;b=Math.min(b,budget-a);
        }
        LinearLayout.LayoutParams left=(LinearLayout.LayoutParams)ownDamage.getLayoutParams();
        LinearLayout.LayoutParams right=(LinearLayout.LayoutParams)foeDamage.getLayoutParams();
        left.weight=0;left.width=a;right.weight=0;right.width=b;
        ownDamage.setLayoutParams(left);foeDamage.setLayoutParams(right);
    }
    int labelWidth(TextView view){
        int longest=0;
        for(String line:view.getText().toString().split("\n"))
            longest=Math.max(longest,(int)Math.ceil(view.getPaint().measureText(line)));
        return longest+dp(2);
    }
    String compactLine(String side,Dex.FastMatch fast,List<Dex.MoveThreat> charged) {
        String f=fast==null?"unknown":"?"+fast.move.name+" "+String.format(Locale.ROOT,"%.1f",fast.dpt)+"/t";
        String c=charged.isEmpty()?"unknown":(charged.get(0).confirmed?"✓":"?")+
            charged.get(0).move.name+" P"+Math.round(charged.get(0).effDamage);
        return side+" F "+f+"\nC "+c;
    }
    String moveDetails(Dex.FastMatch fast,List<Dex.MoveThreat> charged) {
        String f=fast==null?"Fast unknown":"Fast ?"+fast.move.name;
        if(charged.isEmpty())return f+" · Charged unknown";
        Dex.MoveThreat hit=charged.get(0);
        return f+" · Charged "+(hit.confirmed?"✓":"?")+hit.move.name;
    }
    public void onDestroy(){
        ended=true;main.removeCallbacks(checkSize);
        if(recordingStore!=null){
            if(recordingId!=null)finishObservedSession();
            recordingStore.close();
        }
        if(panel!=null && wm!=null)try{wm.removeView(panel);}catch(Exception ignored){}
        if(display!=null)display.release();if(reader!=null)reader.close();
        if(projection!=null)projection.stop();if(ocr!=null)ocr.close();
        if(worker!=null)worker.quitSafely();stopForeground(true);super.onDestroy();
    }
}
