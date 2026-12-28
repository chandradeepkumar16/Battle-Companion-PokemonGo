package local.battle.companion;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Conservative energy bounds and type/HP-aware shield advice inferred from visible battle state. */
final class CombatInsights {
    static final class Energy {
        int min = 0, max = 100;
        boolean observed;
        long lastObservedAt;
        void charged(int cost, long now) {
            if (cost <= 0) return;
            min = Math.max(0, min - cost);
            max = Math.max(0, max - cost);
            observed = true;
            lastObservedAt = now;
        }
        void fast(int gain) {
            if (gain <= 0) return;
            min = Math.min(100, min + gain);
            max = Math.min(100, max + gain);
            observed = true;
        }
        void fastRange(int low, int high, long now) {
            min = Math.min(100, min + Math.max(0, low));
            max = Math.min(100, max + Math.max(0, high));
            observed = true;
            lastObservedAt = now;
        }
        String display(long now) {
            if (!observed) return "unknown";
            return "~" + min + "–" + max;
        }
    }

    static final class ShieldDecision {
        enum Verdict { USE_SHIELD, TAKE_HIT, UNCERTAIN }
        final Verdict verdict;
        final String headline;
        final String detail;
        ShieldDecision(Verdict verdict, String headline, String detail) {
            this.verdict = verdict;
            this.headline = headline;
            this.detail = detail;
        }
        String flatText() {
            return detail.isEmpty() ? headline : headline + " · " + detail;
        }
    }

    private final Map<String, Energy> energy = new HashMap<>();
    private final Map<String, Float> damage = new HashMap<>();
    private final Map<String, Integer> damageSamples = new HashMap<>();

    static String matchup(String opponent, String move, String player) {
        return opponent + "|" + move + "|" + player;
    }

    void observeDamage(String opponent, String move, String player, float fraction) {
        if (fraction < .04f || fraction > 1f) return;
        String key = matchup(opponent, move, player);
        int n = damageSamples.getOrDefault(key, 0);
        float previous = damage.getOrDefault(key, fraction);
        damage.put(key, (previous * Math.min(n, 4) + fraction) / (Math.min(n, 4) + 1));
        damageSamples.put(key, n + 1);
    }

    Float knownDamage(String opponent, String move, String player) {
        return damage.get(matchup(opponent, move, player));
    }

    private String slot(boolean player, String pokemon) {
        return (player ? "P:" : "O:") + pokemon;
    }

    Energy forPokemon(boolean player, String pokemon) {
        return energy.computeIfAbsent(slot(player, pokemon), ignored -> new Energy());
    }

    void startAtZero(boolean player, String pokemon, long now) {
        if (pokemon == null) return;
        Energy e = forPokemon(player, pokemon);
        e.min = e.max = 0;
        e.observed = true;
        e.lastObservedAt = now;
    }

    void reset() {
        energy.clear();
        damage.clear();
        damageSamples.clear();
    }

