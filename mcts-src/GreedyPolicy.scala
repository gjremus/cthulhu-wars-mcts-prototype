package cws

import hrf.colmat._

/** Pure behavior-cloned policy — NO search. Picks the single highest-scoring legal
 *  action per the policy net (the net's argmax over the exploded candidates). This is
 *  the honest test of what the clone learned on its own, before MCTS adds any lookahead.
 *  Faction-agnostic: state via Features, candidates via ActionFeatures, no per-faction
 *  branch. */
class GreedyPolicy(model : PolicyModel) extends DecisionPolicy {
    def decide(game : Game, faction : Faction, actions : $[Action]) : Action = {
        if (actions.num == 1) return actions.head
        val acts  = actions.toArray
        val state = Features.of(game, faction)
        val af    = acts.map(a => ActionFeatures.of(game, faction, a))
        acts(model.argmax(state, af))
    }
}
