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
        void fastRange(int low,int high,long now){
            min=Math.min(100,min+Math.max(0,low));
            max=Math.min(100,max+Math.max(0,high));
            observed=true;lastObservedAt=now;
        }
        String display(long now){
            if(!observed)return "unknown";
            return "~"+min+"–"+max;
        }
    }
    private final Map<String,Energy> energy=new HashMap<>();
    private final Map<String,Float> damage=new HashMap<>();
    private final Map<String,Integer> damageSamples=new HashMap<>();
    static String matchup(String opponent,String move,String player){return opponent+"|"+move+"|"+player;}
    void observeDamage(String opponent,String move,String player,float fraction){
        if(fraction<.04f || fraction>1f)return;
        String key=matchup(opponent,move,player);
        int n=damageSamples.getOrDefault(key,0);
        float previous=damage.getOrDefault(key,fraction);
        damage.put(key,(previous*Math.min(n,4)+fraction)/(Math.min(n,4)+1));
        damageSamples.put(key,n+1);
    }
    Float knownDamage(String opponent,String move,String player){return damage.get(matchup(opponent,move,player));}
    private String slot(boolean player,String pokemon){return (player?"P:":"O:")+pokemon;}
    Energy forPokemon(boolean player,String pokemon){
        return energy.computeIfAbsent(slot(player,pokemon),ignored->new Energy());
    }
    void startAtZero(boolean player,String pokemon,long now){
        if(pokemon==null)return;
        Energy e=forPokemon(player,pokemon);
        e.min=e.max=0;e.observed=true;e.lastObservedAt=now;
    }
    void reset(){energy.clear();damage.clear();damageSamples.clear();}
    static String shieldAdvice(int shields,Float hp,List<Dex.MoveThreat> threats,int living,Float measuredDamage){
        if(shields==0)return "TAKE HIT · no shields left";
        if(hp==null)return "USE SHIELD · HP unreadable";
        float health=Math.max(.01f,Math.min(1f,hp));
        if(measuredDamage!=null){
            float remaining=health-measuredDamage;
            boolean shield=remaining<.30f;
            return (shield?"USE SHIELD":"TAKE HIT")+" · observed, leaves ~"+
                Math.max(0,Math.round(remaining*100))+"% HP";
        }
        if(threats==null || threats.isEmpty())
            return health<.30f?"USE SHIELD · move unknown":"TAKE HIT · move unknown";
        double strongest=0;
        for(Dex.MoveThreat threat:threats){
            strongest=Math.max(strongest,threat.effDamage);
        }
        // Effective power is not HP damage. Until a hit is observed, only use it
        // to distinguish resisted moves from a plausible knockout threat.
        float projected=Math.min(.9f,(float)strongest/250f);
        boolean shield=health-projected<.30f;
        return (shield?"USE SHIELD · may fall below 30%":"TAKE HIT · likely above 30%")+
            " (estimate)";
    }
}
