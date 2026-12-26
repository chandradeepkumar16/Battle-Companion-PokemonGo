package local.battle.companion;

import android.content.Context;
import java.io.*;
import java.util.*;

final class Dex {
    static final class Move {
        final String name;
        final String type;
        final int power;
        final int energy;
        final int turns;
        Move(String name, String type, int power, int energy, int turns) {
            this.name = name;
            this.type = type;
            this.power = power;
            this.energy = energy;
            this.turns = turns;
        }
    }

    static final class MoveThreat {
        final Move move;
        final double mult;
        final boolean stab;
        final double effDamage;
        final boolean confirmed;
        final double threatScore;
        MoveThreat(Move move, double mult, boolean stab, double effDamage, boolean confirmed, double threatScore) {
            this.move = move;
            this.mult = mult;
            this.stab = stab;
            this.effDamage = effDamage;
            this.confirmed = confirmed;
            this.threatScore = threatScore;
        }
    }

    static final class FastMatch {
        final Move move;
        final double mult;
        final boolean stab;
        final double effPower;
        final double dpt;
        final double ept;
        FastMatch(Move move, double mult, boolean stab, double effPower, double dpt, double ept) {
            this.move = move;
            this.mult = mult;
            this.stab = stab;
            this.effPower = effPower;
            this.dpt = dpt;
            this.ept = ept;
        }
    }

    final Map<String, String[]> species = new LinkedHashMap<>();
    final Map<String, Double> chart = new HashMap<>();
    final Map<String, Move> moves = new LinkedHashMap<>();
    final Map<String, Move> fastMoves = new LinkedHashMap<>();
    final Map<String, List<String>> speciesMoves = new HashMap<>();
    final Map<String, List<String>> speciesFastMoves = new HashMap<>();

