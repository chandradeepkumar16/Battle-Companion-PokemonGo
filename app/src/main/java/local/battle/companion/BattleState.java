package local.battle.companion;

import java.util.*;

final class BattleState {
    static final class Observation {
        final String name;
        final float x, y;
        Observation(String name, float x, float y) { this.name = name; this.x = x; this.y = y; }
    }

    final LinkedHashSet<String> roster = new LinkedHashSet<>();
    final Set<String> fainted = new HashSet<>();
    final LinkedHashSet<String> switchChoices = new LinkedHashSet<>();
    final Map<String, LinkedHashSet<String>> ownChargedMoves = new HashMap<>();
    final Map<String, LinkedHashSet<String>> observedOpponentMoves = new HashMap<>();
    String opponent, ownActive, pendingOpponent, pendingOwn;
    int opponentVotes, ownVotes, previousBallCount = -1, pendingBalls = -1, ballVotes;
    final LinkedHashSet<String> pendingRoster = new LinkedHashSet<>();
    int rosterVotes;
    long lastEnemyAt, lastBattleAt, lastPartyAt, lastSwitchPromptAt;
    long pendingOpponentAt;
    boolean switchPromptActive;

    /** Legacy overload kept for compatibility. */
    void update(List<Observation> seen, List<String> ownMoves, List<String> enemyMoves,
                String visibleText, long now, int liveBalls) {
        update(seen, ownMoves, enemyMoves, visibleText, now, liveBalls, true, false, false);
    }

    void update(List<Observation> seen, List<String> ownMoves, List<String> enemyMoves,
                String visibleText, long now, int liveBalls,
                boolean battleHudVisible, boolean switchCardVisible) {
        update(seen, ownMoves, enemyMoves, visibleText, now, liveBalls, battleHudVisible, switchCardVisible, false);
    }

