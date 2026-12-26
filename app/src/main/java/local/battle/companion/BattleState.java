package local.battle.companion;

import java.util.*;

final class BattleState {
    static final class Observation {
        final String name;
        final float x, y;
        Observation(String name,float x,float y){this.name=name;this.x=x;this.y=y;}
    }
    final LinkedHashSet<String> roster=new LinkedHashSet<>();
    final Set<String> fainted=new HashSet<>();
    final Map<String,LinkedHashSet<String>> ownChargedMoves=new HashMap<>();
    final Map<String,LinkedHashSet<String>> observedOpponentMoves=new HashMap<>();
    String opponent,ownActive,pendingOpponent,pendingOwn;
    int opponentVotes,ownVotes,previousBallCount=-1,pendingBalls=-1,ballVotes;
    final LinkedHashSet<String> pendingRoster=new LinkedHashSet<>();
    int rosterVotes;
    long lastEnemyAt,lastBattleAt,lastPartyAt;

    void update(List<Observation> seen,List<String> ownMoves,List<String> enemyMoves,
                String visibleText,long now,int liveBalls) {
        // Party labels share a horizontal row. Never replace the roster from
        // arbitrary text in the battle scene or from a single OCR result.
        List<Observation> party=new ArrayList<>();
        String left=null,right=null;
        for(Observation o:seen) {
            if(o.y>=0.65f && o.y<=0.92f) party.add(o);
            if(o.y>=0.045f && o.y<=0.145f) {
                if(o.x<0.47f) left=o.name;
                if(o.x>0.53f) right=o.name;
            }
        }
        if(party.size()>=3) {
            party.sort((a,b)->Float.compare(a.x,b.x));
            LinkedHashSet<String> next=new LinkedHashSet<>();
            for(Observation o:party) if(next.size()<3)next.add(o.name);
            if(next.equals(pendingRoster))rosterVotes++;
            else {pendingRoster.clear();pendingRoster.addAll(next);rosterVotes=1;}
            boolean partyHeading=visibleText.toLowerCase(Locale.ROOT).contains("party");
            if(next.size()==3 && (partyHeading || rosterVotes>=2) && !next.equals(roster)) {
                roster.clear();roster.addAll(next);fainted.clear();
                ownChargedMoves.clear();observedOpponentMoves.clear();
                ownActive=null;opponent=null;pendingOpponent=null;opponentVotes=0;
                previousBallCount=-1;pendingBalls=-1;ballVotes=0;
            }
            lastPartyAt=now;
        }
        if(left!=null || right!=null)lastBattleAt=now;
        if(now-lastBattleAt>15000 && now-lastPartyAt>15000) {
            opponent=null;pendingOpponent=null;opponentVotes=0;
        }
        if(right!=null) {
            if(right.equals(pendingOpponent))opponentVotes++;
            else {pendingOpponent=right;opponentVotes=1;}
            if(opponentVotes>=2){opponent=right;lastEnemyAt=now;}
        }
        // Battle animations can obscure the opponent label for several seconds.
        // Keep a confirmed identity while the player's battle label remains visible.
        if(now-lastEnemyAt>20000 && now-lastBattleAt>12000) {
            opponent=null;pendingOpponent=null;opponentVotes=0;
        }
        if(liveBalls>=0 && (left!=null || right!=null)) {
            if(liveBalls==pendingBalls)ballVotes++;
            else {pendingBalls=liveBalls;ballVotes=1;}
            if(ballVotes>=2) {
                if(previousBallCount>=0 && liveBalls<previousBallCount && ownActive!=null)
                    fainted.add(ownActive);
                previousBallCount=liveBalls;
            }
        }
        if(left!=null) {
            if(left.equals(pendingOwn))ownVotes++;
            else {pendingOwn=left;ownVotes=1;}
            if(ownVotes>=2) {
                ownActive=left;
                if(roster.size()<3)roster.add(left);
            }
        }
        if(ownActive!=null) {
            LinkedHashSet<String> moves=ownChargedMoves.computeIfAbsent(ownActive,k->new LinkedHashSet<>());
            for(String m:ownMoves)if(moves.size()<2)moves.add(m);
        }
        if(opponent!=null) {
            LinkedHashSet<String> moves=observedOpponentMoves.computeIfAbsent(opponent,k->new LinkedHashSet<>());
            for(String m:enemyMoves)if(moves.size()<2)moves.add(m);
        }
    }
    Set<String> movesFor(String name){return ownChargedMoves.getOrDefault(name,new LinkedHashSet<>());}
    Set<String> observedMovesFor(String name){return observedOpponentMoves.getOrDefault(name,new LinkedHashSet<>());}
    String recommendation(Dex dex) {
        if(opponent==null || roster.size()<3)return null;
        String best=null;double high=-Double.MAX_VALUE;
        for(String name:roster) {
            if(fainted.contains(name))continue;
            double score=dex.score(name,opponent,movesFor(name),observedMovesFor(opponent));
            // Avoid recommending a switch for a negligible score difference.
            if(name.equals(ownActive))score+=0.20;
            if(score>high){high=score;best=name;}
        }
        return best;
    }
    double bestScore(Dex dex,String name) {
        return name==null || opponent==null?0:dex.score(name,opponent,movesFor(name),observedMovesFor(opponent));
    }
    void toggleFaint(String name){if(!fainted.remove(name))fainted.add(name);}
    void reset() {
        roster.clear();fainted.clear();ownChargedMoves.clear();observedOpponentMoves.clear();
        opponent=ownActive=pendingOpponent=pendingOwn=null;
        pendingRoster.clear();rosterVotes=0;
        opponentVotes=ownVotes=ballVotes=0;previousBallCount=pendingBalls=-1;
        lastEnemyAt=lastBattleAt=lastPartyAt=0;
    }
}
