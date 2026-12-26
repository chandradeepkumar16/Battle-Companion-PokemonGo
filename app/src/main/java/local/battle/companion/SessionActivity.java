package local.battle.companion;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Local, read-only history of events observed during screen capture. */
public class SessionActivity extends Activity {
    private static final int BG=0xff050b16,CARD=0xff101d30,CYAN=0xff64d8f4;
    private static final int MUTED=0xff99abc2,WHITE=0xfff5f8ff,GREEN=0xff76e5b8;
    private SessionStore store;
    private LinearLayout list;
    private boolean viewingBattle;
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle state){super.onCreate(state);store=new SessionStore(this);showHistory();}
    private GradientDrawable shape(int fill,int stroke,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(radius));
        if(stroke!=0)d.setStroke(dp(1),stroke);return d;
    }
    private TextView text(String value,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(null,Typeface.BOLD);return t;
    }
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(1);return l;}
    private void pad(View v,int horizontal,int vertical){v.setPadding(dp(horizontal),dp(vertical),dp(horizontal),dp(vertical));}
    private LinearLayout.LayoutParams full(int top){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(top);return p;
    }
    private void screen(String title,String subtitle,Runnable back){
        LinearLayout root=column();root.setBackgroundColor(BG);setContentView(root);
        LinearLayout header=column();header.setPadding(dp(18),dp(34),dp(18),dp(15));
        header.setBackgroundColor(0xff091525);
        LinearLayout titleRow=new LinearLayout(this);titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView backButton=text("‹",32,CYAN,true);backButton.setGravity(Gravity.CENTER);
        backButton.setBackground(shape(0xff142b40,0xff2c6380,11));
        titleRow.addView(backButton,new LinearLayout.LayoutParams(dp(44),dp(44)));
        backButton.setOnClickListener(v->back.run());
        TextView heading=text(title,22,WHITE,true);heading.setPadding(dp(12),0,0,0);
        titleRow.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        header.addView(titleRow);
        TextView sub=text(subtitle,12,MUTED,false);header.addView(sub,full(8));
        root.addView(header,new LinearLayout.LayoutParams(-1,-2));
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        list=column();list.setPadding(dp(16),dp(14),dp(16),dp(80));scroll.addView(list);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
    }
    private TextView badge(String value,int color){
        TextView t=text(value,11,color,true);t.setGravity(Gravity.CENTER);
        t.setBackground(shape(0xff172b3e,0,9));pad(t,8,6);return t;
    }
    private String name(String n){return n==null||n.isEmpty()?"Unidentified":n;}
    private TextView portrait(String species,boolean player){
        String value=name(species);
        TextView icon=text(value.substring(0,Math.min(2,value.length())).toUpperCase(Locale.ROOT),14,
            player?0xff092635:0xff392046,true);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(shape(player?0xff71d9ec:0xffe6a9ed,0,15));
        return icon;
    }
    private void showHistory(){
        viewingBattle=false;
        screen("Battle history","Observed on this device · results shown when seen",this::finish);
        List<SessionStore.SessionRow> sessions=store.completed();
        LinearLayout countRow=new LinearLayout(this);countRow.setGravity(Gravity.CENTER_VERTICAL);
        countRow.addView(badge(sessions.size()+" RECORDED",CYAN));
        list.addView(countRow,full(0));
        if(sessions.isEmpty()){
            LinearLayout empty=column();empty.setGravity(Gravity.CENTER);pad(empty,18,28);
            empty.setBackground(shape(CARD,0xff27425a,18));
            TextView mark=text("◉",38,CYAN,true);mark.setGravity(Gravity.CENTER);empty.addView(mark);
            TextView heading=text("No battles recorded yet",18,WHITE,true);heading.setGravity(Gravity.CENTER);
            empty.addView(heading,full(8));
            TextView detail=text("Launch the HUD before choosing a team. Observed battles appear here.",13,MUTED,false);
            detail.setGravity(Gravity.CENTER);empty.addView(detail,full(8));
            list.addView(empty,full(18));
        }
        for(SessionStore.SessionRow row:sessions)addBattleCard(row);
        TextView clear=text("Delete all history",13,0xfff0adba,true);
        clear.setGravity(Gravity.CENTER);
        clear.setBackground(shape(0xff201b2b,0xff5b354b,12));
        clear.setContentDescription("Delete all battle history");
        clear.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Delete all battles?")
            .setNegativeButton("Cancel",null).setPositiveButton("Delete",(dialog,which)->{
                store.deleteAll();showHistory();}).show());
        LinearLayout.LayoutParams clearLayout=new LinearLayout.LayoutParams(-1,dp(52));
        clearLayout.topMargin=dp(20);clearLayout.bottomMargin=dp(20);
        list.addView(clear,clearLayout);
    }
    private void addBattleCard(SessionStore.SessionRow row){
        List<BattleEngine.Event> events=store.load(row.id);
        BattleEngine.State state=BattleEngine.replay(events,BattleEngine.STANDARD);
        String player=name(state.active.get(BattleEngine.Side.PLAYER));
        String foe=name(state.active.get(BattleEngine.Side.OPPONENT));
        long duration=events.isEmpty()?0:events.get(events.size()-1).ms/1000;
        LinearLayout card=column();pad(card,14,14);card.setBackground(shape(CARD,0xff294660,17));
        LinearLayout meta=new LinearLayout(this);meta.setGravity(Gravity.CENTER_VERTICAL);
        String date=DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(new Date(row.updated));
        meta.addView(text(date,12,MUTED,false),new LinearLayout.LayoutParams(0,-2,1));
        String result="RESULT UNKNOWN";
        for(BattleEngine.Event event:events)if(event.kind==BattleEngine.Kind.END &&
            ("Victory".equals(event.move)||"Defeat".equals(event.move)))result=event.move.toUpperCase(Locale.ROOT);
        meta.addView(badge(result,GREEN));card.addView(meta);
        LinearLayout matchup=new LinearLayout(this);matchup.setGravity(Gravity.CENTER_VERTICAL);
        matchup.addView(portrait(player,true),new LinearLayout.LayoutParams(dp(42),dp(42)));
        LinearLayout names=column();names.setPadding(dp(10),0,dp(8),0);
        names.addView(text(player,15,WHITE,true));
        names.addView(text("vs  "+foe,13,0xffd9b7ed,false));
        matchup.addView(names,new LinearLayout.LayoutParams(0,-2,1));
        matchup.addView(portrait(foe,false),new LinearLayout.LayoutParams(dp(42),dp(42)));
        card.addView(matchup,full(14));
        card.addView(text(events.size()+" observed events  ·  "+duration+"s",12,MUTED,false),full(10));
        card.setOnClickListener(v->showBattle(row.id));
        list.addView(card,full(12));
    }
    private void showBattle(String id){
        viewingBattle=true;
        List<BattleEngine.Event> events=store.load(id);
        BattleEngine.State state=BattleEngine.replay(events,BattleEngine.STANDARD);
        screen("Battle timeline",name(state.active.get(BattleEngine.Side.PLAYER))+"  vs  "+
            name(state.active.get(BattleEngine.Side.OPPONENT)),this::showHistory);
        list.addView(badge(events.size()+" OBSERVED EVENTS",CYAN));
        TextView note=text("Event replay · inferred events are marked",12,MUTED,false);
        list.addView(note,full(12));
        SeekBar seek=new SeekBar(this);seek.setMax(events.size());seek.setProgress(events.size());
        list.addView(seek,full(12));
        TextView position=text("",14,CYAN,true);list.addView(position,full(6));
        LinearLayout timeline=column();list.addView(timeline,full(12));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int progress,boolean user){
                timeline.removeAllViews();
                BattleEngine.State at=BattleEngine.replay(events.subList(0,progress),BattleEngine.STANDARD);
                position.setText("Step "+progress+" / "+events.size()+" · You: "+
                    name(at.active.get(BattleEngine.Side.PLAYER))+" · Foe: "+
                    name(at.active.get(BattleEngine.Side.OPPONENT)));
                if(progress==0){timeline.addView(text("Move the slider to replay observed events.",14,MUTED,false));return;}
                int first=Math.max(0,progress-5);
                for(int i=first;i<progress;i++)addTimelineEvent(timeline,events.get(i));
            }
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });
        seek.setProgress(events.size()==0?0:events.size()-1);
        seek.setProgress(events.size());
        if(events.isEmpty())timeline.addView(text("No events were recognized in this battle.",14,MUTED,false));
    }
    private void addTimelineEvent(LinearLayout timeline,BattleEngine.Event event){
            boolean player=event.side==BattleEngine.Side.PLAYER;
            LinearLayout card=column();pad(card,13,12);
            card.setBackground(shape(CARD,player?0xff265e68:0xff59416a,14));
            LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
            String title=event.kind.toString().replace('_',' ');
            row.addView(text(title,13,player?GREEN:0xffe6a9ed,true),new LinearLayout.LayoutParams(0,-2,1));
            row.addView(text((event.ms/1000)+"s",12,MUTED,false));card.addView(row);
            String detail=event.kind==BattleEngine.Kind.END?
                (event.move==null||event.move.isEmpty()?"Result not seen":event.move):
                name(event.pokemon)+(event.move==null||event.move.isEmpty()?"":"  ·  "+event.move);
            card.addView(text(detail,15,WHITE,true),full(5));
            card.addView(text(event.source==BattleEngine.Source.SCREEN_OBSERVATION?
                "Seen on screen":"Inferred from battle state",11,MUTED,false),full(4));
            timeline.addView(card,full(10));
    }
    @Override public void onBackPressed(){if(viewingBattle)showHistory();else finish();}
    @Override protected void onDestroy(){store.close();super.onDestroy();}
}
