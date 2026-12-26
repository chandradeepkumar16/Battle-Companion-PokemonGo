package local.battle.companion;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;

/** Read-only history built from events observed during authorized screen capture. */
public class SessionActivity extends Activity {
    private SessionStore store;
    private LinearLayout root;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle state){super.onCreate(state);store=new SessionStore(this);showHistory();}
    private void page(){
        ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(0xff081221);
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18),dp(24),dp(18),dp(24));scroll.addView(root);setContentView(scroll);
    }
    private void label(String value,int size,int color){
        TextView text=new TextView(this);text.setText(value);text.setTextSize(size);text.setTextColor(color);
        text.setPadding(0,dp(7),0,dp(7));root.addView(text);
    }
    private void button(String value,Runnable action){
        Button button=new Button(this);button.setText(value);button.setAllCaps(false);
        button.setOnClickListener(view->action.run());root.addView(button);
    }
    private void showHistory(){
        page();label("Observed battles",24,0xff7dd3fc);
        label("Sessions are saved automatically while screen capture is active.",13,0xffcbd5e1);
        List<String> recent=store.ids(false);
        if(recent.isEmpty())label("No completed battles yet",14,0xff94a3b8);
        for(String id:recent)button("Open battle " + id.substring(0,8),()->showBattle(id));
        button("Delete history",()->new AlertDialog.Builder(this).setTitle("Delete all battles?")
            .setNegativeButton("Cancel",null).setPositiveButton("Delete",(dialog,which)->{
                store.deleteAll();showHistory();}).show());
        button("Back",this::finish);
    }
    private void showBattle(String id){
        page();List<BattleEngine.Event> events=store.load(id);
        label("Battle timeline",24,0xff7dd3fc);
        BattleEngine.State state=BattleEngine.replay(events,BattleEngine.STANDARD);
        label("Player " + state.active.getOrDefault(BattleEngine.Side.PLAYER,"unknown")
            + "  ·  Opponent " + state.active.getOrDefault(BattleEngine.Side.OPPONENT,"unknown"),14,0xffa7f3d0);
        label("Energy and fast move counts appear only when observed. Unknown values are omitted.",12,0xff94a3b8);
        for(BattleEngine.Event event:events){
            String description=(event.ms/1000)+"s  " + event.side + "  " + event.kind
                + "  " + event.pokemon + (event.move.isEmpty()?"":"  " + event.move);
            label(description,13,event.side==BattleEngine.Side.PLAYER?0xffa7f3d0:0xffd8b4fe);
        }
        button("Back to history",this::showHistory);
    }
    @Override protected void onDestroy(){store.close();super.onDestroy();}
}
