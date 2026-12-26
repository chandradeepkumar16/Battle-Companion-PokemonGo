package local.battle.companion;

import java.util.HashMap;
import java.util.Map;
import java.util.List;

/** Conservative energy bounds inferred only from confirmed visible events. */
final class CombatInsights {
    static final class Energy {
        int min=0,max=100;
        boolean observed;
        long lastObservedAt;
        void charged(int cost,long now){
            if(cost<=0)return;
            min=Math.max(0,min-cost);
            max=Math.max(0,max-cost);
            observed=true;
            lastObservedAt=now;
        }
        void fast(int gain){
            if(gain<=0)return;
            min=Math.min(100,min+gain);
            max=Math.min(100,max+gain);
            observed=true;
        }
        String display(long now){
            if(!observed)return "unknown";
            if(now-lastObservedAt>2000)return "uncertain";
            return min+"–"+max;
        }
    }
    private final Map<String,Energy> energy=new HashMap<>();
    private final Map<String,Float> damage=new HashMap<>();
    static String matchup(String opponent,String move,String player){return opponent+"|"+move+"|"+player;}
    void observeDamage(String opponent,String move,String player,float fraction){
        if(fraction>=.08f && fraction<=1f)damage.put(matchup(opponent,move,player),fraction);
    }
    Float knownDamage(String opponent,String move,String player){return damage.get(matchup(opponent,move,player));}
    private String slot(boolean player,String pokemon){return (player?"P:":"O:")+pokemon;}
    Energy forPokemon(boolean player,String pokemon){
        return energy.computeIfAbsent(slot(player,pokemon),ignored->new Energy());
    }
    void reset(){energy.clear();}
    static String shieldAdvice(int shields,Float hp,List<Dex.MoveThreat> threats,int living,Float measuredDamage){
        if(shields==0)return "TAKE HIT · no shields left";
        float health=hp==null?.50f:Math.max(.01f,Math.min(1f,hp));
        if(measuredDamage!=null){
            float risk=measuredDamage/health;
            boolean shield=risk>=.8f || (living<=1 && risk>=.55f);
            return (shield?"USE SHIELD":"TAKE HIT")+" · last hit ~"+Math.round(measuredDamage*100)+"% HP";
        }
        if(threats==null || threats.isEmpty())
            return health<.35f?"USE SHIELD · low HP, move unknown":"TAKE HIT · move unknown";
        double strongest=0;
        boolean allResisted=true;
        for(Dex.MoveThreat threat:threats){
            strongest=Math.max(strongest,threat.effDamage);
            allResisted &= threat.mult<1.0;
        }
        float projected=Math.min(.9f,(float)strongest/250f);
        boolean shield=!allResisted &&
            (health<=projected*1.2f || (living<=1 && health<=projected*1.65f));
        return shield?"USE SHIELD · projected risk":"TAKE HIT · projected to survive";
    }
}