    void update(List<Observation> seen, List<String> ownMoves, List<String> enemyMoves,
                String visibleText, long now, int liveBalls,
                boolean battleHudVisible, boolean switchCardVisible, boolean partyCardVisible) {
        String lower = visibleText == null ? "" : visibleText.toLowerCase(Locale.ROOT);
        boolean switchText = lower.contains("switch in") || lower.contains("new pok")
            || lower.contains("choose a pok");
        boolean partyHeading = partyCardVisible || lower.contains("party") || lower.contains("use this");
        boolean isSwitchPrompt = switchCardVisible || (battleHudVisible && switchText);

        List<Observation> bottom = new ArrayList<>();
        String left = null, right = null;
        for (Observation o : seen) {
            if (o.y >= 0.52f && o.y <= 0.96f) bottom.add(o);
            if (battleHudVisible && o.y >= 0.045f && o.y <= 0.145f) {
                if (o.x < 0.47f) left = o.name;
                if (o.x > 0.53f) right = o.name;
            }
        }

        // Handle forced switch-in screen after a faint (shows 1 or 2 alive Pokémon, NOT 3).
        if (isSwitchPrompt && battleHudVisible) {
            switchPromptActive = true;
            lastSwitchPromptAt = now;
            if (!bottom.isEmpty()) {
                bottom.sort((a, b) -> Float.compare(a.x, b.x));
                LinkedHashSet<String> choices = new LinkedHashSet<>();
                for (Observation o : bottom) {
                    if (choices.size() < 2) choices.add(o.name);
                }
                if (!choices.isEmpty()) {
                    switchChoices.clear();
                    switchChoices.addAll(choices);
                    for (String choice : choices) {
                        // Offered in the switch-in box => proven alive.
                        fainted.remove(choice);
                        if (roster.size() < 3) roster.add(choice);
                    }
                    // Active Pokémon is not among the switch-in choices => it just fainted.
                    if (ownActive != null && !choices.contains(ownActive)) {
                        fainted.add(ownActive);
                    }
                    if (left != null && !choices.contains(left)) {
                        fainted.add(left);
                    }
                }
            }
        } else if (battleHudVisible && now - lastSwitchPromptAt > 1200) {
            switchPromptActive = false;
            switchChoices.clear();
        }

        // Handle party selection row (3 distinct Pokémon horizontally aligned, NOT during battle switch prompt).
        if (!isSwitchPrompt && !battleHudVisible && bottom.size() >= 3) {
            bottom.sort((a, b) -> Float.compare(a.x, b.x));
            LinkedHashSet<String> next = new LinkedHashSet<>();
            for (Observation o : bottom) if (next.size() < 3) next.add(o.name);
            if (next.equals(pendingRoster)) rosterVotes++;
            else { pendingRoster.clear(); pendingRoster.addAll(next); rosterVotes = 1; }
            if (next.size() == 3 && (partyHeading || rosterVotes >= 2)) {
                boolean changed = !next.equals(roster);
                boolean hadStaleBattle = opponent != null || ownActive != null || !fainted.isEmpty();
                if (changed || hadStaleBattle) {
                    roster.clear(); roster.addAll(next);
                    fainted.clear(); switchChoices.clear(); switchPromptActive = false;
                    ownChargedMoves.clear(); observedOpponentMoves.clear();
                    ownActive = null; opponent = null; pendingOpponent = null; opponentVotes = 0;
                    pendingOwn = null; ownVotes = 0;
                    previousBallCount = -1; pendingBalls = -1; ballVotes = 0;
                }
            }
            lastPartyAt = now;
        } else if (partyCardVisible && !battleHudVisible) {
            lastPartyAt = now;
        }

        // ONLY treat as an active battle when the real battle HUD is visible on screen.
        if (battleHudVisible) {
            lastBattleAt = now;
        } else if (now - lastBattleAt > 4000) {
            switchPromptActive = false;
            switchChoices.clear();
        }

        if (now - lastBattleAt > 15000 && now - lastPartyAt > 15000) {
            opponent = null; pendingOpponent = null; opponentVotes = 0;
            ownActive = null; pendingOwn = null; ownVotes = 0;
        }

        if (battleHudVisible && right != null) {
            if (right.equals(pendingOpponent)) opponentVotes++;
            else { pendingOpponent = right; opponentVotes = 1; pendingOpponentAt = now; }
            if (opponentVotes >= 2 || (opponent == null && opponentVotes >= 1)) {
                opponent = right;
                lastEnemyAt = now;
            }
        }

        if (now - lastEnemyAt > 20000 && now - lastBattleAt > 12000) {
            opponent = null; pendingOpponent = null; opponentVotes = 0;
        }

        if (battleHudVisible && liveBalls >= 0) {
            if (liveBalls == pendingBalls) ballVotes++;
            else { pendingBalls = liveBalls; ballVotes = 1; }
            if (ballVotes >= 2) {
                // Ball count jumped back to 3 => brand new battle started without visiting party screen.
                if (previousBallCount >= 0 && previousBallCount < 3 && liveBalls == 3) {
                    fainted.clear();
                    ownChargedMoves.clear();
                    observedOpponentMoves.clear();
                    switchChoices.clear();
                    switchPromptActive = false;
                } else if (previousBallCount >= 0 && liveBalls < previousBallCount && ownActive != null) {
                    // Never mark the entire team fainted while liveBalls > 0.
                    if (liveBalls == 0 || fainted.size() < Math.max(0, roster.size() - liveBalls)) {
                        fainted.add(ownActive);
                    }
                }
                previousBallCount = liveBalls;
            }
        }

        if (battleHudVisible && left != null) {
            if (left.equals(pendingOwn)) ownVotes++;
            else { pendingOwn = left; ownVotes = 1; }
            // Confirm a switch in two OCR observations; recommendation stays hidden
            // while pendingOwn differs from the previous active Pokémon.
            if (ownVotes >= 2 || ownActive == null) {
                // Switching away from a previous Pokémon closes the forced switch prompt.
                if (ownActive != null && !ownActive.equals(left) && switchChoices.contains(left)) {
                    switchPromptActive = false;
                    switchChoices.clear();
                }
                ownActive = left;
                // A Pokémon visible in the active slot is alive, even if an earlier
                // ball-count transition marked it fainted during the switch animation.
                fainted.remove(left);
                if (roster.size() < 3) roster.add(left);
            }
        }

        if (battleHudVisible && ownActive != null) {
            LinkedHashSet<String> moves = ownChargedMoves.computeIfAbsent(ownActive, k -> new LinkedHashSet<>());
            for (String m : ownMoves) if (moves.size() < 2) moves.add(m);
        }
        if (battleHudVisible && opponent != null) {
            LinkedHashSet<String> moves = observedOpponentMoves.computeIfAbsent(opponent, k -> new LinkedHashSet<>());
            for (String m : enemyMoves) if (moves.size() < 2) moves.add(m);
        }
    }

    /** Clears active fainted flag when the user taps a teammate or when a switch-in proves it alive. */
    void reconcileAlive(String name) {
        if (name != null) fainted.remove(name);
    }