    static String key(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    static String normalizeWords(String s) {
        return " " + s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim() + " ";
    }

    Dex(Context c) {
        try {
            for (String line : read(c, "species.txt")) {
                String[] p = line.split("\\|");
                if (p.length == 2) species.put(key(p[0]), new String[]{p[0], p[1]});
            }
            for (String line : read(c, "chart.txt")) {
                String[] p = line.split("\\|");
                if (p.length == 3) chart.put(p[0] + ":" + p[1], Double.parseDouble(p[2]));
            }
            for (String line : read(c, "moves.txt")) {
                String[] p = line.split("\\|");
                if (p.length == 4) {
                    moves.put(key(p[0]), new Move(p[0], p[1], Integer.parseInt(p[2]), Integer.parseInt(p[3]), 1));
                }
            }
            for (String line : read(c, "fast_moves.txt")) {
                String[] p = line.split("\\|");
                if (p.length == 5) {
                    fastMoves.put(key(p[0]), new Move(p[0], p[1], Integer.parseInt(p[2]), Integer.parseInt(p[3]),
                            Math.max(1, Integer.parseInt(p[4]))));
                }
            }
            for (String line : read(c, "species_moves.txt")) {
                String[] p = line.split("\\|");
                if (p.length == 2) {
                    List<String> list = new ArrayList<>();
                    for (String m : p[1].split(",")) if (!m.isEmpty()) list.add(m);
                    speciesMoves.put(key(p[0]), list);
                }
            }
            for (String line : read(c, "species_fast_moves.txt")) {
                String[] p = line.split("\\|");
                if (p.length == 2) {
                    List<String> list = new ArrayList<>();
                    for (String m : p[1].split(",")) if (!m.isEmpty()) list.add(m);
                    speciesFastMoves.put(key(p[0]), list);
                }
            }
        } catch (Exception error) {
            android.util.Log.e("BattleCompanion", "Dex load failed", error);
        }
    }

    private List<String> read(Context c, String name) throws IOException {
        List<String> l = new ArrayList<>();
        try (BufferedReader b = new BufferedReader(new InputStreamReader(c.getAssets().open(name), "UTF-8"))) {
            String s;
            while ((s = b.readLine()) != null) l.add(s);
        }
        return l;
    }

    String[] get(String name) {
        return name == null ? null : species.get(key(name));
    }

    String typesOf(String name) {
        String[] s = get(name);
        return s == null ? "" : s[1];
    }

    String formatTypes(String name) {
        String t = typesOf(name);
        if (t.isEmpty()) return "?";
        StringBuilder sb = new StringBuilder();
        for (String part : t.split(",")) {
            if (sb.length() > 0) sb.append("/");
            if (!part.isEmpty()) {
                sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            }
        }
        return sb.toString();
    }

    /** Multiplies attack type effectiveness against ALL types of defender (dual-type safe). */
    double effect(String attackType, String defenderTypes) {
        double n = 1.0;
        for (String d : defenderTypes.split(",")) {
            if (!d.isEmpty()) n *= chart.getOrDefault(attackType + ":" + d, 1.0);
        }
        return n;
    }

    private boolean hasType(String typesCsv, String target) {
        for (String t : typesCsv.split(",")) {
            if (t.equals(target)) return true;
        }
        return false;
    }

    /** Best likely fast move matchup for `attacker` hitting `defender`'s FULL dual typing. */
    FastMatch bestFastMove(String attacker, String defender) {
        String[] a = get(attacker), b = get(defender);
        if (a == null || b == null) return null;
        List<String> pool = speciesFastMoves.get(key(attacker));
        if (pool == null || pool.isEmpty()) return null;

        FastMatch best = null;
        double bestScore = -1;
        for (String mName : pool) {
            Move m = fastMoves.get(key(mName));
            if (m == null) continue;
            double mult = effect(m.type, b[1]);
            boolean stab = hasType(a[1], m.type);
            double effPower = m.power * mult * (stab ? 1.2 : 1.0);
            double dpt = effPower / m.turns;
            double ept = (double) m.energy / m.turns;
            double combo = dpt * 1.15 + ept * 0.45;
            if (combo > bestScore) {
                bestScore = combo;
                best = new FastMatch(m, mult, stab, effPower, dpt, ept);
            }
        }
        return best;
    }

    /**
     * Evaluates the player's own detected charged moves against the opponent's FULL dual typing.
     */
    List<MoveThreat> evaluateOwnMoves(String own, String enemy, Set<String> ownChargedMoves) {
        String[] a = get(own), b = get(enemy);
        if (a == null || b == null || ownChargedMoves == null || ownChargedMoves.isEmpty()) {
            return Collections.emptyList();
        }
        List<MoveThreat> list = new ArrayList<>();
        for (String mName : ownChargedMoves) {
            Move m = moves.get(key(mName));
            if (m == null) continue;
            double mult = effect(m.type, b[1]);
            boolean stab = hasType(a[1], m.type);
            double effDmg = m.power * mult * (stab ? 1.2 : 1.0);
            double dpe = m.energy > 0 ? effDmg / m.energy : 0;
            list.add(new MoveThreat(m, mult, stab, effDmg, true, dpe));
        }
        list.sort((x, y) -> Double.compare(y.effDamage, x.effDamage));
        return list;
    }

    /**
     * Predicts opponent charged moves against `own`'s FULL dual typing.
     * Any actually observed/confirmed opponent charged moves are always pinned first.
     */
    List<MoveThreat> predictOpponentMoves(String enemy, String own, Set<String> observedMoves, int limit) {
        String[] enemyEntry = get(enemy);
        if (enemyEntry == null) return Collections.emptyList();
        String ownTypes = own == null ? "" : typesOf(own);

        List<MoveThreat> confirmedList = new ArrayList<>();
        Set<String> confirmedKeys = new HashSet<>();
        if (observedMoves != null) {
            for (String mName : observedMoves) {
                Move m = moves.get(key(mName));
                if (m == null) continue;
                confirmedKeys.add(key(mName));
                double mult = ownTypes.isEmpty() ? 1.0 : effect(m.type, ownTypes);
                boolean stab = hasType(enemyEntry[1], m.type);
                double effDmg = m.power * mult * (stab ? 1.2 : 1.0);
                double dpe = m.energy > 0 ? effDmg / m.energy : 0;
                confirmedList.add(new MoveThreat(m, mult, stab, effDmg, true, dpe + 10.0));
            }
        }
        confirmedList.sort((x, y) -> Double.compare(y.effDamage, x.effDamage));

        List<MoveThreat> predicted = new ArrayList<>();
        List<String> pool = speciesMoves.get(key(enemy));
        if (pool != null) {
            for (String mName : pool) {
                if (confirmedKeys.contains(key(mName))) continue;
                Move m = moves.get(key(mName));
                if (m == null) continue;
                double mult = ownTypes.isEmpty() ? 1.0 : effect(m.type, ownTypes);
                boolean stab = hasType(enemyEntry[1], m.type);
                double effDmg = m.power * mult * (stab ? 1.2 : 1.0);
                double dpe = m.energy > 0 ? effDmg / m.energy : 0;
                double threatScore = mult * (stab ? 1.2 : 1.0) * (0.55 + Math.min(2.2, dpe) * 0.35);
                predicted.add(new MoveThreat(m, mult, stab, effDmg, false, threatScore));
            }
            predicted.sort((x, y) -> Double.compare(y.threatScore, x.threatScore));
        }

        List<MoveThreat> combined = new ArrayList<>(confirmedList);
        combined.addAll(predicted);
        if (combined.size() > limit) return new ArrayList<>(combined.subList(0, limit));
        return combined;
    }

    /**
     * Combined tactical matchup score across:
     * 1. Complete dual-type offense & defense (all types of both Pokémon)
     * 2. Fast move DPT differential
     * 3. Charged move damage (uses detected own moves & observed enemy moves when available)
     */
    double score(String own, String enemy, Set<String> ownChargedMoves, Set<String> observedEnemyMoves) {
        String[] a = get(own), b = get(enemy);
        if (a == null || b == null) return -100;

        // 1. Dual-type baseline
        double typeOff = 0, typeDef = 0;
        for (String t : a[1].split(",")) typeOff = Math.max(typeOff, effect(t, b[1]) * 1.2);
        for (String t : b[1].split(",")) typeDef = Math.max(typeDef, effect(t, a[1]) * 1.2);

        // 2. Fast move DPT comparison
        FastMatch ownFast = bestFastMove(own, enemy);
        FastMatch foeFast = bestFastMove(enemy, own);
        double fastEdge = 0;
        if (ownFast != null && foeFast != null) {
            fastEdge = Math.max(-1.2, Math.min(1.2, (ownFast.dpt - foeFast.dpt) * 0.28));
        }

        // 3. Charged move offense vs defense
        double chargedOff = typeOff;
        List<MoveThreat> myMoves = evaluateOwnMoves(own, enemy, ownChargedMoves);
        if (!myMoves.isEmpty()) {
            MoveThreat bestMy = myMoves.get(0);
            chargedOff = Math.max(typeOff * 0.7, bestMy.mult * (bestMy.stab ? 1.2 : 1.0));
        }

        double chargedDef = typeDef;
        List<MoveThreat> enemyThreats = predictOpponentMoves(enemy, own, observedEnemyMoves, 2);
        if (!enemyThreats.isEmpty()) {
            MoveThreat topEnemy = enemyThreats.get(0);
            double threatFactor = topEnemy.mult * (topEnemy.stab ? 1.2 : 1.0);
            // Weight observed actual moves slightly higher than predictions
            chargedDef = Math.max(typeDef * 0.75, threatFactor * (topEnemy.confirmed ? 1.05 : 0.92));
        }

        return (chargedOff - chargedDef) * 0.85 + fastEdge * 0.65;
    }

    /** Recognizes a Pokémon species name (supports 3-char names + 1-edit fuzzy fallback for OCR typos). */
    private Map<String,String> nameIndex;
    private void indexNames() {
        if(nameIndex!=null)return;
        Map<String,String> index=new HashMap<>();
        for(String[] entry:species.values())index.put(normalizeWords(entry[0]).trim(),entry[0]);
        index.put("rainer","Vaporeon");
        index.put("sparky","Jolteon");
        index.put("pyro","Flareon");
        index.put("sakura","Espeon");
        index.put("tamao","Umbreon");
        index.put("linnea","Leafeon");
        index.put("rea","Glaceon");
        index.put("kira","Sylveon");
        nameIndex=index;
    }

    String recognize(String text, Set<String> excluded) {
        indexNames();
        String[] words=normalizeWords(text).trim().split(" +");
        String best=null;
        for(int size=Math.min(4,words.length);size>=1;size--) {
            for(int i=0;i+size<=words.length;i++) {
                String phrase=String.join(" ",Arrays.copyOfRange(words,i,i+size));
                String hit=nameIndex.get(phrase);
                if(hit!=null && !excluded.contains(key(hit)) && (best==null || hit.length()>best.length()))best=hit;
            }
        }
        if(best!=null)return best;
        for(String word:words) {
            if(word.length()<5 || word.length()>18)continue;
            String match=null;
            for(String[] entry:species.values()) {
                String target=key(entry[0]);
                if(Math.abs(target.length()-word.length())>1 || excluded.contains(target))continue;
                if(editDistanceAtMost1(word,target)) {
                    if(match!=null && !match.equals(entry[0])){match=null;break;}
                    match=entry[0];
                }
            }
            if(match!=null) {
                if(best!=null && !best.equals(match))return null;
                best=match;
            }
        }
        return best;
    }

    private static boolean editDistanceAtMost1(String a, String b) {
        int la = a.length(), lb = b.length();
        if (Math.abs(la - lb) > 1) return false;
        int i = 0, j = 0, edits = 0;
        while (i < la && j < lb) {
            if (a.charAt(i) == b.charAt(j)) {
                i++;
                j++;
            } else {
                if (++edits > 1) return false;
                if (la > lb) i++;
                else if (lb > la) j++;
                else { i++; j++; }
            }
        }
        if (i < la || j < lb) edits++;
        return edits <= 1;
    }

    /** Recognizes a charged move name from OCR text on the player's move buttons. */
    String recognizeMove(String text) {
        String normalized = normalizeWords(text);
        String best = null;
        int length = 0;
        for (Move m : moves.values()) {
            String n = m.name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
            if (n.length() >= 4 && n.length() > length && normalized.contains(" " + n + " ")) {
                best = m.name;
                length = n.length();
            }
        }
        return best;
    }

    /**
     * Recognizes a charged move actually used by the opponent on screen.
     * Prioritizes the opponent's known learnable move pool to prevent false positives.
     */
    String recognizeOpponentMove(String text, String opponent) {
        if (opponent == null || text == null) return null;
        String normalized = normalizeWords(text);
        List<String> pool = speciesMoves.get(key(opponent));
        if (pool != null && !pool.isEmpty()) {
            String best = null;
            int length = 0;
            for (String mName : pool) {
                String n = mName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
                if (n.length() >= 4 && n.length() > length && normalized.contains(" " + n + " ")) {
                    best = mName;
                    length = n.length();
                }
            }
            if (best != null) return best;
        }
        // Fallback: longer exact move names only
        String best = null;
        int length = 0;
        for (Move m : moves.values()) {
            String n = m.name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
            if (n.length() >= 6 && n.length() > length && normalized.contains(" " + n + " ")) {
                best = m.name;
                length = n.length();
            }
        }
        return best;
    }
}
