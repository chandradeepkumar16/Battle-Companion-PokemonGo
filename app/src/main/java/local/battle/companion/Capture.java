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
    volatile boolean busy, ended;
    volatile long activeFrameId;
    volatile long lastPartyScan, lastStart, lastLatency;
    volatile long lastMoveScan;
    long chargeWindowUntil;
    int overlayHideToken;
    int collapseToken;
    long autoDetailsUntil;
    String lastObservedKey="";
    volatile int width,height;
    int generation;
    long lastRender;
    boolean expanded;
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
        if(display!=null)display.release();
        if(reader!=null)reader.close();
        reader=ImageReader.newInstance(width,height,PixelFormat.RGBA_8888,2);
        reader.setOnImageAvailableListener(this::frame,frames);
        display=projection.createVirtualDisplay("Battle capture",width,height,m.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader.getSurface(),null,frames);
    }
    void frame(ImageReader source) {
        Image image=null;
        try {
            image=source.acquireLatestImage();
            if(image==null || ended || busy)return;
            long now=SystemClock.elapsedRealtime();
            if(now-lastStart<120)return;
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
            boolean moveScan=state.opponent!=null && now-lastMoveScan>350;
            if(moveScan)lastMoveScan=now;
            int middleStart=Math.round(sh*.16f),middleEnd=Math.round(sh*.86f);
            int middle=moveScan?(middleEnd-middleStart)/2:0;
            int extra=party?end-start:0;
            Bitmap scan=Bitmap.createBitmap(sw,top+middle+extra,Bitmap.Config.ARGB_8888);
            Canvas c=new Canvas(scan);
            Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
            c.drawBitmap(padded,new Rect(0,0,w,Math.round(h*.16f)),new Rect(0,0,sw,top),paint);
            if(moveScan)c.drawBitmap(padded,new Rect(0,Math.round(h*.16f),w,Math.round(h*.86f)),new Rect(0,top,sw,top+middle),paint);
            if(party)c.drawBitmap(padded,new Rect(0,Math.round(h*.56f),w,Math.round((float)h*end/sh)),new Rect(0,top+middle,sw,top+middle+extra),paint);
            int balls=countBalls(padded,w,h);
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
                            (float)(middleStart+(box.centerY()-top)*2)/sh:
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
                    if(normalized.contains(" attack incoming ") || normalized.contains(" protect shield ")) {
                        chargeWindowUntil=observedAt+9000;
                        hideForCharge(9000);
                    }
                    if(state.opponent!=null && observedAt<chargeWindowUntil && normalized.contains(" used ")) {
                        String enemyMove=dex.recognizeOpponentMove(announcement,state.opponent);
                        String ownKey=state.ownActive==null?"":Dex.normalizeWords(state.ownActive).trim();
                        boolean ownAnnouncement=!ownKey.isEmpty() && normalized.contains(" "+ownKey+" used ");
                        if(enemyMove!=null && !ownAnnouncement) {
                            enemyMoves.add(enemyMove);
                            android.util.Log.i("BattleCompanion","Confirmed opponent charged move: "+enemyMove);
                            hideForCharge(1400);
                        }
                    }
                    state.update(seen,moves,enemyMoves,result.getText(),SystemClock.elapsedRealtime(),balls);
                    lastLatency=SystemClock.elapsedRealtime()-now;
                    render();
                } catch(Exception e){android.util.Log.w("BattleCompanion","Recognition failed",e);}
                finally{scan.recycle();if(frameId==activeFrameId)busy=false;}
            });
        } catch(Exception e){busy=false;android.util.Log.w("BattleCompanion","Frame failed",e);}
        finally{if(image!=null)image.close();}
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
        String best=state.recommendation(dex);
        boolean stay=best!=null && best.equals(state.ownActive);
        long now=SystemClock.elapsedRealtime();
        String observedKey=state.observedOpponentMoves.toString();
        if(!observedKey.equals(lastObservedKey)) {
            lastObservedKey=observedKey;
            if(!state.observedOpponentMoves.isEmpty()) {
                autoDetailsUntil=now+4500;
                main.postDelayed(this::render,4600);
            }
        }
        boolean idle=state.lastBattleAt==0 || now-state.lastBattleAt>8000;
        if(idle && !previousIdle){expanded=false;++collapseToken;}
        previousIdle=idle;
        boolean details=expanded || now<autoDetailsUntil;
        String key=String.valueOf(best)+"|"+stay+"|"+expanded+"|"+details+"|"+idle+"|"+state.opponent+"|"+state.roster+"|"+state.fainted+"|"+state.ownActive+"|"+state.ownChargedMoves+"|"+state.observedOpponentMoves;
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
        statsSize.width=dp(details?310:230);statsRow.setLayoutParams(statsSize);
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
        while(panel.getChildCount()>2)panel.removeViewAt(2);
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
            TextView estimate=label("~ effective power   ? predicted   ✓ seen",10,0xff94a3b8);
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
            c.append(hit.confirmed?"✓":"?").append(hit.move.name).append(" ~").append(Math.round(hit.effDamage));
        }
        if(c.length()==0)c.append('?');
        return side+"  F "+f+"\nC "+c;
    }
    String compactLine(String side,Dex.FastMatch fast,List<Dex.MoveThreat> charged) {
        String f=fast==null?"?":String.format(Locale.ROOT,"%.1f",fast.dpt);
        String c=charged.isEmpty()?"?":(charged.get(0).confirmed?"✓":"?")+Math.round(charged.get(0).effDamage);
        return side+" F"+f+"/t C"+c;
    }
    String moveDetails(Dex.FastMatch fast,List<Dex.MoveThreat> charged) {
        String f=fast==null?"Fast unknown":"Fast ?"+fast.move.name;
        if(charged.isEmpty())return f+" · Charged unknown";
        Dex.MoveThreat hit=charged.get(0);
        return f+" · Charged "+(hit.confirmed?"✓":"?")+hit.move.name;
    }
    public void onDestroy(){
        ended=true;main.removeCallbacks(checkSize);
        if(panel!=null && wm!=null)try{wm.removeView(panel);}catch(Exception ignored){}
        if(display!=null)display.release();if(reader!=null)reader.close();
        if(projection!=null)projection.stop();if(ocr!=null)ocr.close();
        if(worker!=null)worker.quitSafely();stopForeground(true);super.onDestroy();
    }
}