    Set<String> movesFor(String name) {
        return ownChargedMoves.getOrDefault(name, new LinkedHashSet<>());
    }

    Set<String> observedMovesFor(String name) {
        return observedOpponentMoves.getOrDefault(name, new LinkedHashSet<>());
    }

    String recommendation(Dex dex) {
        return recommendation(dex, null, 0, 0);
    }

    String recommendation(Dex dex, CombatInsights insights, long now, long switchUntil) {
        if (opponent == null) return null;

        // Priority 1: On the "Switch in a new Pokémon?" prompt after a faint,
        // directly pick the best counter among the visible switch-in choices (even if roster < 3!).
        if (switchPromptActive && !switchChoices.isEmpty()) {
            return bestFromPool(dex, insights, switchChoices, false);
        }

        // A pending OCR change is not a safe basis for a voluntary switch.
        if (ownActive == null || (pendingOwn != null && !pendingOwn.equals(ownActive))
            || (pendingOpponent != null && !pendingOpponent.equals(opponent))) return null;

        if (roster.size() < 3) return null;

        // A voluntary switch is unavailable while the timer is running.
        // A forced replacement after a faint remains available.
        if (ownActive != null && now < switchUntil && !fainted.contains(ownActive)) return ownActive;

        String best = bestFromPool(dex, insights, roster, true);
        if (best != null && !best.equals(ownActive) && !fainted.contains(ownActive)) {
            double currentScore = bestScore(dex, ownActive);
            double advantage = bestScore(dex, best) - currentScore;
            // Avoid a disruptive switch when the current matchup is already viable.
            // Estimated moves can make a reserve appear marginally better.
            if (currentScore >= -0.25 || advantage < 0.75) return ownActive;
        }
        // Recovery guard: if stale faint flags excluded every teammate while battle is live, score all.
        if (best == null && !roster.isEmpty()) {
            best = bestFromPool(dex, insights, roster, false);
        }
        return best;
    }

    private String bestFromPool(Dex dex, CombatInsights insights, Collection<String> pool, boolean skipFainted) {
        String best = null;
        double high = -Double.MAX_VALUE;
        for (String name : pool) {
            if (skipFainted && fainted.contains(name)) continue;
            double score = dex.score(name, opponent, movesFor(name), observedMovesFor(opponent));
            // Avoid recommending a voluntary switch for a negligible score difference.
            if (!switchPromptActive && name.equals(ownActive)) score += 0.20;
            if (insights != null) {
                CombatInsights.Energy stored = insights.forPokemon(true, name);
                if (stored.observed) {
                    List<Dex.MoveThreat> attacks = dex.evaluateOwnMoves(name, opponent, movesFor(name));
                    if (!attacks.isEmpty() && stored.min >= attacks.get(0).move.energy) {
                        score += name.equals(ownActive) ? 0.45 : 0.22;
                    }
                }
            }
            if (score > high) { high = score; best = name; }
        }
        return best;
    }

    /** Short explanation for why the switch-in pick beats alternatives after a faint. */
    String switchSummary(Dex dex, String picked) {
        if (!switchPromptActive || picked == null || opponent == null) return "";
        String tag = dex.matchupTag(picked, opponent);
        if (switchChoices.size() == 1) {
            return "Only option · " + tag;
        }
        String other = null;
        for (String c : switchChoices) if (!c.equals(picked)) { other = c; break; }
        if (other != null) {
            String otherTag = dex.matchupTag(other, opponent);
            return picked + " (" + tag + ") over " + other + " (" + otherTag + ")";
        }
        return "Best vs " + opponent + " (" + tag + ")";
    }

    double bestScore(Dex dex, String name) {
        return name == null || opponent == null ? 0 : dex.score(name, opponent, movesFor(name), observedMovesFor(opponent));
    }

    void toggleFaint(String name) {
        if (!fainted.remove(name)) fainted.add(name);
    }

    void reset() {
        roster.clear(); fainted.clear(); switchChoices.clear();
        ownChargedMoves.clear(); observedOpponentMoves.clear();
        opponent = ownActive = pendingOpponent = pendingOwn = null;
        pendingRoster.clear(); rosterVotes = 0;
        opponentVotes = ownVotes = ballVotes = 0;
        previousBallCount = pendingBalls = -1;
        lastEnemyAt = lastBattleAt = lastPartyAt = lastSwitchPromptAt = 0;
        switchPromptActive = false;
    }
}
