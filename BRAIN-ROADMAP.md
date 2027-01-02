# Brain roadmap (owner's direction, 2027-01-01)

Day-to-day progress is in `TT-RUN2-PLAN.md`. This file is the order of work and the fixed rules. "Owner" marks his decisions;
"Suggestion" marks the session's own, open until he agrees.

## Rules that always apply (owner)
- A win needs all 6 spellbooks. Lead every report with the all-6 rate. (Daemon Sultan unpaid demand, Atlach-Nacha and the Dreamlands citadels are real alternative wins.)
- Every game: Opener 10 Gates, Opener Mutants 1 Power, Sleeper Demand Sacrifice needs Tsathoggua.
- **Sarkomand is never played, trained or tested without relevant neutral units** (details in stage 1).
- Each faction (and tribe or alt version) is tuned from a copy and keeps its own brain. Keep every round's snapshot.
- Before a faction's training starts, propose its interim goals to the owner.
- Brain work runs on the PC. Live game code belongs to the CWO session.

## Order of work (owner)
1. **Tcho-Tcho, "good enough" on all three tribes:** Leng (running), then Tsang, then Sarkomand.
2. **New factions, same threshold:** Bubastis (normal and alt), DC, The Invasion (TI), Faceless Blight (FBE), easiest to learn first.
3. **All of those brains extend to all neutral units and all maps.** High exploration of: getting 1 neutral monster / Terror / cultist and 1 iGOO, using their powers, earning and
   using iGOO spellbooks, and every map's unique mechanics.
4. **The factions that already have tuned bots** get brains that can do the same, alt versions included (alt Ancients, alt Opener and so on).
5. **Push every brain toward human skill.** End goal: 2-3 tiers per faction. Moderate = level with today's tuned bots; hard; and perhaps a really hard one that is difficult for humans to beat.
6. **Negotiation** (below), timing open.

"Good enough" for now = the step 3 targets: 30% wins without search and 40% with 32 branches, in 4-player games against 3 full-strength bots (an even share is 25%).

### Stage 1, Sarkomand setup (owner)
Every game has **4 iGOOs, plus either X neutral monster cards or X Terror cards, where X is the number of players** (never a mix), as many as possible relevant to its spellbooks. What the engine says is relevant:
- *Doomsday*: once a game, place an iGOO that costs 2 or 4 at your Gate for free. These qualify: Y'Golonac (2); Abhoth, Bloated Woman, Bokrug, Byatis, Father Dagon, Ghatanothoa,
  Hagarg Ryonis, Mother Hydra, Tulzscha, Yig (4). The 6- and 8-Power ones do not.
- *Inerrant*: a Ritual gives 1 extra Elder Sign for each enemy-controlled Gate where you have any GOO, so an iGOO in play helps directly.
- *Otherworld Alliances*: +1 Combat for each of your neutral monsters **and** Terrors, so both count. Cards with many units gain most (Ghast and Moonbeast have 4).
- Setup per game: 4 iGOOs drawn from the 11 above; then all monsters or all Terrors (suggestion: half of the games each), the cards drawn at random, so the brain learns the spellbooks and not one setup.
  The engine has 17 neutral monster cards and 8 Terrors.

## First check of each item (session, 2027-01-01)
- **The brain cannot see neutral units yet.** Its description of the game has no loyalty cards, neutral units, iGOOs, iGOO spellbooks or game options, and the 256 action-kind slots are full
  (Tsang's Idolatry and Sarkomand's Doomsday actions share slots with others). Sarkomand needs all of this, so it is work for stage 1, not stage 3.
  Suggestion: widen the description once, **before Tsang**, with room for neutral units, iGOOs, options and map mechanics. New inputs start at weight zero, so existing brains play exactly as before; check that.
- **Most tuned bots refuse neutral units:** the shared bot, GC, CC, AN, SL and WW score taking a neutral monster card at -100000 ("for now"). FB, TS, DS and OW have some scoring for them. So there is
  almost nothing to copy, and few opponents compete for the cards. The brains must discover it themselves, and wins in such games are somewhat flattering.
- **Simple bots exist** for BB, DC, TI and FBE. If a health check shows they play properly they can supply starting games, as the tuned bots did for the all-bots brain.
- **Order within stage 2, a first guess** from the requirements and the amount of special rules: BB, alt BB, TI, FBE, DC.
  BB: mostly direct actions. TI: awaken, pay, wait for the second Doom Phase; the two Lord's Shadows are the hard part. FBE: two requirements are simple actions, but 3+ Kills in a battle and its own GOO
  slain depend on battles. DC: its requirements look easy (any Ritual counts), but it has by far the most special rules (Sin, 2,200 lines of code). Suggestion: measure instead of guessing. Count the human
  games of each, play 200 with the existing bot and 200 with the untrained all-bots brain, then set the order.
- **Snapshot test** (owner, 2026-12-30): when Leng reaches its targets, test every Leng snapshot and the all-bots brain as the start for Tsang.

## Suggestions for the later stages
- **Exploration without changing the score:** start part of the training games with the brain already holding a neutral card or iGOO, and make it try such moves more often in some games. It then finds out
  what they are worth from results. A bonus for merely taking one would teach it to collect them whether or not they help. Any scoring change is the owner's decision.
- **Maps:** the engine has 6 (Earth, Library, Yuggoth, Primeval, Shaggai, Dreamlands), each in 3-, 4- and 5-player versions. Add one map at a time, and keep Earth games in the mix and in every test so
  nothing learned is lost.
- **Opponents:** beating three bots that always play alike teaches their habits, not the game. From stage 5 (better: from the second pass over a faction) mix in brain opponents, older snapshots and alt versions.
- **Tiers:** moderate = an earlier snapshot without search, hard = the best brain with a short search, really hard = the best brain with 320. Set them by measured win rates, and against humans by real results.
- **Human skill cannot be measured against bots.** It needs brains playing in real games, with results recorded per tier.

## Negotiation (owner's idea)
For humans this is a large part of the game. Yellow Sign must give a player 3 Doom; Sleeper must give a player 3 Power; The Ancients give an enemy 1 Power for each Un-Man summoned (with Festival);
truces and trades are common. The owner may add offers to the game: made, agreed to and documented. **None are binding**, so whether a player keeps to them is part of play.

Suggestions:
1. **Choosing well who gets a forced gift needs no new feature.** The brains already make those choices and can learn them now.
2. **Make offers structured, not free text:** who, what (Doom, Power, no attack in an Area, no capture, leave a Gate), in return for what, until when. Then the game can show them, a brain can read them, and
   the log can mark each one kept or broken.
3. **Record first, teach later (owner agrees, 2027-01-01): he designs the negotiation tracking first**, so that human games using it exist before any brain learns from them. The CWO session builds it.
   To decide: what can be offered (Doom, Power, truces, trades), how long an offer lasts, how the game marks it kept or broken. No hurry: the brains use it after stages 1-4. Each recorded one is training data that cannot be made up afterwards.
4. **First version for brains:** accept an offer if the brain's own win estimate is higher with it than without, and weigh it by how often that player has kept their word in this game.
5. **Main risks:** brains that only bargain with each other can settle into deals no human would accept, or help each other win. Test negotiating tables with humans, and always keep a "no deals" setting.
6. The brain's search looks at its own next moves and is weak at long promises, so this comes after stages 1-4. The recording can come much earlier.
