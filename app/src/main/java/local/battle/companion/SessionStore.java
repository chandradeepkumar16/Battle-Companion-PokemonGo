package local.battle.companion;

import android.content.Context;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.*;
import org.json.*;
import java.util.*;
import static local.battle.companion.BattleEngine.*;

final class SessionStore extends SQLiteOpenHelper {
    static final class SessionRow {
        final String id; final long updated;
        SessionRow(String id,long updated){this.id=id;this.updated=updated;}
    }
    SessionStore(Context context){super(context,"battle_sessions.db",null,1);}
    public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE sessions(id TEXT PRIMARY KEY, updated INTEGER NOT NULL, events TEXT NOT NULL, finished INTEGER NOT NULL)");
    }
    public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){
        throw new IllegalStateException("Missing migration");
    }
    void save(String id,List<Event> events,boolean finished) {
        try {
            JSONArray array=new JSONArray();
            for(Event e:events) {
                JSONObject o=new JSONObject();
                o.put("id",e.id);o.put("kind",e.kind.name());o.put("side",e.side.name());
                o.put("pokemon",e.pokemon);o.put("move",e.move);o.put("ms",e.ms);
                o.put("amount",e.amount);o.put("energy",e.costOrGain);o.put("duration",e.duration);
                o.put("source",e.source.name());o.put("confidence",e.confidence);o.put("forced",e.forced);
                array.put(o);
            }
            ContentValues v=new ContentValues();v.put("id",id);v.put("updated",System.currentTimeMillis());
            v.put("events",array.toString());v.put("finished",finished?1:0);
            if(getWritableDatabase().insertWithOnConflict("sessions",null,v,SQLiteDatabase.CONFLICT_REPLACE)<0)
                throw new IllegalStateException("Unable to save session");
        } catch(JSONException e){throw new IllegalStateException(e);}
    }
    List<String> ids(boolean unfinished){
        List<String> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,updated FROM sessions WHERE finished=? ORDER BY updated DESC",new String[]{unfinished?"0":"1"})){
            while(c.moveToNext())out.add(c.getString(0));
        }
        return out;
    }
    List<SessionRow> completed(){
        List<SessionRow> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery(
            "SELECT id,updated FROM sessions WHERE finished=1 ORDER BY updated DESC",null)){
            while(c.moveToNext())out.add(new SessionRow(c.getString(0),c.getLong(1)));
        }
        return out;
    }
    List<Event> load(String id){
        List<Event> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT events FROM sessions WHERE id=?",new String[]{id})){
            if(!c.moveToFirst())return out;
            JSONArray a=new JSONArray(c.getString(0));
            for(int i=0;i<a.length();i++){
                JSONObject o=a.getJSONObject(i);
                out.add(new Event(o.getString("id"),Kind.valueOf(o.getString("kind")),Side.valueOf(o.getString("side")),
                    o.optString("pokemon",""),o.optString("move",""),o.getLong("ms"),o.getInt("amount"),
                    o.getInt("energy"),o.getInt("duration"),Source.valueOf(o.getString("source")),
                    o.getDouble("confidence"),o.getBoolean("forced")));
            }
        }catch(JSONException e){throw new IllegalStateException("Invalid session data",e);}
        return out;
    }
    void delete(String id){getWritableDatabase().delete("sessions","id=?",new String[]{id});}
    void deleteAll(){getWritableDatabase().delete("sessions",null,null);}
}
