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
        final String normalized;
        Move(String name, String type, int power, int energy, int turns) {
            this.name = name;
            this.type = type;
            this.power = power;
            this.energy = energy;
            this.turns = turns;
            this.normalized = normalizeWords(name).trim();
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
    final Map<String, Integer> dexIds = new HashMap<>();
    final Map<String, Double> chart = new HashMap<>();
    final Map<String, Move> moves = new LinkedHashMap<>();
    final Map<String, Move> fastMoves = new LinkedHashMap<>();
    final Map<String, List<String>> speciesMoves = new HashMap<>();
    final Map<String, List<String>> speciesFastMoves = new HashMap<>();
    private final Map<String, String> nameIndex = new HashMap<>();
    private final Map<Integer, List<String[]>> speciesByLength = new HashMap<>();
    private final Map<String, String> speciesKeyByName = new HashMap<>();
    private final List<Move> movesByLenDesc = new ArrayList<>();

    static String key(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    static String normalizeWords(String s) {
        if (s == null || s.isEmpty()) return " ";
        StringBuilder sb = new StringBuilder(s.length() + 2);
        sb.append(' ');
        boolean prevSpace = true;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= 'A' && ch <= 'Z') ch = (char) (ch + 32);
            if ((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9')) {
                sb.append(ch);
                prevSpace = false;
            } else if (!prevSpace) {
                sb.append(' ');
                prevSpace = true;
            }
        }
        if (!prevSpace) sb.append(' ');
        return sb.toString();
    }

    Dex(Context c) {
        try {
            load(
                read(c, "species.txt"),
                read(c, "chart.txt"),
                read(c, "moves.txt"),
                read(c, "fast_moves.txt"),
                read(c, "species_moves.txt"),
                read(c, "species_fast_moves.txt")
            );
        } catch (Exception error) {
            android.util.Log.e("BattleCompanion", "Dex load failed", error);
        }
    }

    /** Package-private loader for JVM unit tests without Android Context. */
    Dex(File assetsDir) throws IOException {
        load(
            readFile(new File(assetsDir, "species.txt")),
            readFile(new File(assetsDir, "chart.txt")),
            readFile(new File(assetsDir, "moves.txt")),
            readFile(new File(assetsDir, "fast_moves.txt")),
            readFile(new File(assetsDir, "species_moves.txt")),
            readFile(new File(assetsDir, "species_fast_moves.txt"))
        );
    }

    private void load(List<String> speciesLines, List<String> chartLines, List<String> moveLines,
                      List<String> fastMoveLines, List<String> speciesMoveLines,
                      List<String> speciesFastMoveLines) {
        int nextDexId = 1;
        for (String line : speciesLines) {
            String[] p = line.split("\\|");
            if (p.length == 2) {
                String k = key(p[0]);
                species.put(k, new String[]{p[0], p[1]});
                speciesKeyByName.put(p[0], k);
                dexIds.put(k, nextDexId);
            }
            if (!line.trim().isEmpty()) nextDexId++;
        }
        for (String line : chartLines) {
            String[] p = line.split("\\|");
            if (p.length == 3) chart.put(p[0] + ":" + p[1], Double.parseDouble(p[2]));
        }
        for (String line : moveLines) {
            String[] p = line.split("\\|");
            if (p.length == 4) {
                String k = key(p[0]);
                // Keep the first (standard) definition if duplicates exist.
                moves.putIfAbsent(k, new Move(p[0], p[1], Integer.parseInt(p[2]), Integer.parseInt(p[3]), 1));
            }
        }
        for (String line : fastMoveLines) {
            String[] p = line.split("\\|");
            if (p.length == 5) {
                String k = key(p[0]);
                // Keep the standard definition (avoid 0-damage form duplicates overwriting real moves).
                fastMoves.putIfAbsent(k, new Move(p[0], p[1], Integer.parseInt(p[2]), Integer.parseInt(p[3]),
                        Math.max(1, Integer.parseInt(p[4]))));
            }
        }
        for (String line : speciesMoveLines) {
            String[] p = line.split("\\|");
            if (p.length == 2) {
                List<String> list = new ArrayList<>();
                for (String m : p[1].split(",")) if (!m.isEmpty()) list.add(m);
                speciesMoves.put(key(p[0]), list);
            }
        }
        for (String line : speciesFastMoveLines) {
            String[] p = line.split("\\|");
            if (p.length == 2) {
                List<String> list = new ArrayList<>();
                for (String m : p[1].split(",")) if (!m.isEmpty()) list.add(m);
                speciesFastMoves.put(key(p[0]), list);
            }
        }
        buildIndexes();
    }

    private void buildIndexes() {
        nameIndex.clear();
        speciesByLength.clear();
        for (String[] entry : species.values()) {
            String norm = normalizeWords(entry[0]).trim();
            nameIndex.put(norm, entry[0]);
            String k = speciesKeyByName.get(entry[0]);
            speciesByLength.computeIfAbsent(k.length(), ignored -> new ArrayList<>()).add(new String[]{k, entry[0]});
        }
        nameIndex.put("rainer", "Vaporeon");
        nameIndex.put("sparky", "Jolteon");
        nameIndex.put("pyro", "Flareon");
        nameIndex.put("sakura", "Espeon");
        nameIndex.put("tamao", "Umbreon");
        nameIndex.put("linnea", "Leafeon");
        nameIndex.put("rea", "Glaceon");
        nameIndex.put("kira", "Sylveon");

        movesByLenDesc.clear();
        movesByLenDesc.addAll(moves.values());
        movesByLenDesc.sort((a, b) -> Integer.compare(b.normalized.length(), a.normalized.length()));
    }

    private List<String> read(Context c, String name) throws IOException {
        List<String> l = new ArrayList<>();
        try (BufferedReader b = new BufferedReader(new InputStreamReader(c.getAssets().open(name), "UTF-8"))) {
            String s;
            while ((s = b.readLine()) != null) l.add(s);
        }
        return l;
    }

    private List<String> readFile(File file) throws IOException {
        List<String> l = new ArrayList<>();
        try (BufferedReader b = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"))) {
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

    int dexIdOf(String name) {
        if (name == null) return -1;
        Integer id = dexIds.get(key(name));
        return id == null ? -1 : id;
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

    static String formatMult(double mult) {
        if (mult >= 2.0) return String.format(Locale.ROOT, "×%.2f SE", mult);
        if (mult >= 1.3) return String.format(Locale.ROOT, "×%.1f SE", mult);
        if (mult <= 0.45) return String.format(Locale.ROOT, "×%.2f resist", mult);
        if (mult <= 0.75) return String.format(Locale.ROOT, "×%.2f resist", mult);
        return "neutral";
    }

    /** Multiplies attack type effectiveness against ALL types of defender (dual-type safe). */
    double effect(String attackType, String defenderTypes) {
        double n = 1.0;
        for (String d : defenderTypes.split(",")) {
            if (!d.isEmpty()) n *= chart.getOrDefault(attackType + ":" + d, 1.0);
        }
        return n;
    }

    /** Best defensive description of `candidate` vs `opponent`'s top attacks. */
    String matchupTag(String candidate, String opponent) {
        String[] a = get(candidate), b = get(opponent);
        if (a == null || b == null) return "";
        FastMatch foeFast = bestFastMove(opponent, candidate);
        if (foeFast != null) {
            if (foeFast.mult >= 2.0) return "4× weak " + foeFast.move.type;
            if (foeFast.mult >= 1.3) return "weak " + foeFast.move.type;
            if (foeFast.mult <= 0.45) return "2× resist " + foeFast.move.type;
            if (foeFast.mult <= 0.75) return "resist " + foeFast.move.type;
        }
        // Check opponent's top charged threat too (e.g., Avalanche vs Jellicent).
        List<MoveThreat> threats = predictOpponentMoves(opponent, candidate, Collections.emptySet(), 1);
        if (!threats.isEmpty()) {
            MoveThreat top = threats.get(0);
            if (top.mult >= 2.0) return "4× weak " + top.move.type;
            if (top.mult <= 0.45) return "2× resist " + top.move.type;
            if (top.mult <= 0.75) return "resist " + top.move.type;
        }
        FastMatch ownFast = bestFastMove(candidate, opponent);
        if (ownFast != null && ownFast.mult >= 1.3) return "hits " + ownFast.move.type + " SE";
        return formatTypes(candidate);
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

        double typeOff = 0, typeDef = 0;
        for (String t : a[1].split(",")) typeOff = Math.max(typeOff, effect(t, b[1]) * 1.2);
        for (String t : b[1].split(",")) typeDef = Math.max(typeDef, effect(t, a[1]) * 1.2);

        FastMatch ownFast = bestFastMove(own, enemy);
        FastMatch foeFast = bestFastMove(enemy, own);
        double fastEdge = 0;
        if (ownFast != null && foeFast != null) {
            fastEdge = Math.max(-1.2, Math.min(1.2, (ownFast.dpt - foeFast.dpt) * 0.28));
        }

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
            chargedDef = Math.max(typeDef * 0.75, threatFactor * (topEnemy.confirmed ? 1.05 : 0.92));
        }

        return (chargedOff - chargedDef) * 0.85 + fastEdge * 0.65;
    }

    /** Ultra-fast O(1) species name lookup with length-bucketed 1-edit fuzzy fallback. */
    String recognize(String text, Set<String> excluded) {
        if (text == null || text.isEmpty()) return null;
        String trimmed = normalizeWords(text).trim();
        if (trimmed.isEmpty()) return null;
        String direct = nameIndex.get(trimmed);
        if (direct != null && (excluded.isEmpty() || !excluded.contains(key(direct)))) return direct;

        String[] words = trimmed.split(" ");
        String best = null;
        for (int size = Math.min(4, words.length); size >= 1; size--) {
            for (int i = 0; i + size <= words.length; i++) {
                String phrase;
                if (size == 1) phrase = words[i];
                else {
                    StringBuilder sb = new StringBuilder();
                    for (int j = i; j < i + size; j++) {
                        if (j > i) sb.append(' ');
                        sb.append(words[j]);
                    }
                    phrase = sb.toString();
                }
                String hit = nameIndex.get(phrase);
                if (hit != null && (excluded.isEmpty() || !excluded.contains(key(hit)))
                    && (best == null || hit.length() > best.length())) {
                    best = hit;
                }
            }
        }
        if (best != null) return best;

        // Length-bucketed fuzzy fallback (checks only len-1..len+1 buckets instead of all 1024 species)
        for (String word : words) {
            int wl = word.length();
            if (wl < 5 || wl > 18) continue;
            String match = null;
            boolean ambiguous = false;
            for (int len = wl - 1; len <= wl + 1 && !ambiguous; len++) {
                List<String[]> bucket = speciesByLength.get(len);
                if (bucket == null) continue;
                for (String[] pair : bucket) {
                    if (!excluded.isEmpty() && excluded.contains(pair[0])) continue;
                    if (editDistanceAtMost1(word, pair[0])) {
                        if (match != null && !match.equals(pair[1])) { ambiguous = true; break; }
                        match = pair[1];
                    }
                }
            }
            if (!ambiguous && match != null) {
                if (best != null && !best.equals(match)) return null;
                best = match;
            }
        }
        return best;
    }

    /**
     * Extracts ALL distinct species left-to-right from a single OCR line (handles horizontally merged
     * party labels like "Mega Beedrill  Anorith  Tangela").
     */
    List<String> recognizeAll(String text) {
        if (text == null || text.isEmpty()) return Collections.emptyList();
        String trimmed = normalizeWords(text).trim();
        if (trimmed.isEmpty()) return Collections.emptyList();
        String[] words = trimmed.split(" ");
        List<String> found = new ArrayList<>();
        Set<String> seenKeys = new HashSet<>();
        int i = 0;
        while (i < words.length) {
            String matched = null;
            int consumed = 1;
            for (int size = Math.min(4, words.length - i); size >= 1; size--) {
                StringBuilder sb = new StringBuilder();
                for (int j = i; j < i + size; j++) {
                    if (j > i) sb.append(' ');
                    sb.append(words[j]);
                }
                String hit = nameIndex.get(sb.toString());
                if (hit != null) {
                    matched = hit;
                    consumed = size;
                    break;
                }
            }
            if (matched == null) {
                String w = words[i];
                int wl = w.length();
                if (wl >= 5 && wl <= 18) {
                    String fuzzy = null;
                    boolean ambiguous = false;
                    for (int len = wl - 1; len <= wl + 1 && !ambiguous; len++) {
                        List<String[]> bucket = speciesByLength.get(len);
                        if (bucket == null) continue;
                        for (String[] pair : bucket) {
                            if (editDistanceAtMost1(w, pair[0])) {
                                if (fuzzy != null && !fuzzy.equals(pair[1])) { ambiguous = true; break; }
                                fuzzy = pair[1];
                            }
                        }
                    }
                    if (!ambiguous) matched = fuzzy;
                }
            }
            if (matched != null && seenKeys.add(key(matched))) {
                found.add(matched);
            }
            i += consumed;
        }
        return found;
    }

    private static boolean editDistanceAtMost1(String a, String b) {
        int la = a.length(), lb = b.length();
        if (Math.abs(la - lb) > 1) return false;
        int i = 0, j = 0, edits = 0;
        while (i < la && j < lb) {
            if (a.charAt(i) == b.charAt(j)) {
                i++; j++;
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

    /** Recognizes a charged move name from OCR text, filtered to the active Pokémon's learnable pool when known. */
    String recognizeMove(String text, String activeSpecies) {
        if (text == null || text.isEmpty()) return null;
        String normalized = normalizeWords(text);
        if (activeSpecies != null) {
            List<String> pool = speciesMoves.get(key(activeSpecies));
            if (pool != null && !pool.isEmpty()) {
                String best = null;
                int length = 0;
                for (String mName : pool) {
                    Move m = moves.get(key(mName));
                    if (m == null) continue;
                    if (m.normalized.length() >= 4 && m.normalized.length() > length
                        && normalized.contains(" " + m.normalized + " ")) {
                        best = m.name;
                        length = m.normalized.length();
                    }
                }
                return best;
            }
        }
        return recognizeMove(text);
    }

    /** Recognizes a charged move name from OCR text using pre-normalized move list (zero regex). */
    String recognizeMove(String text) {
        if (text == null || text.isEmpty()) return null;
        String normalized = normalizeWords(text);
        for (Move m : movesByLenDesc) {
            if (m.normalized.length() >= 4 && normalized.contains(" " + m.normalized + " ")) {
                return m.name;
            }
        }
        return null;
    }

    boolean canLearnCharged(String speciesName, String moveName) {
        if (speciesName == null || moveName == null) return false;
        List<String> pool = speciesMoves.get(key(speciesName));
        if (pool == null || pool.isEmpty()) return true;
        String target = key(moveName);
        for (String m : pool) if (key(m).equals(target)) return true;
        return false;
    }

    /**
     * Recognizes a charged move actually used by the opponent on screen.
     * Prioritizes the opponent's known learnable move pool to prevent false positives.
     */
    String recognizeOpponentMove(String text, String opponent) {
        if (opponent == null || text == null || text.isEmpty()) return null;
        String normalized = normalizeWords(text);
        List<String> pool = speciesMoves.get(key(opponent));
        if (pool != null && !pool.isEmpty()) {
            String best = null;
            int length = 0;
            for (String mName : pool) {
                Move m = moves.get(key(mName));
                if (m == null) continue;
                if (m.normalized.length() >= 4 && m.normalized.length() > length
                    && normalized.contains(" " + m.normalized + " ")) {
                    best = mName;
                    length = m.normalized.length();
                }
            }
            if (best != null) return best;
        }
        for (Move m : movesByLenDesc) {
            if (m.normalized.length() >= 6 && normalized.contains(" " + m.normalized + " ")) {
                return m.name;
            }
        }
        return null;
    }
}