    static ShieldDecision evaluateShield(int shields, Float hp, List<Dex.MoveThreat> threats,
                                         int living, Float measuredDamage) {
        Dex.MoveThreat primary = (threats == null || threats.isEmpty()) ? null : pickPrimaryThreat(threats);
        String moveTag = "";
        if (primary != null) {
            moveTag = (primary.confirmed ? "✓ " : "~ ") + primary.move.name
                + " · " + primary.move.type.toUpperCase(java.util.Locale.ROOT)
                + " (" + Dex.formatMult(primary.mult) + ")";
        }

        // Hard guard: if no shields are available, NEVER advise using a shield.
        if (shields == 0) {
            String extra = primary != null
                ? moveTag + " · ~" + Math.round(Math.max(5f, Math.min(100f, (float) (primary.effDamage / 2.8)))) + "% est"
                : "No shields remaining";
            return new ShieldDecision(ShieldDecision.Verdict.TAKE_HIT,
                "TAKE HIT · No shields left (0/2)", extra);
        }

        String shieldTag = shields > 0 ? shields + "/2 shields" : "";

        if (hp == null) {
            if (primary != null) {
                if (primary.mult >= 1.55) {
                    return new ShieldDecision(ShieldDecision.Verdict.USE_SHIELD,
                        "USE SHIELD · " + moveTag,
                        "Super effective threat · HP unreadable · " + shieldTag);
                }
                if (primary.mult <= 0.70) {
                    return new ShieldDecision(ShieldDecision.Verdict.TAKE_HIT,
                        "TAKE HIT · " + moveTag,
                        "Resisted attack · HP unreadable · " + shieldTag);
                }
                return new ShieldDecision(ShieldDecision.Verdict.UNCERTAIN,
                    "SHIELD? · " + moveTag,
                    "HP unreadable · " + shieldTag);
            }
            return new ShieldDecision(
                shields > 0 ? ShieldDecision.Verdict.UNCERTAIN : ShieldDecision.Verdict.TAKE_HIT,
                shields > 0 ? "SHIELD? · HP unreadable" : "TAKE HIT · HP & shields unknown",
                shieldTag);
        }

        float health = Math.max(0.01f, Math.min(1f, hp));
        int hpPct = Math.round(health * 100f);

        if (measuredDamage != null) {
            float remaining = health - measuredDamage;
            int dmgPct = Math.round(measuredDamage * 100f);
            int remPct = Math.max(0, Math.round(remaining * 100f));
            boolean isKo = remaining <= 0.03f;
            boolean shouldShield = isKo || remaining < (living <= 1 ? 0.35f : 0.25f);
            String head = (shouldShield ? "USE SHIELD" : "TAKE HIT")
                + " · ~" + dmgPct + "% hit vs " + hpPct + "% HP"
                + (isKo ? " (KO)" : " (leaves ~" + remPct + "%)");
            String det = (moveTag.isEmpty() ? "Observed damage" : moveTag)
                + (shieldTag.isEmpty() ? "" : " · " + shieldTag);
            return new ShieldDecision(
                shouldShield ? ShieldDecision.Verdict.USE_SHIELD : ShieldDecision.Verdict.TAKE_HIT,
                head, det);
        }

        if (primary == null) {
            boolean shouldShield = shields > 0 && health < 0.35f;
            return new ShieldDecision(
                shouldShield ? ShieldDecision.Verdict.USE_SHIELD : ShieldDecision.Verdict.TAKE_HIT,
                (shouldShield ? "USE SHIELD" : "TAKE HIT") + " · move unknown, " + hpPct + "% HP",
                shieldTag);
        }

        float projected = Math.max(0.05f, Math.min(1.0f, (float) (primary.effDamage / 280.0)));
        int dmgPct = Math.round(projected * 100f);
        float remaining = health - projected;
        int remPct = Math.max(0, Math.round(remaining * 100f));
        boolean isKo = remaining <= 0.03f;

        if (shields < 0) {
            boolean danger = isKo || (primary.mult >= 1.55 && health < 0.70f);
            return new ShieldDecision(
                danger ? ShieldDecision.Verdict.UNCERTAIN : ShieldDecision.Verdict.TAKE_HIT,
                (danger ? "SHIELD? · " : "TAKE HIT · ") + moveTag,
                "~" + dmgPct + "% est vs " + hpPct + "% HP" + (isKo ? " (KO!)" : " → ~" + remPct + "%"));
        }

        boolean shouldShield;
        if (primary.mult <= 0.45 && !isKo) {
            shouldShield = false;
        } else if (primary.mult <= 0.70 && !isKo) {
            shouldShield = (remaining < 0.18f && (living <= 1 || shields >= 2));
        } else if (isKo) {
            shouldShield = !(health < 0.15f && shields == 1 && living >= 2);
        } else if (primary.mult >= 1.55 && projected >= 0.45f) {
            shouldShield = remaining < 0.35f || health <= 0.65f;
        } else {
            shouldShield = remaining < (living <= 1 ? 0.35f : 0.28f);
        }

        String head = (shouldShield ? "USE SHIELD" : "TAKE HIT")
            + " · " + moveTag;
        String det = "~" + dmgPct + "% est vs " + hpPct + "% HP"
            + (isKo ? " (KO!)" : " → ~" + remPct + "%")
            + " · " + shieldTag;
        return new ShieldDecision(
            shouldShield ? ShieldDecision.Verdict.USE_SHIELD : ShieldDecision.Verdict.TAKE_HIT,
            head, det);
    }

    /** Backwards-compatible flat string helper. */
    static String shieldAdvice(int shields, Float hp, List<Dex.MoveThreat> threats,
                               int living, Float measuredDamage) {
        ShieldDecision d = evaluateShield(shields, hp, threats, living, measuredDamage);
        return d.flatText();
    }

    private static Dex.MoveThreat pickPrimaryThreat(List<Dex.MoveThreat> threats) {
        Dex.MoveThreat bestConfirmed = null;
        Dex.MoveThreat bestPredicted = null;
        for (Dex.MoveThreat t : threats) {
            if (t.confirmed) {
                if (bestConfirmed == null || t.effDamage > bestConfirmed.effDamage) bestConfirmed = t;
            } else {
                if (bestPredicted == null || t.effDamage > bestPredicted.effDamage) bestPredicted = t;
            }
        }
        return bestConfirmed != null ? bestConfirmed : bestPredicted;
    }
}
