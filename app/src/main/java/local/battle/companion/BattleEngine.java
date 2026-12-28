package local.battle.companion;

import java.util.*;

/** Deterministic event replay. Times are elapsed milliseconds within the session. */
final class BattleEngine {
    enum Side { PLAYER, OPPONENT }
    enum Source { MANUAL, SCREEN_OBSERVATION, DERIVED, USER_CORRECTION }
    enum Kind { START, ROSTER, FAST, CHARGED, SHIELD, SWITCH, FAINT, HP, ENERGY, END }
    enum Advice { SHIELD, SAVE, UNCERTAIN }
    static final class Rules {
        final int energyCap, shields, switchSeconds;
        Rules(int cap, int shields, int seconds) {
            if(cap<1 || shields<0 || seconds<1) throw new IllegalArgumentException();
            energyCap=cap; this.shields=shields; switchSeconds=seconds;
        }
    }
    // Configurable assumptions for the standard format. Confirm against current rules before use.
    static final Rules STANDARD=new Rules(100,2,45);
    static final class Event {
        final String id, pokemon, move;
        final Kind kind;
        final Side side;
        final Source source;
        final long ms;
        final int amount, costOrGain, duration;
        final double confidence;
        final boolean forced;
        Event(String id, Kind kind, Side side, String pokemon, String move, long ms,
              int amount, int costOrGain, int duration, Source source, double confidence, boolean forced) {
            this.id=id; this.kind=kind; this.side=side; this.pokemon=pokemon; this.move=move;
            this.ms=ms; this.amount=amount; this.costOrGain=costOrGain; this.duration=duration;
            this.source=source; this.confidence=confidence; this.forced=forced;
        }
        static Event manual(Kind kind, Side side, String pokemon, String move, long ms,
                            int amount, int energy, int duration, boolean forced) {
            return new Event(UUID.randomUUID().toString(),kind,side,pokemon,move,ms,
                    amount,energy,duration,Source.MANUAL,1,forced);
        }
    }
    static final class State {
        final Map<String,Integer> energy, hp;
        final Map<Side,String> active;
        final Map<Side,Integer> shields;
        final Map<Side,Long> switchUntil;
        final Set<String> fainted;
        final List<String> warnings;
        final boolean ended;
        final int turns;
        State(Map<String,Integer> energy, Map<String,Integer> hp, Map<Side,String> active,
              Map<Side,Integer> shields, Map<Side,Long> until, Set<String> fainted,
              List<String> warnings, boolean ended, int turns) {
            this.energy=Collections.unmodifiableMap(energy); this.hp=Collections.unmodifiableMap(hp);
            this.active=Collections.unmodifiableMap(active); this.shields=Collections.unmodifiableMap(shields);
            switchUntil=Collections.unmodifiableMap(until); this.fainted=Collections.unmodifiableSet(fainted);
            this.warnings=Collections.unmodifiableList(warnings); this.ended=ended; this.turns=turns;
        }
        int energy(Side side) { return energy.getOrDefault(slot(side,active.get(side)),0); }
        long remaining(Side side,long ms) { return Math.max(0,switchUntil.getOrDefault(side,0L)-ms); }
    }
    static String slot(Side side,String name) { return side+":"+String.valueOf(name); }
    static State replay(List<Event> events,Rules rules) {
        Map<String,Integer> energy=new HashMap<>(), hp=new HashMap<>();
        Map<Side,String> active=new EnumMap<>(Side.class);
        Map<Side,Integer> shields=new EnumMap<>(Side.class);
        Map<Side,Long> until=new EnumMap<>(Side.class);
        Set<String> fainted=new HashSet<>(), ids=new HashSet<>();
        List<String> warnings=new ArrayList<>();
        for(Side s:Side.values()) shields.put(s,rules.shields);
        boolean ended=false; int turns=0;
        for(Event e:events) {
            if(!ids.add(e.id) || ended) continue;
            String mon=e.pokemon==null || e.pokemon.isEmpty()?active.get(e.side):e.pokemon;
            String k=slot(e.side,mon);
            int current=energy.getOrDefault(k,0);
            switch(e.kind) {
                case START: if(mon!=null)active.put(e.side,mon); break;
                case ROSTER: break;
                case SWITCH:
                    if(fainted.contains(k)){warnings.add("Cannot switch to a fainted Pokémon");break;}
                    active.put(e.side,mon);
                    if(!e.forced)until.put(e.side,e.ms+rules.switchSeconds*1000L);
                    break;
                case FAST:
                    if(!fainted.contains(k)) {
                        energy.put(k,Math.min(rules.energyCap,current+Math.max(0,e.costOrGain)));
                        turns+=Math.max(1,e.duration);
                    }
                    break;
                case CHARGED:
                    if(current<e.costOrGain)warnings.add("Charged move exceeds estimated energy");
                    energy.put(k,Math.max(0,current-Math.max(0,e.costOrGain)));
                    break;
                case SHIELD: shields.put(e.side,Math.max(0,shields.get(e.side)-1));break;
                case FAINT: fainted.add(k);energy.put(k,0);hp.put(k,0);break;
                case HP: hp.put(k,Math.max(0,Math.min(100,e.amount)));break;
                case ENERGY: energy.put(k,Math.max(0,Math.min(rules.energyCap,e.amount)));break;
                case END: ended=true;break;
            }
        }
        return new State(energy,hp,active,shields,until,fainted,warnings,ended,turns);
    }
    static int fastMovesNeeded(int energy,int cost,int gain) {
        if(gain<=0) return -1;
        return (Math.max(0,cost-energy)+gain-1)/gain;
    }
    static Advice shield(int shields,Integer hpPercent,Double damagePercent,double confidence) {
        if(shields<=0)return Advice.SAVE;
        if(hpPercent==null || damagePercent==null || confidence<0.75)return Advice.UNCERTAIN;
        return damagePercent>=hpPercent?Advice.SHIELD:Advice.SAVE;
    }
}
