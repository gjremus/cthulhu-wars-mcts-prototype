package cws

import hrf.colmat._
import EngineCompat._
import scala.collection.mutable.ArrayBuffer

// Option A, Phase 7 — behavior-cloning driver + test for the POLICY head.
//
// The value net learned "how good is this board" from bot-game OUTCOMES but never
// "which move to make" — move-blind, 0% vs the bots across three feature sizes. This
// driver trains the missing piece: it plays whole BOT-vs-bot games and, at every real
// decision, records (state vector, every candidate's action vector, the index the bot
// actually chose). The PolicyModel is then trained by cross-entropy to reproduce the
// bot's choice — imitation of MOVES, not just outcomes.
//
// Test metric (intuitive, per the user's directive to avoid raw log-loss): MOVE-MATCH
// ACCURACY — of held-out decisions, how often the policy's top-scored candidate is the
// one the bot actually played, reported next to the random-guess baseline (1/K averaged
// over the decisions). If the policy can "tell every decision apart", match accuracy
// climbs far above the random baseline.
//
// Faction-agnostic throughout: state via Features.of, candidates via ActionFeatures.of,
// never a per-faction branch. So a policy cloned from the four base bots is expected to
// transfer to bot-less factions — the whole point.

/** One behavior-cloning example: how the state looked, the feature vector of EVERY
 *  legal candidate, and which candidate the deciding faction actually chose.
 *
 *  POLICY GRADIENT (RL) SUPPORT: when `advantage` is non-NaN, training uses policy gradient
 *  instead of supervised learning. The advantage (return - baseline) scales the gradient:
 *  positive advantage STRENGTHENS the sampled action, negative WEAKENS it. This connects
 *  policy decisions to game outcomes via the reward signal.
 *
 *  SOFT TARGET SUPPORT (visit distributions): when `softTarget` is non-null, training
 *  uses the MCTS visit distribution instead of the one-hot `chosen` index. This is the
 *  AlphaGo policy improvement step: MCTS is smarter than raw policy (lookahead sharpens
 *  the prior), so training toward visit distribution teaches policy to think like MCTS.
 *  Visit distributions also provide NEGATIVE REINFORCEMENT: moves MCTS explored but
 *  rejected get WEAKENED (low visit %) even in losing games.
 *
 *  SCORE-WEIGHTED TRAINING: gameScore allows weighting training by quality. Higher scoring
 *  games get stronger gradients. */
@SerialVersionUID(1L)
final class PolicyExample(
    val state      : Array[Double],
    val actions    : Array[Array[Double]],
    val chosen     : Int,
    val softTarget : Array[Double] = null,   // MCTS visit distribution [0-1] per action
    var gameScore  : Double = 0.5,           // Game's 0-1 score for weighted training
    var advantage  : Double = Double.NaN     // RL: return - baseline for policy gradient
) extends Serializable

object PolicyRun {

    /** Read run tag dynamically - checks /tmp/cw_runtag.txt first, then CW_RUNTAG env var.
     *  This allows changing run number mid-run by updating the file. */
    private def currentRunTag(fallback : String = "R28") : String = {
        val tagFile = new java.io.File("/tmp/cw_runtag.txt")
        if (tagFile.exists()) {
            try {
                val source = scala.io.Source.fromFile(tagFile)
                val tag = source.getLines().mkString.trim
                source.close()
                if (tag.nonEmpty) tag else sys.env.getOrElse("CW_RUNTAG", fallback)
            } catch {
                case _ : Exception => sys.env.getOrElse("CW_RUNTAG", fallback)
            }
        } else {
            sys.env.getOrElse("CW_RUNTAG", fallback)
        }
    }

    /** Read iteration offset dynamically - allows renumbering iterations mid-run.
     *  File format: single integer (e.g., "10" means current iter 5 becomes iter 15).
     *  To renumber iter 5 to iter 12: echo "7" > /tmp/cw_iter_offset.txt */
    private def currentIterOffset() : Int = {
        val offsetFile = new java.io.File("/tmp/cw_iter_offset.txt")
        if (offsetFile.exists()) {
            try {
                val source = scala.io.Source.fromFile(offsetFile)
                val offset = source.getLines().mkString.trim.toInt
                source.close()
                offset
            } catch {
                case _ : Exception => 0
            }
        } else {
            0
        }
    }

    def main(args : Array[String]) : Unit = {
        // Modes:
        //   clone      <games> <epochs> <hidden> [par] [lr]                     — behavior-clone + move-match test
        //   arena      <games> <epochs> <hidden> [par] [lr] [sims] [perSeat]    — clone, then greedy & PUCT (policy only) vs bots
        //   combined   <games> <epochs> <hidden> [par] [lr] [sims] [perSeat]    — train BOTH heads, then PUCT (policy prior + value net) vs bots
        //   iterarena  <games> <epochs> <hidden> [par] [lr] [sims] [perSeat] [iters] [gamesPerIter] — iterative training on arena games
        println(s"DEBUG RAW ARGS: ${args.mkString(" ")}")
        val modes = Set("clone", "arena", "combined", "selfplay", "stalltrace", "replaygame", "iterarena", "traintrace", "extract")
        val mode = if (args.nonEmpty && modes(args(0))) args(0) else "clone"
        val a    = if (args.nonEmpty && modes(args(0))) args.drop(1) else args
        println(s"DEBUG PARSED: mode=$mode a=${a.mkString(" ")}")

        // traintrace / extract handle their own args (see TrainTrace.scala for usage)
        if (mode == "traintrace" || mode == "extract") {
            val t0 = System.nanoTime()
            if (mode == "traintrace") TrainTrace.run(a.toSeq) else TrainTrace.extract(a.toSeq)
            println(f"\ntotal time ${(System.nanoTime() - t0) / 1e9}%.0fs")
            return
        }

        val nGames   = intArg(a, 0, 200)
        val epochs   = intArg(a, 1, 6)
        val hidden   = intArg(a, 2, 64)
        val parallel = a.length > 3 && a(3).toLowerCase.startsWith("par")
        val lr       = if (a.length > 4) a(4).toDouble else 0.02
        // SEARCH DEPTH 2026-08-02 (user directive: "make searches deep enough to see the ending").
        // `sims` is the MCTS budget per move — the tree has ~sims nodes, so depth ≈ sims / branching.
        // At 60 the endgame tree can't reach a win 5-15 decisions out, so the search truncates at the
        // value net and never SEES the close it's about to fumble (the terminal 1.0/loss from
        // Outcome.value — the CLEAN path, not the shaped label). CW_SIMS overrides the positional arg
        // so depth is tunable without a recompile; default falls back to the arg (byte-identical when
        // unset). Faction-agnostic — pure search budget, nothing per-faction.
        val simsArg  = intArg(a, 5, 60)
        val sims     = {
            val e = System.getenv("CW_SIMS")
            if (e == null || e.trim.isEmpty) simsArg
            else try math.max(1, e.trim.toInt) catch { case _ : NumberFormatException => simsArg }
        }
        val perSeat  = intArg(a, 6, 8)

        Trainer.parallelPlay = parallel
        val cores = Runtime.getRuntime.availableProcessors

        println(s"DEBUG ARGS: nGames=$nGames epochs=$epochs hidden=$hidden parallel=$parallel lr=$lr sims=$sims perSeat=$perSeat")
        println(s"=== Path 1b — POLICY HEAD (mode=$mode) ===")
        println(f"state dim=${Features.dim}, action dim=${ActionFeatures.dim}, hidden=$hidden")
        println(f"bot games=$nGames, epochs=$epochs, lr=$lr, parallel=$parallel (cores=$cores)")
        println(f"seating: ${SelfPlay.fixedSeating.map(_.short).mkString("/")} (base-4, Earth 3.5, no neutrals/options)\n")

        val t0 = System.nanoTime()

        if (mode == "iterarena") {
            // CRITICAL ENVIRONMENT VALIDATION (2026-09-05): MUST have CW_SAVE_TRACES set
            // Without this, individual game data is LOST and cannot be recovered.
            // R35 lost 340 games (17 iterations) because this check didn't exist.
            val traceDir = sys.env.get("CW_SAVE_TRACES")
            if (traceDir.isEmpty || traceDir.get.trim.isEmpty) {
                println("")
                println("=" * 80)
                println("ERROR: CW_SAVE_TRACES environment variable is NOT SET")
                println("=" * 80)
                println("")
                println("iterarena mode REQUIRES trace saving. Without it, individual game data is")
                println("permanently lost and cannot be recovered from aggregate logs.")
                println("")
                println("SOLUTION: Use the wrapper script instead of running sbt directly:")
                println("  ./run-policyrun-safe.sh R36 iterarena 2000 6 256 true 0.02 640 5 100 20")
                println("")
                println("This script automatically sets CW_SAVE_TRACES and CW_RUNTAG.")
                println("")
                println("=" * 80)
                System.exit(1)
            }
            println(f"✓ CW_SAVE_TRACES is set: ${traceDir.get}")

            // iterarena <bootGames> <bootEpochs> <hidden> [par] [lr] [sims] [perSeat] [iters] [gamesPerIter]
            val iters        = intArg(a, 7, 100)
            val gamesPerIter = intArg(a, 8, 20)

            // Get run tag from env var
            val currentTag = sys.env.getOrElse("CW_RUNTAG", "R30")
            println(f"\n========== STARTING RUN $currentTag ==========")

            // Run full training with this run tag (NO AUTO-INCREMENT)
            runIterativeArena(nGames, epochs, hidden, lr, parallel, sims, perSeat, iters, gamesPerIter, currentTag)
            println(f"\nRun $currentTag completed. Total time: ${(System.nanoTime() - t0) / 1e9}%.0fs")
        }

        if (mode == "selfplay") {
            // CRITICAL ENVIRONMENT VALIDATION (2026-09-05): MUST have CW_SAVE_TRACES set
            val traceDir = sys.env.get("CW_SAVE_TRACES")
            if (traceDir.isEmpty || traceDir.get.trim.isEmpty) {
                println("")
                println("=" * 80)
                println("ERROR: CW_SAVE_TRACES environment variable is NOT SET")
                println("=" * 80)
                println("")
                println("selfplay mode REQUIRES trace saving. Use run-policyrun-safe.sh wrapper.")
                println("")
                println("=" * 80)
                System.exit(1)
            }
            println(f"✓ CW_SAVE_TRACES is set: ${traceDir.get}")

            // selfplay <bootGames> <bootEpochs> <hidden> [par] [lr] [sims] [perSeat] [iters] [gamesPerIter] [arenaEvery]
            val iters        = intArg(a, 7, 20)
            val gamesPerIter = intArg(a, 8, 60)
            val arenaEvery   = intArg(a, 9, 2)
            runSelfPlay(nGames, epochs, hidden, lr, parallel, sims, perSeat, iters, gamesPerIter, arenaEvery)
            println(f"\ntotal time ${(System.nanoTime() - t0) / 1e9}%.0fs")
            return
        }

        if (mode == "combined") {
            runCombined(nGames, epochs, hidden, lr, parallel, sims, perSeat)
            println(f"\ntotal time ${(System.nanoTime() - t0) / 1e9}%.0fs")
            return
        }

        if (mode == "replaygame") {
            // replaygame <bootGames> <bootEpochs> <hidden> [par] [lr] [sims] [gamesPerSeat] [outDir]
            //   Bootstrap both heads from the bots (same as self-play iter-0), then play
            //   `gamesPerSeat` LOGGED brain-vs-3-bots games in EACH seat, pick the best
            //   brain game, and write its replay trace (action-strings + blank + HTML log)
            //   to `outDir` for build-replay.py. No net is persisted anywhere else, so this
            //   is the only way to get a watchable brain game onto disk.
            val gamesPerSeat = intArg(a, 6, 4)
            val outDir = if (a.length > 7) a(7) else "replay-traces"
            runReplayGame(nGames, epochs, hidden, lr, parallel, sims, gamesPerSeat, outDir)
            println(f"\ntotal time ${(System.nanoTime() - t0) / 1e9}%.0fs")
            return
        }

        if (mode == "stalltrace") {
            runStallTrace(nGames, epochs, hidden, lr, parallel, sims)
            println(f"\ntotal time ${(System.nanoTime() - t0) / 1e9}%.0fs")
            return
        }

        val (model, finalTest, randomBaseline) = trainClone(nGames, epochs, hidden, lr, parallel)

        if (mode == "arena") {
            println(f"\n=== ARENA: cloned policy vs the hand-tuned bots (sims=$sims, $perSeat/seat) ===")

            // 1) GREEDY clone — NO search, just the net's top move. The honest test of
            //    what behavior cloning alone bought us.
            println("\n-- greedy clone (no search) --")
            val gPer = Arena.evaluatePerSeatBrain(() => new GreedyPolicy(model), perSeat)
            reportPerSeat(gPer)

            // 2) PUCT-MCTS — policy as prior, no value net (leaf value 0.5 + real
            //    terminal outcomes). Tests whether lookahead on top of the prior beats
            //    the bots where the value-only MCTS went 0%.
            println(f"\n-- PUCT-MCTS (policy prior, sims=$sims) --")
            val mPer = Arena.evaluatePerSeatBrain(
                () => new MCTSPolicy(sims = sims, leaf = PolicyValueEval(model, null)), perSeat)
            reportPerSeat(mPer)
        }

        println(f"\ntotal time ${(System.nanoTime() - t0) / 1e9}%.0fs")
    }

    /** Collect the bot corpus, train the policy head, print the per-epoch move-match,
     *  and return (trained model, final held-out match %, random baseline %). */
    def trainClone(nGames : Int, epochs : Int, hidden : Int, lr : Double, parallel : Boolean)
        : (PolicyModel, Double, Double) = {
        val tc = System.nanoTime()
        val examples = playPolicyBatch(nGames, parallel)
        val playSecs = (System.nanoTime() - tc) / 1e9

        val all = examples.toArray
        val nTest = math.max(1, (all.length * 0.15).toInt)
        val test  = all.drop(all.length - nTest)
        val train = all.take(all.length - nTest)
        val avgK = all.map(_.actions.length).sum.toDouble / all.length
        val randomBaseline = 100.0 * all.map(e => 1.0 / e.actions.length).sum / all.length
        println(f"corpus: ${all.length}%d decisions from $nGames games in ${playSecs}%.0fs " +
                f"(avg ${avgK}%.1f candidates/decision) | train=${train.length} test=$nTest")
        println(f"random-guess move-match baseline: ${randomBaseline}%.1f%%  (i.e. avg 1/K)\n")

        val model = PolicyModel.initial(Features.dim, ActionFeatures.dim, hidden)
        println(s"model: ${model.describe}\n")
        val rng = new scala.util.Random(12345L)

        println(f"  epoch | train-match | test-match | (baseline ${randomBaseline}%.1f%%)")
        var e = 0
        while (e < epochs) {
            val order = rng.shuffle(train.indices.toList).toArray
            var k = 0
            while (k < order.length) {
                val ex = train(order(k)); model.trainDecision(ex.state, ex.actions, ex.chosen, lr); k += 1
            }
            println(f"  ${e + 1}%5d | ${matchAccuracy(model, train)}%9.1f%% | ${matchAccuracy(model, test)}%8.1f%% |")
            e += 1
        }
        val finalTest = matchAccuracy(model, test)
        println(f"\nFINAL held-out move-match: ${finalTest}%.1f%%  vs random ${randomBaseline}%.1f%%  " +
                f"(lift +${finalTest - randomBaseline}%.1f points)")
        (model, finalTest, randomBaseline)
    }

    /**
     * COMBINED two-headed AlphaZero brain. One pass of bot games feeds BOTH heads:
     *   - the POLICY net learns which move to make (behavior-clone the bot's pick), and
     *   - the VALUE net learns how good a position is, labelled by PURE WIN/LOSS so it
     *     SELF-OPTIMIZES how much each intermediate goal (spellbooks, doom, gates, …)
     *     is worth — the weights are discovered from real outcomes, not hand-set.
     * Then PUCT-MCTS runs with the policy as move-prior AND the value net at the leaf:
     * "move like a winner" + "steer toward states that actually win".
     */
    def runCombined(nGames : Int, epochs : Int, hidden : Int, lr : Double,
                    parallel : Boolean, sims : Int, perSeat : Int) : Unit = {
        // --- collect BOTH corpora in one pass of bot games -------------------------
        val tc = System.nanoTime()
        val games = collectBoth(nGames, parallel)
        val polAll = games.flatMap(_._1).toArray
        val valAll = games.flatMap(_._2).toArray
        val playSecs = (System.nanoTime() - tc) / 1e9

        val nPolTest = math.max(1, (polAll.length * 0.15).toInt)
        val polTest  = polAll.drop(polAll.length - nPolTest)
        val polTrain = polAll.take(polAll.length - nPolTest)
        val randomBaseline = 100.0 * polAll.map(e => 1.0 / e.actions.length).sum / polAll.length
        val wins = valAll.count(_.label >= 0.5)
        println(f"corpus: ${polAll.length}%d move-decisions + ${valAll.length}%d value-states from $nGames games in ${playSecs}%.0fs")
        println(f"value labels: ${wins}%d winning-seat states / ${valAll.length}%d (win/loss ground truth — value net self-tunes goal weights)")
        println(f"random-guess move-match baseline: ${randomBaseline}%.1f%%\n")

        // --- train the POLICY head (move-picker) -----------------------------------
        val policy = PolicyModel.initial(Features.dim, ActionFeatures.dim, hidden)
        val rng = new scala.util.Random(12345L)
        println("-- training POLICY head (which move) --")
        println(f"  epoch | train-match | test-match | (baseline ${randomBaseline}%.1f%%)")
        var e = 0
        while (e < epochs) {
            val order = rng.shuffle(polTrain.indices.toList).toArray
            var k = 0
            while (k < order.length) { val ex = polTrain(order(k)); policy.trainDecision(ex.state, ex.actions, ex.chosen, lr); k += 1 }
            println(f"  ${e + 1}%5d | ${matchAccuracy(policy, polTrain)}%9.1f%% | ${matchAccuracy(policy, polTest)}%8.1f%% |")
            e += 1
        }
        println(f"  policy held-out move-match: ${matchAccuracy(policy, polTest)}%.1f%%\n")

        // --- train the VALUE head (how good a position, weights self-tuned) --------
        val value = MLPModel.initial(Features.dim, hidden)
        println("-- training VALUE head (win probability; goal weights learned from outcomes) --")
        val vEpochs = math.max(epochs, 6)
        var ve = 0
        while (ve < vEpochs) {
            val before = SelfPlay.logLoss(value, valAll)
            val order = rng.shuffle(valAll.indices.toList).toArray
            var k = 0
            while (k < order.length) { val ex = valAll(order(k)); value.train(ex.features, ex.label, lr); k += 1 }
            val after = SelfPlay.logLoss(value, valAll)
            println(f"  epoch ${ve + 1}%2d | win-call confidence ${confidencePct(before)}%.0f%% -> ${confidencePct(after)}%.0f%%")
            ve += 1
        }
        println()

        // --- ARENA: the two heads together, vs the bots ----------------------------
        println(f"=== ARENA: COMBINED brain (policy prior + value leaf) vs bots (sims=$sims, $perSeat/seat) ===")
        val per = Arena.evaluatePerSeatBrain(
            () => new MCTSPolicy(sims = sims, leaf = PolicyValueEval(policy, value)), perSeat)
        reportPerSeat(per)
    }

    /** Play arena games (brain vs bots) and collect training examples from brain's decisions.
     *  Each game has brain in ONE seat, bots in others. Games distributed across all 4 seats. */
    /**
     * RL ARENA GAME COLLECTION: brain plays vs bots using policy sampling (not MCTS).
     * Records trajectory, calculates advantages from game outcome.
     */
    def collectRLArenaGames(policy : PolicyModel, value : MLPModel, nGames : Int, iterNum : Int, maxDecisions : Int = 8000) : Seq[(Seq[PolicyExample], Seq[Example], Double, Faction)] = {
        val seats = SelfPlay.brainSeats.toArray
        val sims = {
            val e = System.getenv("CW_SIMS")
            if (e == null || e.trim.isEmpty) 640
            else try math.max(1, e.trim.toInt) catch { case _ : NumberFormatException => 640 }
        }

        // Get run tag and iteration for trace file naming
        val runTag = sys.env.getOrElse("CW_RUNTAG", "UNKNOWN")
        val traceDir = sys.env.get("CW_SAVE_TRACES").map(_ => "/Users/gremus/cthulhu-wars-mcts-prototype/arena-traces")

        // Load early termination thresholds
        val earlyTermThresholds = EarlyTermination.loadThresholds()

        // Per-faction game counters for sequential numbering - resume from existing traces
        val factionGameNum = scala.collection.mutable.Map[Faction, Int]()
        traceDir match {
            case Some(dir) =>
                // Count existing trace files to resume numbering
                val traceFiles = new java.io.File(dir).listFiles()
                if (traceFiles != null) {
                    seats.foreach { seat =>
                        val pattern = s"arena-$runTag-iter$iterNum-${seat.short.toLowerCase}-game".r
                        val count = traceFiles.count(f => pattern.findFirstIn(f.getName).isDefined)
                        factionGameNum(seat) = count
                        if (count > 0) println(f"  Resuming ${seat.short} from game ${count + 1}")
                    }
                }
            case None =>
                seats.foreach { seat => factionGameNum(seat) = 0 }
        }

        def one(i : Int) : (Seq[PolicyExample], Seq[Example], Double, Faction) = {
            val t0 = System.nanoTime()
            val brainSeat = seats(i % seats.length)

            // Increment faction counter for sequential numbering
            factionGameNum(brainSeat) += 1
            val factionGameNumber = factionGameNum(brainSeat)

            val g = SelfPlay.newGame()

            case class Step(state : Array[Double], actions : Array[Array[Double]], chosen : Int, qValues : Array[Double], qChosen : Double, qMean : Double)
            val trajectory = ArrayBuffer[Step]()
            val vals = ArrayBuffer[Example]()
            val traj = new Trajectory(g.setup)

            // MCTS policy with Q-value capture
            val brain = new MCTSPolicy(sims = sims, leaf = PolicyValueEval(policy, value))
            val breaker = new CycleBreaker()

            val recording = new DecisionPolicy {
                def decide(game : Game, faction : Faction, actions : $[Action]) : Action = {
                    traj.observe(game)
                    if (faction == brainSeat) {
                        // Record value estimate
                        val stateVec = Features.of(game, faction)
                        vals += new Example(stateVec, faction)

                        // Brain decides using MCTS (cycle breaker: see Engine.scala CycleBreaker)
                        val chosen = breaker(game, faction, actions, brain.decide(game, faction, actions))

                        // Extract Q-values from MCTS root node if multi-action decision
                        if (actions.num > 1 && brain.lastRootNode != null) {
                            val root = brain.lastRootNode
                            val acts = actions.toArray
                            val actVecs = acts.map(a => ActionFeatures.of(game, faction, a))
                            val chosenIdx = acts.indexOf(chosen)

                            // Extract Q-values: Q(i) = childW(i) / childN(i)
                            val qValues = new Array[Double](root.nChildren)
                            var qSum = 0.0
                            var i = 0
                            while (i < root.nChildren) {
                                val q = if (root.childN(i) > 0) root.childW(i) / root.childN(i) else 0.0
                                qValues(i) = q
                                qSum += q
                                i += 1
                            }
                            val qMean = qSum / root.nChildren
                            val qChosen = if (chosenIdx >= 0 && chosenIdx < qValues.length) qValues(chosenIdx) else qMean

                            trajectory += Step(stateVec, actVecs, chosenIdx, qValues, qChosen, qMean)
                        }

                        chosen
                    } else {
                        BotPolicy.decide(game, faction, actions)
                    }
                }
            }

            val s0 = Engine.start(g)
            val adaptiveConfig = AdaptiveRollout.loadConfig()
            val (winners, wasKilled, killReason, actionCount, actions, undoCount) = AdaptiveRollout.rolloutWithAdaptiveUndo(
                g, s0, recording, brainSeat, traj, earlyTermThresholds, adaptiveConfig, maxDecisions)

            // Handle killed games
            if (wasKilled) {
                traceDir.foreach { dir =>
                    EarlyTermination.writeKilledTrace(dir, runTag, iterNum, brainSeat, i+1, g, actionCount,
                        killReason.getOrElse("Unknown reason"), traj, actions)
                }

                val elapsed = (System.nanoTime() - t0) / 1e9
                println(f"  game ${i+1}/$nGames KILLED: ${brainSeat.short} doom=${g.players(brainSeat).doom} actions=$actionCount reason=${killReason.getOrElse("unknown")} (${elapsed}%.0fs)")

                // Return empty collections with special marker score -1.0 to indicate killed game
                return ($(), $(), -1.0, brainSeat)
            }

            // Calculate game score for labeling
            val shaping = traj.score(g)
            val brainShaping = shaping.getOrElse(brainSeat, 0.0)
            val gameScore = Outcome.valueShaped(g, winners, brainSeat, brainShaping)

            val pol = ArrayBuffer[PolicyExample]()
            trajectory.foreach { step =>
                // ADVANTAGE = improvement from this decision based on MCTS evaluation
                // Q(chosen action) - mean Q across all actions
                val advantage = step.qChosen - step.qMean
                val ex = new PolicyExample(step.state, step.actions, step.chosen)
                ex.advantage = advantage
                ex.gameScore = gameScore
                pol += ex
            }

            vals.foreach(e => e.label = gameScore)

            // Save FULL trace immediately after game completes (R40+ format)
            traceDir.foreach { dir =>
                val brainWon = winners.contains(brainSeat)
                val brainDoom = g.players(brainSeat).doom
                val brainSBs = g.players(brainSeat).spellbooks.num
                val brainAPs = g.turn

                // Serialize full action sequence
                val serializer = new Serialize(g)
                val actionLines = actions.map(serializer.write)

                val pw = new java.io.PrintWriter(new java.io.File(s"$dir/arena-$runTag-iter$iterNum-${brainSeat.short.toLowerCase}-game${factionGameNumber}-d$brainDoom.txt"))

                // Write full action log first (like R39 format)
                actionLines.foreach(pw.println)
                pw.println()
                pw.println()

                // Then write metadata summary at end
                pw.println(f"Brain seat: ${brainSeat.short}")
                // WIN only on a real GameOver naming the brain (the engine applies the
                // all-6-spellbooks rule); a game cut off at the decision cap is UNFINISHED,
                // never folded into LOSS. Seating recorded for per-opponent/tribe evaluation.
                val finished = g.continue match { case GameOver(_) => true case _ => false }
                pw.println(f"Result: ${if (brainWon) "WIN" else if (finished) "LOSS" else "UNFINISHED"}")
                pw.println(f"Winners: ${winners.map(_.short).mkString(",")}")
                pw.println(f"Seating: ${g.setup.map(_.short).mkString("/")}")
                pw.println(f"AllSpellbooks: ${g.players(brainSeat).hasAllSB}")
                pw.println(f"Doom: $brainDoom")
                pw.println(f"Spellbooks: $brainSBs")
                pw.println(f"Action Phases: $brainAPs")
                pw.println(f"Score (0-1): $gameScore%.3f")
                pw.println(f"Adaptive undos: $undoCount")
                pw.println(f"Shaping breakdown: ${shaping.map { case (f, v) => f"${f.short}=$v%.2f" }.mkString(", ")}")

                // Add all-faction doom data for placement calculation
                val allDoom = g.setup.map(f => (f, g.players(f).doom)).sortBy(-_._2)
                val allDoomStr = allDoom.map { case (f, d) => f"${f.short}=$d" }.mkString(" ")
                pw.println(f"ALL_DOOM=$allDoomStr")
                pw.println(f"FINAL_SCORE=$gameScore%.3f")

                pw.close()
            }

            val elapsed = (System.nanoTime() - t0) / 1e9
            val undoStr = if (undoCount > 0) f" undos=$undoCount" else ""
            println(f"  game ${i+1}/$nGames complete: ${brainSeat.short} game#$factionGameNumber score=$gameScore%.3f doom=${g.players(brainSeat).doom}$undoStr (${elapsed}%.0fs)")

            (pol.toSeq, vals.toSeq, gameScore, brainSeat)
        }

        val results = ArrayBuffer[(Seq[PolicyExample], Seq[Example], Double, Faction)]()
        var i = 0
        while (i < nGames) {
            val result = one(i)
            // Filter out killed games (marked with score -1.0)
            if (result._3 >= 0.0) {
                results += result
            }
            i += 1
        }
        results.toList
    }

    def collectArenaGames(policy : PolicyModel, value : MLPModel, sims : Int,
                          nGames : Int, parallel : Boolean, maxDecisions : Int = 8000) : Seq[(Seq[PolicyExample], Seq[Example], Double)] = {
        val seats = SelfPlay.brainSeats.toArray

        def one(i : Int) : (Seq[PolicyExample], Seq[Example], Double) = {
            val brainSeat = seats(i % seats.length)
            val g = SelfPlay.newGame()
            val pol = ArrayBuffer[PolicyExample]()
            val vals = ArrayBuffer[Example]()

            // VISIT DISTRIBUTION RECORDING: capture MCTS visit counts for policy improvement.
            // This is the AlphaGo missing piece — train toward what MCTS learned, not just final pick.
            val recorder = ArrayBuffer[PolicyTarget]()
            val brain = new MCTSPolicy(sims = sims, leaf = PolicyValueEval(policy, value))
            brain.recorder = recorder   // enable visit distribution capture
            val trajectory = new Trajectory(g.setup)

            // Recording wrapper captures brain's decisions for training
            val recording = new DecisionPolicy {
                def decide(game : Game, faction : Faction, actions : $[Action]) : Action = {
                    trajectory.observe(game)
                    val chosen = if (faction == brainSeat) {
                        // Brain's turn - record it (visit distribution captured by brain.recorder)
                        vals += new Example(Features.of(game, faction), faction)
                        brain.decide(game, faction, actions)
                    } else {
                        // Bot's turn
                        BotPolicy.decide(game, faction, actions)
                    }
                    chosen
                }
            }

            val s0 = Engine.start(g)
            val (winners, _) = Engine.rolloutCapped(g, s0, recording, maxDecisions, throwOnCap = false)

            // Convert recorder's PolicyTargets to PolicyExamples with SOFT TARGETS (visit distribution).
            // This teaches policy to match what MCTS learned, providing negative reinforcement for bad moves.
            recorder.foreach { pt =>
                pol += new PolicyExample(pt.state, pt.actions, -1, pt.visits)  // chosen=-1 signals soft-only
            }

            // Value labels using REWARD SCORE, not just win/loss
            val shaping = trajectory.score(g)
            val brainShaping = shaping.getOrElse(brainSeat, 0.0)
            val gameScore = Outcome.valueShaped(g, winners, brainSeat, brainShaping)
            vals.foreach(e => e.label = Outcome.valueShaped(g, winners, e.faction, shaping.getOrElse(e.faction, 0.0)))

            // SCORE-WEIGHTED TRAINING: stamp game score onto all PolicyExamples from this game
            pol.foreach(ex => ex.gameScore = gameScore)

            (pol.toSeq, vals.toSeq, gameScore)
        }

        if (parallel) {
            import scala.collection.parallel.CollectionConverters._
            (0 until nGames).par.map(one).toList
        } else (0 until nGames).map(one).toList
    }

    /**
     * ITERATIVE ARENA TRAINING — continuous improvement via arena games.
     *
     * Bootstrap from bot games, then iteratively:
     *   1. Play arena games (brain vs bots) with full trace saving
     *   2. Collect training examples from those arena games
     *   3. Train both heads on the arena corpus
     *   4. Evaluate and report progress
     *   5. Repeat for N iterations
     */
    def runIterativeArena(bootGames : Int, bootEpochs : Int, hidden : Int, lr : Double,
                          parallel : Boolean, sims : Int, perSeat : Int,
                          iters : Int, gamesPerIter : Int, runTag : String = null) : Unit = {
        // Read run tag dynamically from file or env - allows mid-run renumbering
        def effectiveRunTag : String = if (runTag != null) runTag else currentRunTag("R28")

        // CONFIGURABLE DECISION CAP (user 2026-09-26): curriculum training needs faster iteration
        // Default 4000 (was 8000 in R39). Configurable via CW_MAX_DECISIONS env var.
        val maxDecisions = sys.env.get("CW_MAX_DECISIONS").flatMap(s =>
            try Some(s.toInt) catch { case _: Exception => None }
        ).getOrElse(4000)  // R39 used 8000; default changed to 4000 for curriculum training

        println("========== ITERATIVE ARENA TRAINING ==========")
        println(f"Target: $iters arena iterations of $gamesPerIter games (sims=$sims, maxDecisions=$maxDecisions)\n")

        // --- CHECK FOR CHECKPOINT FIRST (to skip bootstrap if resuming) -----
        val forceFresh = sys.env.get("CW_FRESH").exists(v => v == "1" || v.equalsIgnoreCase("true"))
        var warmStarted = false
        var startIter = 1

        // BOOTSTRAP REUSE: if we have an iter 0 checkpoint with score >= 0.65, reuse it
        // Bootstrap variance is huge (0.499 to 0.802) - if we lucked into a good one, keep it
        val bootstrapReuseThreshold = 0.65
        var shouldBootstrap = forceFresh || !Checkpoint.exists

        if (!shouldBootstrap && Checkpoint.exists) {
            // Check if checkpoint is compatible before skipping bootstrap
            (Checkpoint.loadPolicy(Features.dim, ActionFeatures.dim, hidden), Checkpoint.loadValue(Features.dim, hidden)) match {
                case (Some(_), Some(_)) =>
                    val tagMatch = """tag=([^ ]+)""".r.findFirstMatchIn(Checkpoint.metaLine)
                    val checkpointTag = tagMatch.map(_.group(1)).getOrElse("")
                    if (checkpointTag == effectiveRunTag) {
                        val iterMatch = """iter=(\d+)""".r.findFirstMatchIn(Checkpoint.metaLine)
                        val scoreMatch = """bestgame=([0-9.]+)""".r.findFirstMatchIn(Checkpoint.metaLine)
                        val checkpointIter = iterMatch.map(_.group(1).toInt).getOrElse(0)
                        val checkpointScore = scoreMatch.map(_.group(1).toDouble).getOrElse(0.0)

                        if (checkpointIter == 0 && checkpointScore >= bootstrapReuseThreshold) {
                            println(f"REUSING iter 0 bootstrap (score=$checkpointScore%.3f >= $bootstrapReuseThreshold%.2f) - saves ~70 minutes\n")
                            shouldBootstrap = false
                            startIter = 1
                        } else if (checkpointIter > 0) {
                            startIter = checkpointIter + 1
                            println(f"RESUMING from checkpoint [$checkpointTag iter $startIter%d] - skipping bootstrap\n")
                            shouldBootstrap = false
                        } else {
                            println(f"Iter 0 checkpoint exists but score=$checkpointScore%.3f < $bootstrapReuseThreshold%.2f - re-bootstrapping for better baseline\n")
                            shouldBootstrap = true
                        }
                    }
                case _ =>
                    println("Checkpoint incompatible - will bootstrap\n")
            }
        }

        // --- BOOTSTRAP (only if starting fresh) ------------------------------
        val policy = PolicyModel.initial(Features.dim, ActionFeatures.dim, hidden)
        val value  = MLPModel.initial(Features.dim, hidden)
        val rng = new scala.util.Random(12345L)

        // BOOTSTRAP CORPUS SAVED FOR MIXING with arena examples (prevent catastrophic forgetting)
        var bootstrapPolicyExamples = Array[PolicyExample]()
        var bootstrapValueExamples = Array[Example]()

        if (shouldBootstrap) {
            import java.io._
            println(f"COLD START - bootstrap from $bootGames bot-vs-bot games (sequential with immediate disk write)\n")
            println(f"  BOT IMITATION MODE: brain learns by watching hand-tuned bots win\n")
            val tb = System.nanoTime()
            val (tempDir, polCount, valCount) = collectBothIncremental(bootGames, false)
            println(f"RL bootstrap corpus: $polCount%d policy + $valCount%d value examples from $bootGames games in ${(System.nanoTime() - tb) / 1e9}%.0fs")
            println(f"  training from disk - never loading all examples into RAM\n")

            // STREAM training from disk - read, train, discard. Repeat for each epoch.
            // Bootstrap policy head with SUPERVISED LEARNING from bot decisions (6 epochs)
            var e = 0
            while (e < bootEpochs) {
                val polIn = new ObjectInputStream(new BufferedInputStream(new FileInputStream(s"$tempDir/policy.dat")))
                var p = 0
                while (p < polCount) {
                    val ex = polIn.readObject().asInstanceOf[PolicyExample]
                    // Supervised learning: imitate the bot's chosen action
                    policy.trainDecision(ex.state, ex.actions, ex.chosen, lr)
                    p += 1
                }
                polIn.close()
                println(f"  policy epoch ${e + 1}/$bootEpochs done (supervised imitation)")
                // Save checkpoint after each policy epoch
                Checkpoint.saveCurrent(policy, value, -1, 0.0, 0.0, s"${effectiveRunTag}_boot_pol${e+1}")
                // Also save timestamped backup (never overwritten)
                val backupDir = s"/Users/gremus/cthulhu-wars-mcts-prototype/checkpoints/bootstrap_backups"
                new java.io.File(backupDir).mkdirs()
                Checkpoint.saveToDir(s"$backupDir/${effectiveRunTag}_boot_pol${e+1}", policy, value, -1, 0.0, 0.0, s"${effectiveRunTag}_boot_pol${e+1}")
                e += 1
            }

            // Bootstrap value head (6 epochs)
            var ve = 0
            val valEpochs = math.max(bootEpochs, 6)
            while (ve < valEpochs) {
                val valIn = new ObjectInputStream(new BufferedInputStream(new FileInputStream(s"$tempDir/value.dat")))
                var v = 0
                while (v < valCount) {
                    val ex = valIn.readObject().asInstanceOf[Example]
                    value.train(ex.features, ex.label, lr)
                    v += 1
                }
                valIn.close()
                println(f"  value epoch ${ve + 1}/$valEpochs done")
                // Save checkpoint after each value epoch
                Checkpoint.saveCurrent(policy, value, -1, 0.0, 0.0, s"${effectiveRunTag}_boot_val${ve+1}")
                // Also save timestamped backup (never overwritten)
                val backupDir = s"/Users/gremus/cthulhu-wars-mcts-prototype/checkpoints/bootstrap_backups"
                new java.io.File(backupDir).mkdirs()
                Checkpoint.saveToDir(s"$backupDir/${effectiveRunTag}_boot_val${ve+1}", policy, value, -1, 0.0, 0.0, s"${effectiveRunTag}_boot_val${ve+1}")
                ve += 1
            }

            // Sample 10% for mixing - load only sample into RAM
            println(f"\n  sampling 10%% of bootstrap for mixing (keeps heap under 3GB)...")
            val samplePct = 0.10
            val sampleSize = math.max(10000, (polCount * samplePct).toInt)
            val sampledIndices = rng.shuffle((0 until polCount).toList).take(sampleSize).toSet

            val polIn = new ObjectInputStream(new BufferedInputStream(new FileInputStream(s"$tempDir/policy.dat")))
            val valIn = new ObjectInputStream(new BufferedInputStream(new FileInputStream(s"$tempDir/value.dat")))
            val polSample = scala.collection.mutable.ArrayBuffer[PolicyExample]()
            val valSample = scala.collection.mutable.ArrayBuffer[Example]()

            var idx = 0
            while (idx < polCount) {
                val pex = polIn.readObject().asInstanceOf[PolicyExample]
                val vex = valIn.readObject().asInstanceOf[Example]
                if (sampledIndices.contains(idx)) {
                    polSample += pex
                    valSample += vex
                }
                idx += 1
            }
            polIn.close()
            valIn.close()

            bootstrapPolicyExamples = polSample.toArray
            bootstrapValueExamples = valSample.toArray

            // Clean up temp files
            new File(s"$tempDir/policy.dat").delete()
            new File(s"$tempDir/value.dat").delete()

            println(f"  bootstrapped: ${bootstrapPolicyExamples.length}%d examples sampled for mixing\n")
        }

        // --- LOAD CHECKPOINT (if not resuming, already checked above) ---
        if (!warmStarted && !forceFresh && Checkpoint.exists) {
            (Checkpoint.loadPolicy(Features.dim, ActionFeatures.dim, hidden), Checkpoint.loadValue(Features.dim, hidden)) match {
                case (Some(p), Some(v)) =>
                    policy.adopt(p); value.adopt(v); warmStarted = true
                    println(f"Loaded checkpoint [${Checkpoint.metaLine}]\n")
                case _ =>
                    println("Checkpoint incompatible\n")
            }
        }

        // --- Baseline arena before any arena training (skip if starting from iter 1+) ---
        val (winRate0, maxGameScore0) = if (startIter == 0) {
            println("-- arena @ iter 0 (bootstrap only) --")
            val (per0, maxGS0) = Arena.evaluatePerSeatBrainWithTraces(
                () => new MCTSPolicy(sims = sims, leaf = PolicyValueEval(policy, value)), perSeat, f"${effectiveRunTag}-iter0")
            reportPerSeat(per0)
            println()

            // Compute iter 0 win rate
            val totalWins0 = per0.values.map(_.brainWins).sum
            val totalGames0 = per0.values.map(_.games).sum
            val wr0 = if (totalGames0 > 0) totalWins0.toDouble / totalGames0 else 0.0

            // SAVE ITER 0 CHECKPOINT (bootstrap baseline)
            if (!warmStarted) {
                Checkpoint.save(policy, value, 0, wr0, maxGS0, effectiveRunTag)
                println(f"  SAVED iter 0 checkpoint: WR=$wr0%.3f game=$maxGS0%.3f")
            }
            (wr0, maxGS0)
        } else {
            println(f"-- Starting from iter $startIter%d, skipping iter 0 baseline --")
            (0.0, 0.0)
        }

        // --- ITERATIVE ARENA LOOP -------------------------------------------
        var bestScore = if (warmStarted) Checkpoint.savedScore.getOrElse(0.0) else winRate0
        var bestGameScore = if (warmStarted) Checkpoint.savedBestGame.getOrElse(0.0) else maxGameScore0

        // R39 QUALITY FILTERING: Track median score per faction for filtering
        val medianPerFaction = scala.collection.mutable.Map[Faction, Double](
            GC -> 0.0,
            BG -> 0.0,
            YS -> 0.0,
            CC -> 0.0
        )

        var i = startIter
        while (i <= iters) {
            val t0 = System.nanoTime()
            // Apply dynamic iteration offset for mid-run renumbering
            val iterOffset = currentIterOffset()
            val effectiveIter = i + iterOffset
            println(f"iter $effectiveIter%d | arena $gamesPerIter games")

            // WEIGHTED CORPUS TRAINING (iter 2+): Load previous iteration traces and include in training
            // DISABLED: LearnFromUser.examplesFrom causes infinite loop on saved traces
            val prevIterExamples = if (false && effectiveIter == 2) {
                println(f"\n==== WEIGHTED CORPUS: Loading iter 1 traces ====")
                val traceDir = "/Users/gremus/cthulhu-wars-mcts-prototype/arena-traces"
                val iter1Files = new java.io.File(traceDir).listFiles()
                    .filter(f => f.getName.matches("arena-R40-iter1-.*\\.txt") && f.length() > 50000)
                    .sortBy(_.getName)

                println(f"Found ${iter1Files.length} iter1 trace files")

                val iter1Examples = scala.collection.mutable.ArrayBuffer[(Seq[PolicyExample], Seq[Example], Double, Faction)]()
                var loaded = 0

                iter1Files.foreach { f =>
                    try {
                        val lines = scala.io.Source.fromFile(f).getLines().toSeq
                        // Extract score from FINAL_SCORE line
                        val scoreLine = lines.find(_.startsWith("FINAL_SCORE="))
                        val gameScore = scoreLine.map(_.split("=")(1).toDouble).getOrElse(0.5)

                        // Extract action lines for LearnFromUser
                        val actionLines = lines.filter { line =>
                            val trimmed = line.trim
                            !trimmed.isEmpty && !trimmed.startsWith("<") &&
                            !trimmed.startsWith("FINAL_SCORE") && !trimmed.startsWith("BREAKDOWN") &&
                            trimmed.contains("Action")
                        }

                        if (actionLines.nonEmpty) {
                            val (examples, winners) = LearnFromUser.examplesFrom(actionLines)
                            // Convert Examples to PolicyExample format (empty policy training for now, focus on value)
                            val polExamples = Seq[PolicyExample]()  // Skip policy for trace-loaded games
                            iter1Examples += ((polExamples, examples, gameScore, GC))  // Faction doesn't matter for aggregation
                            loaded += 1
                            if (loaded % 100 == 0) print(f"  loaded $loaded iter1 games\r")
                        }
                    } catch {
                        case e : Exception =>
                            println(f"  WARNING: Failed to load ${f.getName}: ${e.getMessage}")
                    }
                }

                println(f"\n  loaded $loaded iter1 games with ${iter1Examples.map(_._2.length).sum} value examples")
                println(f"  iter1 score range: ${iter1Examples.map(_._3).min}%.3f to ${iter1Examples.map(_._3).max}%.3f")
                iter1Examples.toSeq
            } else {
                Seq.empty
            }

            // Play arena games
            val arenaGames = collectRLArenaGames(policy, value, gamesPerIter, effectiveIter, maxDecisions)

            // R39 QUALITY FILTERING: Faction-specific filtering to prevent catastrophic forgetting
            // Only train on successful games - bad games teach bad habits
            val allGameScores = arenaGames.map(_._3)
            val avgScore = if (allGameScores.nonEmpty) allGameScores.sum / allGameScores.length else 0.0

            // Group games by faction
            val gamesByFaction = arenaGames.groupBy(_._4)

            // Apply filtering rules based on iteration
            val filteredGames = if (i == startIter) {
                // ITER 0: Keep top game + games within 75% of top score per faction
                // This builds initial baseline corpus from successful games
                gamesByFaction.flatMap { case (faction, games) =>
                    val scores = games.map(_._3).sorted
                    val best = scores.max
                    val threshold = best * 0.75  // 75% of best
                    val kept = games.filter(_._3 >= threshold)

                    // Calculate and store median for this faction
                    val median = if (scores.nonEmpty) scores(scores.length / 2) else 0.0
                    medianPerFaction(faction) = median

                    println(f"    ${faction.short}: best=$best%.3f, median=$median%.3f, threshold=$threshold%.3f, kept ${kept.length}/${games.length}")
                    kept
                }.toSeq
            } else {
                // ITER 1+: Top 50% IF median improves, else only games > previous median
                // Prevents training on degraded iterations while keeping corpus flowing
                gamesByFaction.flatMap { case (faction, games) =>
                    val scores = games.map(_._3).sorted
                    val currentMedian = if (scores.nonEmpty) scores(scores.length / 2) else 0.0
                    val previousMedian = medianPerFaction(faction)

                    val kept = if (currentMedian > previousMedian) {
                        // Median improved: keep top 50%
                        val top50Threshold = scores(scores.length / 2)
                        val filtered = games.filter(_._3 >= top50Threshold)
                        medianPerFaction(faction) = currentMedian  // Update median
                        println(f"    ${faction.short}: median improved $previousMedian%.3f -> $currentMedian%.3f, keeping top 50%% (>=$top50Threshold%.3f): ${filtered.length}/${games.length}")
                        filtered
                    } else {
                        // Median degraded: only keep games above previous median
                        val filtered = games.filter(_._3 > previousMedian)
                        println(f"    ${faction.short}: median degraded $previousMedian%.3f -> $currentMedian%.3f, keeping only > prev median: ${filtered.length}/${games.length}")
                        filtered
                    }

                    kept
                }.toSeq
            }

            // Extract examples only from filtered games
            val arenaPolExamples = filteredGames.flatMap(_._1)
            val arenaValExamples = filteredGames.flatMap(_._2)

            // Extract iter1 examples if loaded
            val iter1ValExamples = prevIterExamples.flatMap(_._2)

            // MIX BOOTSTRAP + ARENA + ITER1: bot examples + arena examples + previous iteration examples
            // For iter 2+: include previous iteration games in the corpus with proper weighting
            val polExamples = if (prevIterExamples.nonEmpty) {
                println(f"  WEIGHTED CORPUS: mixing ${bootstrapPolicyExamples.length} bot + ${arenaPolExamples.length} arena + ${iter1ValExamples.length} iter1 examples")
                // Mix: bootstrap (1x) + arena (4x) + iter1 (2x) for balanced learning
                (bootstrapPolicyExamples ++ arenaPolExamples ++ arenaPolExamples ++ arenaPolExamples ++ arenaPolExamples).toArray
            } else {
                // Original mixing: 80% bot examples + 20% arena examples
                (bootstrapPolicyExamples ++ arenaPolExamples ++ arenaPolExamples ++ arenaPolExamples ++ arenaPolExamples).toArray
            }

            val valExamples = if (prevIterExamples.nonEmpty) {
                // Mix value examples: bootstrap + arena + iter1
                (bootstrapValueExamples ++ arenaValExamples ++ arenaValExamples ++ arenaValExamples ++ arenaValExamples ++ iter1ValExamples ++ iter1ValExamples).toArray
            } else {
                (bootstrapValueExamples ++ arenaValExamples ++ arenaValExamples ++ arenaValExamples ++ arenaValExamples).toArray
            }

            // ADAPTIVE TRAINING WEIGHTS (user 2026-09-26): Calculate per-iteration mean + std dev,
            // use relative thresholds to ensure ALL games contribute signal (not just top 28%).
            // Games above (mean + 1σ) get positive weight; games below mean get NEGATIVE weight.
            val arenaScores = arenaGames.map(_._3)
            val scoreMean = if (arenaScores.nonEmpty) arenaScores.sum / arenaScores.length else 0.5
            val scoreStdDev = if (arenaScores.length > 1) {
                val variance = arenaScores.map(s => math.pow(s - scoreMean, 2)).sum / (arenaScores.length - 1)
                math.sqrt(variance)
            } else 0.2  // Default if too few games

            val positiveThreshold = scoreMean + scoreStdDev
            println(f"  corpus: ${arenaPolExamples.length}%d arena decisions (${filteredGames.length}/${arenaGames.length} games kept) + ${bootstrapPolicyExamples.length}%d bot decisions mixed 80:20 (avg score=$avgScore%.3f, mean=$scoreMean%.3f, stddev=$scoreStdDev%.3f, threshold=${positiveThreshold}%.3f)")

            if (polExamples.nonEmpty) {
                // POLICY GRADIENT TRAINING with ADAPTIVE WEIGHTS and NEGATIVE REINFORCEMENT
                // Fixes baseline mismatch: old system used 0.5 baseline, actual mean=0.17, ignored 72% of games
                // New system: games above threshold → strong positive, games below mean → negative (scaled by distance)
                val trainingEpochs = sys.env.getOrElse("CW_TRAINING_EPOCHS", "3").toInt
                var ep = 0
                while (ep < trainingEpochs) {
                    val order = rng.shuffle(polExamples.indices.toList).toArray
                    var k = 0
                    while (k < order.length) {
                        val ex = polExamples(order(k))
                        if (!ex.advantage.isNaN) {
                            // ADAPTIVE WEIGHT: relative to iteration mean + 1σ
                            // Above threshold: positive squared weight (stronger the higher)
                            // Between mean and threshold: linear positive weight
                            // Below mean: NEGATIVE weight (stronger the lower) to teach "don't do this"
                            val scoreWeight = if (ex.gameScore >= positiveThreshold) {
                                // Strong positive: square the excess above threshold
                                val excess = (ex.gameScore - positiveThreshold) / scoreStdDev
                                1.0 + math.pow(excess, 2.0)
                            } else if (ex.gameScore >= scoreMean) {
                                // Mild positive: linear from threshold down to mean
                                0.5 + 0.5 * (ex.gameScore - scoreMean) / scoreStdDev
                            } else {
                                // NEGATIVE: square the deficit below mean (more negative the worse)
                                val deficit = (scoreMean - ex.gameScore) / scoreStdDev
                                -math.pow(deficit, 2.0)
                            }

                            policy.trainPolicyGradient(ex.state, ex.actions, ex.chosen, ex.advantage, scoreWeight, lr)
                        } else if (ex.softTarget != null) {
                            // Fall back to supervised (MCTS visit distribution) if no advantage
                            policy.trainDecisionSoft(ex.state, ex.actions, ex.softTarget, lr)
                        } else {
                            // Fall back to hard supervised if neither advantage nor soft target
                            policy.trainDecision(ex.state, ex.actions, ex.chosen, lr)
                        }
                        k += 1
                    }
                    ep += 1
                }

                // Train value on mixed corpus (score weighting less critical for value head)
                var ev = 0
                while (ev < trainingEpochs) {
                    val order = rng.shuffle(valExamples.indices.toList).toArray
                    var k = 0
                    while (k < order.length) { val ex = valExamples(order(k)); value.train(ex.features, ex.label, lr); k += 1 }
                    ev += 1
                }
            } else {
                println(f"  WARNING: No training examples available (bootstrap corpus empty?)")
            }

            // Evaluate current policy vs bots WITH TRACE SAVING
            val (per, maxGameScore) = Arena.evaluatePerSeatBrainWithTraces(
                () => new MCTSPolicy(sims = sims, leaf = PolicyValueEval(policy, value)), perSeat, f"${effectiveRunTag}-iter$effectiveIter%d")
            val elapsed = (System.nanoTime() - t0) / 1e9

            // Compute overall win rate as score
            val totalWins = per.values.map(_.brainWins).sum
            val totalGames = per.values.map(_.games).sum
            val winRate = if (totalGames > 0) totalWins.toDouble / totalGames else 0.0

            print(f"  ")
            reportPerSeat(per)
            println(f"  | ${elapsed}%.0fs")

            // Save current checkpoint every iteration
            Checkpoint.saveCurrent(policy, value, effectiveIter, winRate, maxGameScore, effectiveRunTag)

            // Save EVERY iteration to dated checkpoint directory
            val timestamp = new java.text.SimpleDateFormat("yyyyMMdd_HHmmss").format(new java.util.Date())
            val iterDir = new java.io.File(s"/Users/gremus/cthulhu-wars-mcts-prototype/checkpoints/${effectiveRunTag}_iter${effectiveIter}_${timestamp}")
            iterDir.mkdirs()
            (policy, value) match {
                case (p : PolicyModel, v : MLPModel) =>
                    Checkpoint.saveToDir(iterDir.getAbsolutePath, p, v, effectiveIter, winRate, maxGameScore, effectiveRunTag)
                    println(f"  SAVED iter $effectiveIter checkpoint: WR=$winRate%.3f game=$maxGameScore%.3f -> ${iterDir.getName}")
                case _ =>
            }

            // Championship decision: PRIMARY = win rate, SECONDARY = best game 0-1 score
            val shouldPromote = if (winRate > bestScore) {
                true  // Win rate improved
            } else if (winRate == bestScore && maxGameScore > bestGameScore) {
                true  // Win rate tied (or both 0), but game score improved
            } else {
                false
            }

            // Checkpoint logic: promote or reload
            val shouldReload = if (shouldPromote) {
                println(f"  NEW BEST: WR=$winRate%.3f game=$maxGameScore%.3f (was WR=$bestScore%.3f game=$bestGameScore%.3f) - saving to best.*")
                Checkpoint.save(policy, value, effectiveIter, winRate, maxGameScore, effectiveRunTag)
                bestScore = winRate
                bestGameScore = maxGameScore
                false
            } else {
                println(f"  WR=$winRate%.3f game=$maxGameScore%.3f (best WR=$bestScore%.3f game=$bestGameScore%.3f)")
                println(f"  REJECTING: performance degraded - reloading best checkpoint")
                true
            }

            if (shouldReload) {
                // REJECT DEGRADATION: Reload best checkpoint to prevent catastrophic forgetting
                (Checkpoint.loadPolicy(Features.dim, ActionFeatures.dim, hidden), Checkpoint.loadValue(Features.dim, hidden)) match {
                    case (Some(p), Some(v)) =>
                        policy.adopt(p)
                        value.adopt(v)
                        println(f"  RESTORED: best checkpoint reloaded [${Checkpoint.metaLine}]")
                    case _ =>
                        println(f"  WARNING: failed to reload best checkpoint - continuing with degraded network")
                }
            }

            // Rebuild canonical store and sync to freeddns
            val rebuildScript = "/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/rebuild_and_sync.sh"
            try {
                val pb = new ProcessBuilder("bash", rebuildScript)
                val proc = pb.start()
                val exitCode = proc.waitFor()
                if (exitCode != 0) println(f"  WARNING: rebuild_and_sync.sh failed with exit code $exitCode")
            } catch {
                case e : Exception => println(f"  WARNING: failed to run rebuild_and_sync.sh: ${e.getMessage}")
            }

            // Calculate improvement predictions
            val predScript = "/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/calculate_predictions.py"
            try {
                val pb = new ProcessBuilder("python3", predScript, effectiveRunTag)
                val proc = pb.start()
                val exitCode = proc.waitFor()
                if (exitCode != 0) println(f"  WARNING: calculate_predictions.py failed with exit code $exitCode")
            } catch {
                case e : Exception => println(f"  WARNING: failed to run calculate_predictions.py: ${e.getMessage}")
            }

            i += 1
        }

        println(f"\nFINAL ARENA after $iters iterations:")
        val (perFinal, finalMaxScore) = Arena.evaluatePerSeatBrainWithTraces(
            () => new MCTSPolicy(sims = sims, leaf = PolicyValueEval(policy, value)), perSeat, f"${effectiveRunTag}-final")
        reportPerSeat(perFinal)
        println(f"  Final max game score: $finalMaxScore%.3f")
    }

    /**
     * SELF-PLAY POLICY IMPROVEMENT — the lever that beats the imitation ceiling.
     *
     * Plain English: behavior cloning (the combined run) copies the bots and is capped
     * at their skill — the imitator is right ~61% of the time and never better. This
     * loop instead lets the brain IMPROVE ITSELF:
     *   0. BOOTSTRAP — start both heads from the bots (the proven 61%/92% net), so the
     *      brain begins competent instead of random.
     *   1. PLAY — the brain plays whole games AGAINST ITSELF, and at every move the
     *      MCTS search (looking ahead many sims) works out a BETTER move-distribution
     *      than the raw net first suggested. That sharpened distribution is recorded.
     *   2. LEARN THE MOVE — train the policy net TOWARD the search's distribution (not
     *      toward the bots). Because the search is stronger than the bare net, the net
     *      gets better than it was — the step a pure imitator cannot take.
     *   3. LEARN THE VALUE — relabel every visited state by who actually won the
     *      self-play game and retrain the board-judge, so it self-tunes to the brain's
     *      own improving play.
     *   4. TEST + REPEAT — periodically play the bots to see if the win rate climbs;
     *      the improved net makes the next round of self-play stronger still.
     */
    def runSelfPlay(bootGames : Int, bootEpochs : Int, hidden : Int, lr : Double,
                    parallel : Boolean, sims : Int, perSeat : Int,
                    iters : Int, gamesPerIter : Int, arenaEvery : Int) : Unit = {
        // CW_ARENA_SIMS: simulations per move in the arenas, when self-play uses a different number, so
        // arena results stay comparable. Default: the same as self-play.
        val arenaSims = sys.env.get("CW_ARENA_SIMS").map(_.trim.toInt).getOrElse(sims)
        println(s"simulations per move: self-play $sims, arena $arenaSims")
        // --- 0. BOOTSTRAP both heads from the bots (proven competent start) ----------
        println("========== SELF-PLAY POLICY IMPROVEMENT ==========")
        if (!sys.env.get("CW_FRESH").exists(v => v == "1" || v.equalsIgnoreCase("true"))) Checkpoint.preloadVocab()
        println(f"bootstrap: $bootGames bot games -> clone policy + value; then $iters self-play iterations of $gamesPerIter games (sims=$sims)\n")
        val tb = System.nanoTime()
        val games = collectBoth(bootGames, parallel)
        val polAll = games.flatMap(_._1).toArray
        val valBoot = games.flatMap(_._2).toArray
        val randomBaseline = 100.0 * polAll.map(e => 1.0 / e.actions.length).sum / polAll.length
        println(f"bootstrap corpus: ${polAll.length}%d move-decisions + ${valBoot.length}%d value-states from $bootGames games in ${(System.nanoTime() - tb) / 1e9}%.0fs")

        val policy = PolicyModel.initial(Features.dim, ActionFeatures.dim, hidden)
        val value  = MLPModel.initial(Features.dim, hidden)
        val rng = new scala.util.Random(12345L)

        // clone the policy head (single-move target) as the starting point
        var e = 0
        while (e < bootEpochs) {
            val order = rng.shuffle(polAll.indices.toList).toArray
            var k = 0
            while (k < order.length) { val ex = polAll(order(k)); policy.trainDecision(ex.state, ex.actions, ex.chosen, lr); k += 1 }
            e += 1
        }
        // bootstrap the value head (win/loss target)
        var ve = 0
        while (ve < math.max(bootEpochs, 6)) {
            val order = rng.shuffle(valBoot.indices.toList).toArray
            var k = 0
            while (k < order.length) { val ex = valBoot(order(k)); value.train(ex.features, ex.label, lr); k += 1 }
            ve += 1
        }
        println(f"bootstrapped: policy move-match ${matchAccuracy(policy, polAll)}%.1f%% (vs random ${randomBaseline}%.1f%%), value confidence ${confidencePct(SelfPlay.logLoss(value, valBoot))}%.0f%%\n")

        // BOOTSTRAP CLONE SNAPSHOT — captured HERE, before any warm-start adopt() below can
        // overwrite `policy`/`value`. This snapshot is the bot-style anchor that seeds the
        // league pool (lever c). It MUST be the bootstrap net, NOT the warm-started net:
        // seeding the league from a warm-started strong net (the R17 bug — league was seeded
        // from `policy.copy` AFTER adopt, so on warm-start every self-play opponent was a copy
        // of the learner) makes self-play a strong-net-vs-itself echo chamber with no
        // competent-but-different opponent in the room, which collapses games (R17: 0/20
        // finished, ~80-move games vs ~1300 normal). On a COLD start `policy` still equals the
        // bootstrap net here, so this snapshot is identical to the old behaviour — cold runs
        // are unaffected; only the warm-start path is fixed.
        val bootstrapPolicy = policy.copy
        val bootstrapValue  = value.copy

        // WARM-START (cross-run persistence). If a compatible best-checkpoint from a prior
        // run exists on disk, adopt it OVER the fresh bootstrap so learning ACCUMULATES
        // across runs instead of relearning from zero every time (the old behaviour, which
        // also made each run redraw a different trajectory via nondeterministic parallel
        // self-play). Bootstrap still ran above (its bot corpus is reused as the per-iter
        // anchor regularizer), but the net we CONTINUE from is the saved best. Set env
        // CW_FRESH=1 to force a cold from-bootstrap start. A dim mismatch (config change)
        // makes load return None -> clean fall back to the bootstrapped net.
        val forceFresh = sys.env.get("CW_FRESH").exists(v => v == "1" || v.equalsIgnoreCase("true"))
        var warmStarted = false
        if (forceFresh) {
            println("warm-start: CW_FRESH set -> ignoring any on-disk checkpoint (cold bootstrap start)\n")
        } else if (Checkpoint.exists) {
            (Checkpoint.loadPolicy(Features.dim, ActionFeatures.dim, hidden), Checkpoint.loadValue(Features.dim, hidden)) match {
                case (Some(p), Some(v)) =>
                    policy.adopt(p); value.adopt(v); warmStarted = true
                    println(f"warm-start: LOADED best checkpoint from disk [${Checkpoint.metaLine}] -> continuing from it (not the fresh bootstrap)\n")
                case _ =>
                    println("warm-start: on-disk checkpoint present but INCOMPATIBLE with current dims -> cold bootstrap start\n")
            }
        } else {
            println("warm-start: no on-disk checkpoint found -> cold bootstrap start (this run will create one)\n")
        }

        // baseline arena BEFORE any self-play improvement (this is the combined-run result)
        // CW_SKIP_START_ARENA=1: the same brain was tested just before a restart, so do not test it again
        if (sys.env.get("CW_SKIP_START_ARENA").contains("1")) println("-- arena @ iter 0 skipped (CW_SKIP_START_ARENA=1) --")
        else {
            println("-- arena @ iter 0 (bootstrap only, = combined run) --")
            reportPerSeat(Arena.evaluatePerSeatBrain(
                () => new MCTSPolicy(sims = arenaSims, leaf = PolicyValueEval(policy, value)), perSeat))
        }
        println()

        // ANTI-COLLAPSE #1 — ANCHOR (user directive 2026-07-28). Self-play was PEAKING at
        // iter 1 (which inherits the bots' ritual/gate habits) then DECAYING: training on
        // its own degrading games with no competent reference, rituals drained 1.3->0.0.
        // Fix: keep the bots "in the room" — every iteration also trains BOTH heads on a
        // sample of the bootstrap bot corpus (hard move-targets + real win/loss labels), so
        // the policy can never drift far below the bots' competent play. Sample size ~half
        // an iteration's self-play volume so anchoring guides without dominating.
        // Anchor is a REGULARIZER, not a training set — it only needs enough bot samples
        // to keep the policy from drifting below competent play. Sizing it at corpus/2
        // (old) made a 200-game bootstrap anchor on ~75k targets EVERY epoch, exploding
        // per-iter runtime (~2h/iter) with no accuracy benefit. Cap at a fixed absolute
        // sample so anchor cost is O(1) in bootstrap size; a fresh random subsample is
        // drawn each epoch, so over many epochs the whole corpus is still seen.
        val AnchorCap  = 6000
        val anchorPolN = math.min(polAll.length,  AnchorCap)
        val anchorValN = math.min(valBoot.length, AnchorCap)
        println(f"anchor: reusing $anchorPolN%d bot move-targets + $anchorValN%d bot value-states each iter\n")

        // ANTI-COLLAPSE #2 — BEST CHECKPOINT. Keep a snapshot of the best net so a later
        // decayed iteration can never overwrite the best one we found. "Best" = a composite
        // of what we actually want: games that FINISH + rituals happening (both are what
        // collapsed). Reported and used for the final arena.
        var bestPolicy = policy.copy
        var bestValue  = value.copy
        // Seed the best-bar from the on-disk checkpoint's score when we warm-started, so a
        // WEAKER new run cannot overwrite a stronger saved net (that would re-introduce the
        // exact "throw away the good brain" bug this feature fixes). Cold start keeps -1.0
        // so the first iter always sets an initial best.
        //
        // REBASE 2026-08-02: when the REWARD SEMANTICS change (e.g. the stalemate-punishment
        // fix), the on-disk score was computed under the OLD reward and is NOT comparable to
        // scores under the new one — a stalemate-heavy game that scored ~1.94 under the old
        // "draw = 1.0" reward scores far lower now, so the frozen bar could NEVER be beaten and
        // no new checkpoint would ever save (league frozen, learning stalled). CW_REBASE_BESTBAR
        // keeps the warm-started WEIGHTS (the learned brain is preserved) but resets the BAR to
        // -1.0 so the first iter re-establishes an honest best under the current reward. Use it
        // exactly once after a reward change; leave it unset on ordinary continuation runs.
        val rebaseBar = sys.env.get("CW_REBASE_BESTBAR").exists(v => v == "1" || v.equalsIgnoreCase("true"))
        var bestScore  = if (warmStarted && !rebaseBar) Checkpoint.savedScore.getOrElse(-1.0) else -1.0
        if (rebaseBar) println("best-bar REBASE: CW_REBASE_BESTBAR set -> keeping warm-started weights but resetting the best-bar to -1.0 (reward semantics changed; old score not comparable)\n")
        var bestIter   = 0
        // Last arena win-rate reading, carried forward between arena evals (measured only
        // every `arenaEvery` iters) so the best-checkpoint composite always has a value.
        // 0.0 until the first arena eval fires.
        var lastArenaWR = 0.0
        // Arena win rate of the current champion, set when it is promoted. Kept across iterations:
        // it used to be reset to lastArenaWR every iteration, so the arena could never promote.
        var championArenaWR = 0.0
        if (warmStarted) println(f"best-bar seeded from disk score=${bestScore}%.2f (a new best must beat this to overwrite the saved net)\n")

        // LEAGUE POOL (lever c). Frozen opponents the learner must beat. SEEDED with the
        // bootstrap clone (a snapshot of the just-cloned bot-style net) — the closest
        // in-process stand-in for the hand-tuned arena bots, so beating it attacks the arena
        // gap head-on — and GROWN with each new best-checkpoint (progressively stronger past
        // selves, the AlphaZero-league idea). Capped so per-game opponent variety stays bounded
        // and old weak snapshots age out (keep the seed + the most recent checkpoints).
        val LeagueCap = 4
        // Weight on the arena win-rate term in the best-checkpoint composite. Sized so a real
        // arena win is a decisive tiebreaker between comparable brains without letting a lone
        // 1/32 crown an otherwise-weak net: 3.0 × (1/32 = 0.031) ≈ +0.09, i.e. one arena win
        // is worth ~0.3 rituals/game. A full sweep (32/32 = 1.0) would add +3.0 — dominant, as
        // it should be once the brain genuinely beats the bots.
        val ArenaWeight = 3.0
        // Seed from the BOOTSTRAP snapshot (captured before warm-start adopt), NOT from
        // `policy` — on warm-start `policy` is the strong saved net, and using it here was the
        // R17 self-play-collapse bug. The bootstrap net is the bot-style anchor the league is
        // meant to provide.
        val leaguePool = scala.collection.mutable.ArrayBuffer[(PolicyModel, ValueNet)]((bootstrapPolicy.copy, bootstrapValue.copy))
        println(f"league: seeded with 1 bootstrap-clone opponent; grows with each best-checkpoint (cap $LeagueCap)\n")

        // --- 1-4. ITERATE: self-play -> train toward search -> relabel value -> test -
        var it = 1
        while (it <= iters) {
            val ti = System.nanoTime()

            // LOAD WEIGHTS FROM JSON (2026-08-22): dashboard UI edits take effect at the
            // START of each iteration without needing to restart training
            WeightsConfig.loadFromFile()

            // 1. PLAY self-play games; each records (state, candidates, MCTS visit dist)
            //    and (state, faction) for value, labelled by the self-play winner.
            val traceDir = System.getenv("CW_SAVE_TRACES")
            val saveTraces = traceDir != null && traceDir.trim.nonEmpty
            val batch = selfPlayBatch(sims, gamesPerIter, policy, value, leaguePool.toList, parallel,
                                      saveTraces, Option(traceDir), s"iter$it")
            val pol   = {
                if (eliteFrac >= 1.0) batch.flatMap(_.targets).toArray    // PolicyTarget (soft move-target)
                else {
                    val keepN = math.max(1, math.ceil(batch.size * eliteFrac).toInt)
                    val elite = batch.sortBy(-_.learnerScore).take(keepN)
                    println(f"   elite filter: policy trains on top $keepN/${batch.size} games (score >= ${elite.last.learnerScore}%.3f; batch mean ${batch.map(_.learnerScore).sum / batch.size}%.3f)")
                    elite.flatMap(_.targets).toArray
                }
            }
            val vals  = batch.flatMap(_.examples).toArray   // Example (dense shaped value)
            val spWins = batch.count(_.hadWinner)           // self-play games that actually FINISHED
            val avgLen = batch.map(_.decisions).sum.toDouble / batch.size

            // 2. LEARN THE MOVE — train policy toward the search's sharpened distribution,
            //    AND anchor to a fresh sample of bot move-targets each epoch (interleaved,
            //    so the policy improves toward search without drifting below the bots).
            var pe = 0
            while (pe < bootEpochs) {
                val order = rng.shuffle(pol.indices.toList).toArray
                var k = 0
                while (k < order.length) { val t = pol(order(k)); policy.trainDecisionSoft(t.state, t.actions, t.visits, lr); k += 1 }
                // anchor pass: hard bot move-targets (a random subsample of the bootstrap corpus)
                val aOrder = rng.shuffle(polAll.indices.toList).take(anchorPolN).toArray
                var ak = 0
                while (ak < aOrder.length) { val ex = polAll(aOrder(ak)); policy.trainDecision(ex.state, ex.actions, ex.chosen, lr); ak += 1 }
                pe += 1
            }
            // 3. LEARN THE VALUE — retrain the board-judge on self-play outcomes, ALSO
            //    anchored to a subsample of real bot win/loss value-states each epoch.
            val vBefore = SelfPlay.logLoss(value, vals)
            var vee = 0
            while (vee < math.max(bootEpochs, 6)) {
                val order = rng.shuffle(vals.indices.toList).toArray
                var k = 0
                while (k < order.length) { val ex = vals(order(k)); value.train(ex.features, ex.label, lr); k += 1 }
                val aOrder = rng.shuffle(valBoot.indices.toList).take(anchorValN).toArray
                var ak = 0
                while (ak < aOrder.length) { val ex = valBoot(aOrder(ak)); value.train(ex.features, ex.label, lr); ak += 1 }
                vee += 1
            }
            val vAfter = SelfPlay.logLoss(value, vals)
            val secs = (System.nanoTime() - ti) / 1e9
            println(f"iter $it%2d | selfplay ${spWins}%d/$gamesPerIter%d finished (avg len ${avgLen}%.0f) moves=${pol.length}%d | value conf ${confidencePct(vBefore)}%.0f%%->${confidencePct(vAfter)}%.0f%% | ${secs}%.0fs")
            println(f"   learner: all 6 spellbooks ${batch.count(_.learnerAllSix)}%d/${batch.size}%d, wins ${batch.count(_.learnerWon)}%d/${batch.size}%d (bot random-move rate ${botEps * 100}%.0f%%)")
            trainWRStep(batch.count(_.learnerWon), batch.size).foreach(line => println("   easy mode: " + line))
            // Intermediate-metrics diagnostic: average the 10 metrics across every seat in
            // this iteration's self-play games, so we can see WHICH sub-goal the brain is
            // failing at vs the all-bot baseline (not just that win rate is 0%).
            println("   " + avgMetricsLine(batch.flatMap(_.metrics)))
            // Scorecard breakdown: which shaping components are actually driving the reward,
            // ranked, so we can align the label with the metrics above and spot which reward
            // needs tweaking (e.g. avgEndGates near 0 => gate control still the gap).
            println("   " + avgScorecardLine(batch.flatMap(_.scorecards)))
            // PER-FACTION breakdown (user directive 2026-08-04): how EACH brain faction builds
            // its aggregate score from every rewarded/pained activity, one line per seat.
            println("   scorecard by faction:")
            perFactionScorecardLines(batch.flatMap(_.scorecards)).foreach(l => println("   " + l))

            // 4. TEST vs the bots every `arenaEvery` iterations (and on the last one).
            //    Run this BEFORE the best-checkpoint decision so the arena win-rate can feed
            //    the composite: now that the brain actually beats bots (R16 it34, first ever),
            //    the saved brain MUST be selected partly on WINNING arena games, not only on
            //    finishing self-play games + rituals (which ignored the real target entirely).
            //    Arena games now FEED BACK into training: examples are collected from arena
            //    games and trained on just like self-play examples, so the brain learns from
            //    games against bots, not just weak self-play opponents.
            var arenaExamplesCollected = 0
            if (it % arenaEvery == 0 || it == iters) {
                print(f"   arena @ iter $it: ")
                // Collect per-seat arena results, training examples, AND save traces (2026-08-19 fix)
                val iterTag = f"iter$it%02d"
                val perSeatResults = SelfPlay.brainSeats.toList.map { seat =>
                    val (examples, result) = Arena.evaluateWithExamplesAndTraces(
                        () => new MCTSPolicy(sims = arenaSims, leaf = PolicyValueEval(policy, value)), perSeat, Set(seat), iterTag)
                    // Train value net on arena examples immediately
                    examples.foreach { ex => value.train(ex.features, ex.label, lr) }
                    arenaExamplesCollected += examples.length
                    result
                }
                val totalWins = perSeatResults.map(_.brainWins).sum
                val totalGames = perSeatResults.map(_.games).sum
                lastArenaWR = if (totalGames > 0) totalWins.toDouble / totalGames else 0.0
                println(f"wins $totalWins%d/${totalGames}%d (${lastArenaWR * 100}%.1f%%) | $arenaExamplesCollected examples trained | traces saved")
                perSeatResults.foreach(r => println(f"   arena (full brain) ${r.brainSeats.map(_.short).mkString}: all 6 spellbooks ${r.allSixGames}%d/${r.games}%d, wins ${r.brainWins}%d, no winner ${r.noWinner}%d | avg spellbooks ${r.spellbookAvg}%.2f, doom ${r.brainDoomAvg}%.1f, leader doom ${r.leaderDoomAvg}%.1f"))
                if (botEps > 0.0 && botEpsTrainWR.isEmpty) {
                    if (lastArenaWR >= botEpsStepWR) {
                        botEps = math.max(0.0, botEps - botEpsStep)
                        println(f"   easy mode: arena WR ${lastArenaWR * 100}%.1f%% >= ${botEpsStepWR * 100}%.0f%% -> bot random-move rate now ${botEps * 100}%.0f%%")
                    } else println(f"   easy mode: bot random-move rate stays ${botEps * 100}%.0f%%")
                }
            }

            // CHAMPION LOGIC (2026-08-22): USER DIRECTIVE - use ARENA win rate first, then 0-1 score.
            // Primary: Arena win rate vs bots (lastArenaWR)
            // Secondary: Average 0-1 score from self-play
            val avgDoom = batch.flatMap(_.metrics).map(_.doom).sum.toDouble / math.max(1, batch.size)
            val avgScore01 = batch.flatMap(_.examples).map(_.label).sum / math.max(1, batch.flatMap(_.examples).size)

            // SAVE EVERY ITERATION (2026-08-08): always save current weights so learning
            // is never lost if the process dies. Saves to `current.*` files alongside `best.*`.
            val runTag = sys.env.getOrElse("CW_RUNTAG", "Run1")
            (policy, value) match {
                case (p : PolicyModel, v : MLPModel) => Checkpoint.saveCurrent(p, v, it, avgScore01, avgScore01, runTag)
                case _ =>
            }

            // SCORE AUDIT (2026-08-22): After first 4 iters, check for score >1.0 corruption
            if (it == 4) {
                print(f"   === SCORE AUDIT @ iter $it: ")
                val allScores = batch.flatMap(_.examples).map(_.label)
                val maxScore = if (allScores.nonEmpty) allScores.max else 0.0
                val badScores = allScores.filter(_ > 1.0)
                if (badScores.nonEmpty) {
                    println(f"❌ FAILED - ${badScores.size} scores >1.0 (max=${maxScore}%.3f)")
                    println(f"   PAUSING TRAINING - score >1.0 corruption detected")
                    println(f"   Investigate Outcome.scala and WeightsConfig.scala")
                    System.exit(1)
                } else {
                    println(f"✓ PASSED - all scores ≤1.0 (max=${maxScore}%.3f)")
                }
            }

            // CHAMPION DECISION: arena win rate first, then 0-1 score
            print(f"   champion eval @ iter $it: ")
            val shouldPromote = if (it % arenaEvery == 0 || it == iters) {
                // Have arena data - use it as primary criterion
                val arenaImproved = lastArenaWR > championArenaWR
                val scoreImproved = avgScore01 > bestScore

                if (arenaImproved) {
                    println(f"arena WR ${lastArenaWR*100}%.1f%% > champion ${championArenaWR*100}%.1f%% → PROMOTE")
                    true
                } else if (lastArenaWR == championArenaWR && scoreImproved) {
                    println(f"arena WR tied, score ${avgScore01}%.4f > ${bestScore}%.4f → PROMOTE")
                    true
                } else {
                    println(f"arena WR ${lastArenaWR*100}%.1f%% ≤ champion ${championArenaWR*100}%.1f%%, score ${avgScore01}%.4f → keep champion")
                    false
                }
            } else {
                // No arena this iter - use score only
                val scoreImproved = avgScore01 > bestScore
                if (scoreImproved) {
                    println(f"(no arena) score ${avgScore01}%.4f > ${bestScore}%.4f → PROMOTE")
                    true
                } else {
                    println(f"(no arena) score ${avgScore01}%.4f ≤ ${bestScore}%.4f → keep champion")
                    false
                }
            }

            if (shouldPromote) {
                bestScore = avgScore01; bestIter = it
                championArenaWR = lastArenaWR
                bestPolicy = policy.copy; bestValue = value.copy
                // LEAGUE (lever c): admit this new best as a frozen opponent (a stronger past
                // self). Keep the seed (index 0, the bot-style clone) always, and age out the
                // OLDEST checkpoint beyond it when over cap so recent, stronger selves dominate.
                leaguePool += ((policy.copy, value.copy))
                if (leaguePool.length > LeagueCap) leaguePool.remove(1)
                // PERSIST across runs: write the new best to disk so the next run can
                // warm-start from it instead of relearning from zero.
                (bestPolicy, bestValue) match {
                    case (bp : PolicyModel, bv : MLPModel) => Checkpoint.save(bp, bv, it, avgScore01, avgScore01, runTag)
                    case _ =>
                }
                println(f"   >>> NEW CHAMPION @ iter $it | score=${avgScore01}%.4f arena=${lastArenaWR}%.3f doom=${avgDoom}%.1f | league=${leaguePool.length} | saved")
            }

            // CLEANUP old checkpoints older than 7 days (2026-08-08)
            Checkpoint.cleanupOldCheckpoints(7)

            it += 1
        }

        // FINAL: evaluate the BEST checkpoint (not necessarily the last iteration, which
        // may have decayed). This is the net we'd actually keep/deploy.
        println(f"\n== BEST checkpoint = iter $bestIter (avgDoom=${bestScore}%.1f) ==")
        print("   arena @ BEST: ")
        reportPerSeat(Arena.evaluatePerSeatBrain(
            () => new MCTSPolicy(sims = arenaSims, leaf = PolicyValueEval(bestPolicy, bestValue)), perSeat))
    }

    /**
     * REPLAY-GAME PRODUCER — bootstrap the two-headed brain from the bots (exactly the
     * self-play iter-0 net), then play `gamesPerSeat` LOGGED games in each of the four
     * seats (1 brain vs 3 hand-tuned bots), and save the BEST brain game as a trace the
     * Python replay engine (build-replay.py) can render into a watchable HTML.
     *
     * "Best" = the game where the brain's seat did best: prefer a game the brain WON;
     * otherwise the game where the brain reached the highest doom (the tempo the runs
     * showed topping out at ~15-21 vs the bots' 30). This is the game to watch to see
     * WHERE the brain loses tempo.
     *
     * The trace format matches SimRunner's win-log dump precisely:
     *   <serialized action>\n … \n\n <div class='p'>log line</div>\n …
     * so no changes to build-replay.py are needed.
     */
    def runReplayGame(bootGames : Int, bootEpochs : Int, hidden : Int, lr : Double,
                      parallel : Boolean, sims : Int, gamesPerSeat : Int, outDir : String) : Unit = {
        println("========== REPLAY-GAME PRODUCER ==========")
        println(f"bootstrap: $bootGames bot games -> clone policy+value; then $gamesPerSeat logged games/seat (sims=$sims)\n")

        // --- bootstrap both heads (identical to runSelfPlay's iter-0) ---------------
        val tb = System.nanoTime()
        val games   = collectBoth(bootGames, parallel)
        val polAll  = games.flatMap(_._1).toArray
        val valBoot = games.flatMap(_._2).toArray
        val randomBaseline = 100.0 * polAll.map(e => 1.0 / e.actions.length).sum / polAll.length
        println(f"bootstrap corpus: ${polAll.length}%d move-decisions + ${valBoot.length}%d value-states in ${(System.nanoTime() - tb) / 1e9}%.0fs")

        val policy = PolicyModel.initial(Features.dim, ActionFeatures.dim, hidden)
        val value  = MLPModel.initial(Features.dim, hidden)
        // WARM-START from the trained champion so the replay reflects the REAL brain, not a
        // fresh bootstrap clone (user directive 2026-08-04: best-game-per-faction replays must
        // show the trained brain). Honors CW_CKPT_DIR; falls back to the bootstrap net if no
        // compatible checkpoint exists. CW_FRESH forces the cold bootstrap (old behavior).
        val forceFreshReplay = sys.env.get("CW_FRESH").exists(v => v == "1" || v.equalsIgnoreCase("true"))
        if (!forceFreshReplay && Checkpoint.exists) {
            (Checkpoint.loadPolicy(Features.dim, ActionFeatures.dim, hidden), Checkpoint.loadValue(Features.dim, hidden)) match {
                case (Some(p), Some(v)) =>
                    policy.adopt(p); value.adopt(v)
                    println(f"warm-start: LOADED champion checkpoint [${Checkpoint.metaLine}] -> replay reflects the trained brain\n")
                case _ =>
                    println("warm-start: on-disk checkpoint INCOMPATIBLE with dims -> using fresh bootstrap net for replay\n")
            }
        } else {
            println("warm-start: no checkpoint (or CW_FRESH) -> replay uses fresh bootstrap net\n")
        }
        val rng = new scala.util.Random(12345L)
        var e = 0
        while (e < bootEpochs) {
            val order = rng.shuffle(polAll.indices.toList).toArray
            var k = 0
            while (k < order.length) { val ex = polAll(order(k)); policy.trainDecision(ex.state, ex.actions, ex.chosen, lr); k += 1 }
            e += 1
        }
        var ve = 0
        while (ve < math.max(bootEpochs, 6)) {
            val order = rng.shuffle(valBoot.indices.toList).toArray
            var k = 0
            while (k < order.length) { val ex = valBoot(order(k)); value.train(ex.features, ex.label, lr); k += 1 }
            ve += 1
        }
        println(f"bootstrapped: policy move-match ${matchAccuracy(policy, polAll)}%.1f%% (vs random ${randomBaseline}%.1f%%), value confidence ${confidencePct(SelfPlay.logLoss(value, valBoot))}%.0f%%\n")

        // --- play logged brain-vs-bots games, one seat at a time -------------------
        new java.io.File(outDir).mkdirs()
        // A candidate replay: which seat the brain played, whether it won, its doom, the
        // leader's doom, the serialized action lines and the HTML log lines.
        final case class Cand(seat : Faction, brainWon : Boolean, brainDoom : Int, leaderDoom : Int,
                              actionLines : Seq[String], logLines : Seq[String], decisions : Int)

        val cands = ArrayBuffer[Cand]()
        SelfPlay.brainSeats.toList.foreach { seat =>
            var gi = 0
            while (gi < gamesPerSeat) {
                val g = SelfPlay.newGameLogged()
                val brain = new MCTSPolicy(sims = sims, leaf = PolicyValueEval(policy, value))
                val routing : Map[Faction, DecisionPolicy] =
                    g.setup.map(f => f -> (if (f == seat) (brain : DecisionPolicy) else BotPolicy)).toMap
                val policyMix = new MixedPolicy(routing)
                val serializer = new Serialize(g)

                // Capture the full trace: startLogged feeds the start/Options/setup block
                // into `sink`; rolloutLogged returns its OWN action/log buffers for the rest
                // of the game. Concatenate the two, in order.
                val startActions = ArrayBuffer[Action]()
                val startLog     = ArrayBuffer[String]()
                val sink : (Action, $[String]) => Unit = (act, ls) => { startActions += act; startLog ++= ls.toList }
                val startSit = Engine.startLogged(g, sink)
                val (winners, hitCap, acts, log) =
                    Engine.rolloutLogged(g, startSit, policyMix, Arena.ArenaDecisionCap)

                val actionLines = (startActions.toList ++ acts.toList).map(serializer.write)
                val logLines    = (startLog.toList ++ log.toList)

                val brainDoom  = g.players(seat).doom
                val leaderDoom = g.setup.map(f => g.players(f).doom).max
                val brainWon   = winners.nonEmpty && winners.contains(seat)
                val decisions  = acts.length
                cands += Cand(seat, brainWon, brainDoom, leaderDoom, actionLines, logLines, decisions)
                println(f"  ${seat.short}%2s game ${gi + 1}%d/$gamesPerSeat%d: brainDoom=$brainDoom%2d leaderDoom=$leaderDoom%2d won=$brainWon%-5s cap=$hitCap%-5s decisions=$decisions%d logLines=${logLines.length}%d")
                gi += 1
            }
        }

        if (cands.isEmpty) { println("no games produced"); return }

        // Pick the best: wins first, then highest brain doom, then closest to leader.
        val best = cands.sortBy(c => (if (c.brainWon) 0 else 1, -c.brainDoom, c.leaderDoom - c.brainDoom)).head
        val label = if (best.brainWon) "WIN" else "best"
        println(f"\n>>> BEST brain game: seat=${best.seat.short} won=${best.brainWon} brainDoom=${best.brainDoom} leaderDoom=${best.leaderDoom} decisions=${best.decisions}")

        // Write the trace in build-replay.py format: actions, blank line, HTML-wrapped log.
        def writeTrace(c : Cand, lbl : String) : String = {
            val fn = outDir + "/brain-" + c.seat.short.toLowerCase + "-" + lbl + "-d" + c.brainDoom + ".txt"
            val bd = c.actionLines.mkString("\n") + "\n\n" +
                     c.logLines.map(l => "<div class='p'>" + l + "</div>").mkString("\n")
            java.nio.file.Files.write(java.nio.file.Paths.get(fn), bd.getBytes(java.nio.charset.StandardCharsets.UTF_8))
            fn
        }
        val fname = writeTrace(best, label)
        println(s">>> TRACE SAVED: $fname")
        println(f"    (${best.actionLines.length}%d action lines + ${best.logLines.length}%d log lines)")

        // ALSO write the best game for EACH seat, so every faction gets its own replay
        // (user directive 2026-08-04: "a replay of each factions best game"). Same ranking
        // rule applied within each seat's candidates.
        SelfPlay.brainSeats.toList.foreach { seat =>
            val seatCands = cands.filter(_.seat == seat)
            if (seatCands.nonEmpty) {
                val b = seatCands.sortBy(c => (if (c.brainWon) 0 else 1, -c.brainDoom, c.leaderDoom - c.brainDoom)).head
                val lbl = if (b.brainWon) "WIN" else "best"
                val fn  = writeTrace(b, lbl)
                println(f">>> SEAT-BEST ${seat.short}%2s: won=${b.brainWon}%-5s brainDoom=${b.brainDoom}%2d -> $fn")
            }
        }

        // Also dump a compact index of every candidate so the user can pick a different one.
        val idx = cands.zipWithIndex.map { case (c, i) =>
            f"$i%2d ${c.seat.short}%2s won=${c.brainWon}%-5s brainDoom=${c.brainDoom}%2d leaderDoom=${c.leaderDoom}%2d decisions=${c.decisions}%d"
        }.mkString("\n")
        java.nio.file.Files.write(java.nio.file.Paths.get(outDir + "/candidates-index.txt"),
            idx.getBytes(java.nio.charset.StandardCharsets.UTF_8))
        println(s">>> candidate index: $outDir/candidates-index.txt")
    }

    /** Play one self-play game with the CURRENT two-headed brain in all four seats,
     *  recording the MCTS visit-distribution move-targets and DENSE-shaped value states.
     *
     *  Value labels use `Outcome.valueShaped` (win=1.0, else co-equal doom+spellbook
     *  progress + milestone shaping), NOT pure win/loss: early self-play games rarely
     *  produce a true winner, so pure win/loss collapses to the degenerate "everyone
     *  loses" constant (flat gradient, fake 100% confidence). The dense reward gives a
     *  real gradient from turn one — the same partial-credit signal SelfPlay.playGame
     *  uses — so the value net keeps improving before the brain can finish a game.
     *
     *  `decisionCap` is lower than the 4000 self-play default: a game still going at the
     *  cap is a weak-play stalemate, and at ~all-four-seats-searching cost each extra
     *  decision is expensive, so we abandon sooner (shaped label still trains). */
    /** Result of one self-play game: move-targets, value states, whether it had a real
     *  winner, and how many decisions it ran (game length, the stalemate signal). */
    final class SelfPlayGame(val targets : Seq[PolicyTarget], val examples : Seq[Example],
                             val hadWinner : Boolean, val decisions : Int,
                             val metrics : Seq[FactionMetrics],
                             // Per-faction shaping-scorecard breakdown: (term-name -> contribution),
                             // the exact components summing to that faction's shaping label. Averaged
                             // across the batch to report WHAT drove the reward this iteration.
                             val scorecards : Seq[(Faction, Seq[(String, Double)])],
                             val learnerScore : Double = 0.0,
                             val learnerWon : Boolean = false, val learnerAllSix : Boolean = false)

    // PLATEAU LEVER (c), 2026-07-30 — LEAGUE / PAST-CHECKPOINT OPPONENTS.
    // R13 plateaued: best-checkpoint flat 8 iters (11-18) at 3.51, resolved-game doom stuck
    // 21.6-25.0 (never 30), arena 0/32 the entire run — the SAME arena flatline every run.
    // ROOT CAUSE of the arena gap: `selfPlayGame` drove ALL FOUR seats with the ONE current
    // net, so the learner only ever trained against clones of its OWN CURRENT STYLE. It never
    // had to beat a DIFFERENT player, so it overfits a self-consistent equilibrium that the
    // hand-tuned bots (a different style) simply sidestep — hence 0/32 forever, independent of
    // the reward. LEAGUE FIX (standard AlphaZero-league play): each self-play game now has ONE
    // rotating LEARNER seat (the current, still-training net, the only seat recorded) versus
    // THREE FROZEN league opponents drawn from a pool = the bootstrap/bot-style clone (the
    // closest in-process proxy to the arena bots — beating it directly attacks the arena gap)
    // plus accumulated best-checkpoints (strong past selves). The learner must now learn play
    // that beats OTHER styles, not just itself. Faction-agnostic: seats rotate over all four.
    def selfPlayGame(sims : Int, policy : PolicyModel, value : ValueNet,
                     league : Seq[(PolicyModel, ValueNet)], learnerSeat : Faction,
                     gameIdx : Int, decisionCap : Int = 1600, saveTrace : Boolean = false,
                     traceDir : Option[String] = None, iterTag : String = "") : SelfPlayGame = {
        val g = if (saveTrace) SelfPlay.newGameLogged() else SelfPlay.newGame()
        // Learner: the current net, the ONLY seat whose decisions we record + train on.
        val learnerBrain = new MCTSPolicy(sims = sims, leaf = PolicyValueEval(policy, value))
        learnerBrain.recorder = scala.collection.mutable.ArrayBuffer[PolicyTarget]()
        // Opponents: ALWAYS the BEST frozen brain (last entry in league pool) for all 3 non-learner
        // seats. This ensures the learner trains ONLY against the strongest known opponent, not
        // against a mix of weak past-selves. User directive 2026-08-14: 1 learner vs 3 copies of best.
        val bestFrozen = if (league.nonEmpty) league.last else (policy, value)
        // PLATEAU LEVER #4 (env-gated, 2026-08-01) — VARIABLE BOT MIX among the opponent seats.
        // Today every non-learner seat is a frozen LEAGUE net (a past self), so the learner only
        // ever beats its OWN style and the arena win rate is pinned at ~3%. This lets a variable
        // number of opponent seats be REAL hand-tuned bots (a genuinely different style) instead,
        // so the learner must learn play that beats a different opponent too — attacking the arena
        // gap head-on — WITHOUT going pure all-bots (which would cap the brain at bot skill and lose
        // the self-play-surpasses-teacher effect + can't generalize to the bot-less expansion
        // factions). CW_BOT_FRACTION in [0,1] sets the DENSITY of bot seats: 0.0 = pure self-play
        // (today, champion default), 0.33 ≈ one bot seat, 1.0 = all bots. Each of the 3 opponent
        // seats is INDEPENDENTLY a bot per a deterministic (gameIdx,seat) pattern (no RNG, matching
        // the codebase convention), so the bot COUNT per game is genuinely variable (0-3) and
        // UNKNOWN to the brain (its features never encode opponent identity), while the batch still
        // covers every mix evenly. Planned variability, not random: reproducible + even coverage.
        val brainByFaction : Map[Faction, DecisionPolicy] = {
            val m = scala.collection.mutable.Map[Faction, DecisionPolicy](learnerSeat -> learnerBrain)
            g.setup.toList.filter(_ != learnerSeat).zipWithIndex.foreach { case (f, i) =>
                // Deterministic per-seat bot test: strides 7/13 decorrelate the pattern so it is
                // NOT "always seat 0"; density converges to botFraction over the batch. At 0.0 no
                // seat passes (identical to today); at 1.0 every seat passes (all bots).
                val isBot = ((gameIdx * 7 + i * 13) % 100) / 100.0 < botFractionEnv
                m(f) =
                    if (isBot) (if (botEps > 0.0) (new EpsBotPolicy(botEps) : DecisionPolicy) else (BotPolicy : DecisionPolicy))
                    else {
                        // Always use the best frozen brain for league opponents
                        val (op, ov) = bestFrozen
                        new MCTSPolicy(sims = sims, leaf = PolicyValueEval(op, ov))
                    }
            }
            m.toMap
        }
        val vals = scala.collection.mutable.ArrayBuffer[Example]()
        val trajectory = new Trajectory(g.setup)
        var decisions = 0

        // Decision index of each recorded example, so we can compute its position in the
        // game (progress = idx / total) for the progress-blended label below.
        val exIdx = scala.collection.mutable.ArrayBuffer[Int]()
        val breaker = new CycleBreaker()   // menu-cycle guard (Engine.scala)
        val recording = new DecisionPolicy {
            def decide(game : Game, faction : Faction, actions : $[Action]) : Action = {
                trajectory.observe(game)
                // ONLY the learner seat's states become value-training examples: its terminal
                // label + progress-blended Φ(s) is the learning signal. Opponent seats are
                // frozen league nets — we do not train the value head on their perspective.
                if (faction == learnerSeat) {
                    val ex = new Example(Features.of(game, faction), faction)
                    // Capture Φ(s) from the LIVE board now — the per-move position quality the
                    // smeared terminal label never provided. (Read here, not at game end, so it
                    // reflects THIS state, not the final one.)
                    ex.potential = Outcome.statePotential(game, faction)
                    vals += ex
                    exIdx += decisions   // GLOBAL decision index (game length denominator below)
                }
                decisions += 1
                breaker(game, faction, actions, brainByFaction(faction).decide(game, faction, actions))
            }
        }
        val s0 = Engine.start(g)
        val (winners, hitCap, acts, log) = if (saveTrace) {
            val serializer = new Serialize(g)
            val startActions = scala.collection.mutable.ArrayBuffer[Action]()
            val startLog = scala.collection.mutable.ArrayBuffer[String]()
            val sink : (Action, $[String]) => Unit = (act, ls) => { startActions += act; startLog ++= ls.toList }
            val startSit = Engine.startLogged(g, sink)
            val (w, hc, a, l) = Engine.rolloutLogged(g, startSit, recording, decisionCap)
            (w, hc, startActions.toList ++ a.toList, startLog.toList ++ l.toList)
        } else {
            val (w, hc) = Engine.rolloutCapped(g, s0, recording, decisionCap, throwOnCap = false)
            (w, hc, List.empty[Action], List.empty[String])
        }
        val shaping = trajectory.score(g)
        // PROGRESS-BLENDED per-state label (2026-07-29): each state's target blends its own
        // captured potential Φ(s_t) with the terminal outcome, weighted by how deep into the
        // game it sat. This replaces the old single terminal label smeared across every state
        // — the value net now gets a per-move gradient (early states judged by local position,
        // late states by the actual result). The terminal value is the same valueShaped label
        // used before (win=1.0, else doom/spellbook/shaping blend), so a true win still anchors
        // the endgame at 1.0. Falls back to pure terminal if potential wasn't captured.
        val total = math.max(1, decisions)
        val vArr = vals.toArray
        var vi = 0
        while (vi < vArr.length) {
            val ex = vArr(vi)
            val terminal = Outcome.valueShaped(g, winners, ex.faction, shaping.getOrElse(ex.faction, 0.0))
            ex.label =
                if (ex.potential < 0.0) terminal
                else Outcome.progressBlended(ex.potential, terminal, exIdx(vi).toDouble / total)
            vi += 1
        }
        // Same 10 faction-agnostic intermediate metrics the all-bot baseline emits, so the
        // brain's self-play games are measured by identical code — this is the diagnostic
        // for WHERE the brain falls short of the bots (SBs, GOOs, rituals, doom/AP, etc.).
        // LEAGUE (lever c): report ONLY the LEARNER seat — the other three are frozen league
        // opponents, so folding their metrics/scorecards in would dilute the learner's signal
        // (best-checkpoint scoring and the per-iter diagnostic must reflect the net we train).
        val scorecards = List(learnerSeat -> trajectory.scoreBreakdown(g, learnerSeat))
        val metrics    = GameMetrics.all(g, trajectory).filter(_.faction == learnerSeat)

        // Write trace file if requested
        if (saveTrace && traceDir.isDefined && acts.nonEmpty) {
            val dir = traceDir.get
            new java.io.File(dir).mkdirs()
            val serializer = new Serialize(g)
            val actionLines = acts.map(serializer.write)
            val logLines = log
            val breakdown = trajectory.scoreBreakdown(g, learnerSeat)
            val breakdownStr = breakdown.map { case (name, value) => s"$name=${"%+.3f".format(value)}" }.mkString(" ")
            val allDoom = g.setup.map(f => f -> g.players(f).doom).toMap
            val doomStr = allDoom.toList.sortBy(-_._2).map { case (f, d) => s"${f.short}=$d" }.mkString(" ")
            val learnerScore = Outcome.valueShaped(g, winners.toList, learnerSeat, shaping.getOrElse(learnerSeat, 0.0))
            val learnerDoom = g.players(learnerSeat).doom
            val winTag = if (winners.contains(learnerSeat)) "-WIN" else ""
            val fn = s"$dir/selfplay-$iterTag-${learnerSeat.short.toLowerCase}-g$gameIdx$winTag-d$learnerDoom.txt"
            val content = actionLines.mkString("\n") + "\n\n" +
                          logLines.map(l => s"<div class='p'>$l</div>").mkString("\n") + "\n\n" +
                          s"FINAL_SCORE=$learnerScore\n" +
                          s"BREAKDOWN=$breakdownStr\n" +
                          s"ALL_DOOM=$doomStr"
            java.nio.file.Files.write(java.nio.file.Paths.get(fn), content.getBytes(java.nio.charset.StandardCharsets.UTF_8))
        }

        new SelfPlayGame(learnerBrain.recorder.toList, vals.toList, winners.nonEmpty, decisions,
                         metrics, scorecards,
                         Outcome.valueShaped(g, winners.toList, learnerSeat, shaping.getOrElse(learnerSeat, 0.0)),
                         winners.contains(learnerSeat), g.players(learnerSeat).hasAllSB)
    }

    /** DIAGNOSTIC: bootstrap the policy exactly like self-play, then run ONE self-play
     *  game logging WHAT the brain actually does — action-kind tally, per-faction acted
     *  distribution, and the turn/phase progression — to distinguish a behavioral stall
     *  (won't end turns / won't do productive moves) from a driver/search LOOP (same menu
     *  action forever, which no reward can fix). Cheap: one game, prints and returns. */
    def runStallTrace(bootGames : Int, bootEpochs : Int, hidden : Int, lr : Double,
                      parallel : Boolean, sims : Int) : Unit = {
        println("========== STALL TRACE (1 self-play game) ==========")
        val games   = collectBoth(bootGames, parallel)
        val polAll  = games.flatMap(_._1).toArray
        val valBoot = games.flatMap(_._2).toArray
        val policy  = PolicyModel.initial(Features.dim, ActionFeatures.dim, hidden)
        val value   = MLPModel.initial(Features.dim, hidden)
        val rng = new scala.util.Random(12345L)
        var e = 0
        while (e < bootEpochs) {
            val order = rng.shuffle(polAll.indices.toList).toArray
            var k = 0
            while (k < order.length) { val ex = polAll(order(k)); policy.trainDecision(ex.state, ex.actions, ex.chosen, lr); k += 1 }
            e += 1
        }
        var ve = 0
        while (ve < math.max(bootEpochs, 6)) {
            val order = rng.shuffle(valBoot.indices.toList).toArray
            var k = 0
            while (k < order.length) { val ex = valBoot(order(k)); value.train(ex.features, ex.label, lr); k += 1 }
            ve += 1
        }
        println(f"bootstrapped from $bootGames games; now tracing ONE self-play game (sims=$sims, cap=1600)\n")

        val g = SelfPlay.newGame()
        val brain = new MCTSPolicy(sims = sims, leaf = PolicyValueEval(policy, value))
        val kindCount = scala.collection.mutable.LinkedHashMap[String, Int]()
        val actedByFaction = scala.collection.mutable.Map[String, Int]().withDefaultValue(0)
        var decisions = 0
        var lastTurn = -1
        var lastPhase = -1
        // Show the first N decisions verbatim so we can eyeball an immediate loop.
        val SHOW = 40

        val tracing = new DecisionPolicy {
            def decide(game : Game, faction : Faction, actions : $[Action]) : Action = {
                decisions += 1
                if (game.turn != lastTurn || game.phase != lastPhase) {
                    println(f"  [dec $decisions%5d] --> turn ${game.turn}%d phase ${game.phase}%d (doom=${game.doomPhase})  gates: " +
                        game.setup.toList.map(f => f.short + "=" + game.players(f).allGates.num).mkString(" "))
                    lastTurn = game.turn; lastPhase = game.phase
                }
                val chosen = brain.decide(game, faction, actions)
                val kind = chosen.unwrap match { case p : Product => p.productPrefix; case x => x.getClass.getSimpleName }
                kindCount(kind) = kindCount.getOrElse(kind, 0) + 1
                actedByFaction(faction.short) = actedByFaction(faction.short) + 1
                if (decisions <= SHOW)
                    println(f"    dec $decisions%4d ${faction.short}%3s : chose $kind%-28s (of ${actions.num}%d legal)")
                chosen
            }
        }
        val s0 = Engine.start(g)
        val (winners, _) = Engine.rolloutCapped(g, s0, tracing, 1600, throwOnCap = false)

        println(f"\n=== RESULT: $decisions%d decisions, reached turn ${g.turn}%d, winners=${winners.map(_.short).mkString(",")}%s ===")
        println("action-kind tally (most-chosen first):")
        kindCount.toList.sortBy(-_._2).foreach { case (k, n) =>
            println(f"   ${n}%6d  ${100.0 * n / decisions}%5.1f%%  $k")
        }
        println("decisions per faction: " + actedByFaction.toList.sortBy(_._1).map { case (f, n) => s"$f=$n" }.mkString(" "))
    }

    // PLATEAU LEVER #1 (env-gated, 2026-08-01) — SELF-PLAY DECISION CAP. A self-play game still
    // running at the cap is ABANDONED as a no-winner stalemate, so a low cap means the brain
    // rarely sees a real win to learn from (finish rate has run 6-17/20). Raising the cap lets
    // more games actually finish -> more genuine win labels. Env-gated with default 1600 (today's
    // selfPlayGame default) so the running champion, which sets no env, is byte-identical; the
    // sandbox experiment sets CW_DECISION_CAP higher. Floored at 1 against a garbage env.
    lazy val decisionCapEnv : Int = {
        val e = System.getenv("CW_DECISION_CAP")
        if (e == null || e.trim.isEmpty) 1600
        else try math.max(1, e.trim.toInt) catch { case _ : NumberFormatException => 1600 }
    }

    // EASY-MODE CURRICULUM (2026-12-26, owner's Fix 73 pattern). CW_BOT_EPS=p: each tuned-bot
    // training opponent plays a uniform-random move with probability p (EpsBotPolicy). After
    // every arena eval (always vs FULL-strength bots) whose win rate is >= CW_BOT_EPS_STEP_WR
    // (default 0.10), p drops by CW_BOT_EPS_STEP (default 0.10), down to 0. Default p=0: off.
    @volatile var botEps : Double = {
        val e = System.getenv("CW_BOT_EPS")
        if (e == null || e.trim.isEmpty) 0.0 else try math.max(0.0, math.min(1.0, e.trim.toDouble)) catch { case _ : NumberFormatException => 0.0 }
    }
    lazy val botEpsStepWR : Double = sys.env.get("CW_BOT_EPS_STEP_WR").flatMap(v => scala.util.Try(v.trim.toDouble).toOption).getOrElse(0.10)
    lazy val botEpsStep   : Double = sys.env.get("CW_BOT_EPS_STEP").flatMap(v => scala.util.Try(v.trim.toDouble).toOption).getOrElse(0.10)
    // STEP ON TRAINING WINS (owner, 2026-12-29). CW_BOT_EPS_TRAIN_WR=w: the bots get harder once the
    // learner wins at least w of its training games over the last CW_BOT_EPS_TRAIN_ROUNDS rounds
    // (default 3) at the current random-move rate. The arena then no longer changes the rate. An even
    // share in a 4-player game is 0.25. The count starts again after each step and each restart.
    lazy val botEpsTrainWR : Option[Double] = sys.env.get("CW_BOT_EPS_TRAIN_WR").map(_.trim.toDouble)
    lazy val botEpsTrainRounds : Int = sys.env.get("CW_BOT_EPS_TRAIN_ROUNDS").map(_.trim.toInt).getOrElse(3)
    private var trainWindow : List[(Int, Int)] = Nil   // (wins, games) per round, newest first
    /** Record one round and step the bots' random-move rate if it is time. Returns the line to print. */
    def trainWRStep(wins : Int, games : Int) : Option[String] = botEpsTrainWR.filter(_ => botEps > 0.0).map { need =>
        trainWindow = ((wins, games) :: trainWindow).take(botEpsTrainRounds)
        val w = trainWindow.map(_._1).sum; val n = trainWindow.map(_._2).sum
        val head = f"$w%d/$n%d wins over ${trainWindow.size}%d round(s), needs ${need * 100}%.0f%% over $botEpsTrainRounds%d"
        if (trainWindow.size == botEpsTrainRounds && w >= need * n) {
            botEps = math.max(0.0, botEps - botEpsStep); if (botEps < 1e-9) botEps = 0.0
            trainWindow = Nil
            f"$head%s -> bot random-move rate now ${botEps * 100}%.0f%%"
        } else f"$head%s -> rate stays ${botEps * 100}%.0f%%"
    }
    // ELITE FILTER (2026-12-26). CW_ELITE_FRAC=f in (0,1): the policy head trains only on the
    // search targets of the top-f games of each batch by the learner's valueShaped score (the
    // owner's 0-1 score). Value head still trains on every game (it must learn bad positions).
    lazy val eliteFrac : Double = sys.env.get("CW_ELITE_FRAC").flatMap(v => scala.util.Try(v.trim.toDouble).toOption).filter(f => f > 0.0 && f < 1.0).getOrElse(1.0)

    // LEVER #4 density (see selfPlayGame). Default 0.0 = pure self-play (champion unchanged).
    lazy val botFractionEnv : Double = {
        val e = System.getenv("CW_BOT_FRACTION")
        if (e == null || e.trim.isEmpty) 0.0
        else try math.max(0.0, math.min(1.0, e.trim.toDouble)) catch { case _ : NumberFormatException => 0.0 }
    }

    def selfPlayBatch(sims : Int, nGames : Int, policy : PolicyModel, value : ValueNet,
                      league : Seq[(PolicyModel, ValueNet)], parallel : Boolean,
                      saveTraces : Boolean = false, traceDir : Option[String] = None,
                      iterTag : String = "") : Seq[SelfPlayGame] = {
        // LEAGUE (lever c): rotate the LEARNER seat across the four factions round-robin so the
        // net learns to WIN from every seat vs the league pool (faction-agnostic training), and
        // pass gameIdx so opponent-seat selection walks the pool deterministically.
        val seats = SelfPlay.brainSeats.toArray
        def one(i : Int) = selfPlayGame(sims, policy, value, league, seats(i % seats.length), i, decisionCapEnv,
                                        saveTraces, traceDir, iterTag)
        if (parallel) {
            import scala.collection.parallel.CollectionConverters._
            (0 until nGames).par.map(one).toList
        } else (0 until nGames).map(one).toList
    }

    /** One bot game recording BOTH a PolicyExample per real decision AND an Example
     *  (state + faction) per decision, the latter labelled by pure win/loss at game end. */
    def collectBothGame(decisionCap : Int = 8000) : (Seq[PolicyExample], Seq[Example]) = {
        val g = SelfPlay.newGame()
        val pol = ArrayBuffer[PolicyExample]()
        val vals = ArrayBuffer[Example]()

        val recording = new DecisionPolicy {
            def decide(game : Game, faction : Faction, actions : $[Action]) : Action = {
                val chosen = BotPolicy.decide(game, faction, actions)
                vals += new Example(Features.of(game, faction), faction)
                if (actions.num > 1) {
                    val acts = actions.toArray
                    val idx  = { val r = acts.indexWhere(_ eq chosen); if (r >= 0) r else acts.indexWhere(_ == chosen) }
                    if (idx >= 0) pol += new PolicyExample(Features.of(game, faction), acts.map(a => ActionFeatures.of(game, faction, a)), idx)
                }
                chosen
            }
        }

        val s0 = Engine.start(g)
        val (winners, _) = Engine.rolloutCapped(g, s0, recording, decisionCap, throwOnCap = false)
        // Value labels = pure win/loss ground truth (so goal weights are learned, not imposed).
        vals.foreach(e => e.label = Outcome.winLoss(g, winners, e.faction))
        (pol.toList, vals.toList)
    }

    def collectBoth(nGames : Int, parallel : Boolean) : Seq[(Seq[PolicyExample], Seq[Example])] = {
        def one(i : Int) = collectBothGame()
        if (parallel) {
            import scala.collection.parallel.CollectionConverters._
            (0 until nGames).par.map(one).toList
        } else (0 until nGames).map(one).toList
    }

    /** DISK-STREAMING BOOTSTRAP: write examples to disk immediately, game-by-game.
     *  With 3600 games × 730 examples = 2.7M objects, holding everything in RAM exceeds 22GB.
     *  Instead: play one game, write its examples to disk, discard from RAM, repeat.
     *  Never accumulates games in batches. Training streams from disk. */
    def collectBothIncremental(nGames : Int, parallel : Boolean) = {
        import java.io._
        import java.nio.file.{Files, Paths}

        val runtime = Runtime.getRuntime
        val tempDir = "/tmp/cw_bootstrap"
        new File(tempDir).mkdirs()

        val polFile = new ObjectOutputStream(new BufferedOutputStream(new FileOutputStream(s"$tempDir/policy.dat")))
        val valFile = new ObjectOutputStream(new BufferedOutputStream(new FileOutputStream(s"$tempDir/value.dat")))

        val diskCheckInterval = 100  // Check disk every 100 games
        var polCount = 0
        var valCount = 0
        var i = 0

        while (i < nGames) {
            // Check disk space every 100 games - keep 20GB free
            if (i % diskCheckInterval == 0) {
                val root = new File("/")
                val freeGB = root.getFreeSpace / (1024.0 * 1024.0 * 1024.0)
                if (freeGB < 20.0) {
                    polFile.close()
                    valFile.close()
                    throw new RuntimeException(f"Disk space critical: ${freeGB}%.1fGB free (need 20GB minimum)")
                }
            }

            // Play ONE game, write to disk immediately, discard from RAM
            // No batch accumulation - each game's examples hit disk before next game starts
            val (pol, vals) = collectBothGame()
            pol.foreach { ex =>
                polFile.writeObject(ex)
                polCount += 1
            }
            vals.foreach { ex =>
                valFile.writeObject(ex)
                valCount += 1
            }

            // Reset ObjectOutputStream internal table every game to prevent memory accumulation
            // Without this, ObjectOutputStream keeps references to all written objects
            polFile.reset()
            valFile.reset()

            i += 1

            // Write status to file for dashboard (every game)
            try {
                val statusFile = new java.io.PrintWriter(new java.io.File("/tmp/cw_status.txt"))
                statusFile.println(f"phase=bootstrap")
                statusFile.println(f"game=$i")
                statusFile.println(f"total_games=$nGames")
                statusFile.close()
            } catch {
                case _ : Exception => // Ignore write errors
            }

            // Report progress every 300 games
            if (i % 300 == 0 || i == nGames) {
                val maxMem = runtime.maxMemory() / (1024.0 * 1024.0 * 1024.0)
                val usedMem = (runtime.totalMemory() - runtime.freeMemory()) / (1024.0 * 1024.0 * 1024.0)
                val heapPct = (usedMem / maxMem) * 100.0
                println(f"  bootstrap progress: $i%d/$nGames%d games ($polCount%d policy examples, $valCount%d value examples) [heap=${heapPct}%.1f%%]")
            }
        }

        polFile.close()
        valFile.close()

        // DON'T load into RAM - return file paths for streaming training
        // Loading 2.7M examples (~27GB) exceeds 22GB heap
        println(f"  bootstrap collection done: $polCount%d policy + $valCount%d value examples written to disk")
        println(f"  disk files: $tempDir/policy.dat ($polCount examples), $tempDir/value.dat ($valCount examples)")

        (tempDir, polCount, valCount)
    }

    /**
     * POLICY GRADIENT (RL) GAME COLLECTION: instead of recording bot decisions, let the POLICY
     * sample actions and record the trajectory. After the game finishes, calculate advantages
     * (return - baseline) for each decision, which become the training signal.
     *
     * This is the KEY difference from supervised learning: the policy EXPERIENCES outcomes
     * instead of imitating demonstrations, creating a gradient connecting decisions to results.
     */
    def collectRLGame(policy : PolicyModel, value : MLPModel, decisionCap : Int = 8000) : (Seq[PolicyExample], Seq[Example]) = {
        val g = SelfPlay.newGame()
        val rng = new scala.util.Random(System.nanoTime())

        // Trajectory: (state, actions, sampled_index, state_value_estimate) for each decision
        case class Step(state : Array[Double], actions : Array[Array[Double]], sampled : Int, valueEst : Double)
        val trajectory = ArrayBuffer[Step]()
        val vals = ArrayBuffer[Example]()

        val policySampler = new DecisionPolicy {
            def decide(game : Game, faction : Faction, actions : $[Action]) : Action = {
                val stateVec = Features.of(game, faction)
                vals += new Example(stateVec, faction)

                if (actions.num > 1) {
                    val acts = actions.toArray
                    val actVecs = acts.map(a => ActionFeatures.of(game, faction, a))

                    // Sample from policy distribution (not argmax - we need exploration)
                    val probs = policy.policy(stateVec, actVecs)
                    val r = rng.nextDouble()
                    var cumulative = 0.0
                    var sampled = 0
                    while (sampled < probs.length && cumulative + probs(sampled) < r) {
                        cumulative += probs(sampled)
                        sampled += 1
                    }
                    if (sampled >= probs.length) sampled = probs.length - 1

                    // Record step with value baseline
                    val vEst = value.eval(stateVec)
                    trajectory += Step(stateVec, actVecs, sampled, vEst)

                    acts(sampled)
                } else actions.head
            }
        }

        val s0 = Engine.start(g)
        val (winners, _) = Engine.rolloutCapped(g, s0, policySampler, decisionCap, throwOnCap = false)

        // Calculate advantages: G_t - V(s_t) where G_t is the return from step t onward
        // Return = terminal reward (1.0 for win, 0.0 for loss)
        val pol = ArrayBuffer[PolicyExample]()
        trajectory.foreach { step =>
            val terminalReward = Outcome.winLoss(g, winners, vals(0).faction)  // Same faction for all steps
            val advantage = terminalReward - step.valueEst
            val ex = new PolicyExample(step.state, step.actions, step.sampled)
            ex.advantage = advantage
            pol += ex
        }

        // Value labels = win/loss for training value network
        vals.foreach(e => e.label = Outcome.winLoss(g, winners, e.faction))

        (pol.toList, vals.toList)
    }

    /**
     * DISK-STREAMING RL BOOTSTRAP: like collectBothIncremental but uses policy sampling.
     * Plays games with the policy network sampling actions, calculates advantages, writes to disk.
     */
    def collectRLIncremental(policy : PolicyModel, value : MLPModel, nGames : Int) = {
        import java.io._

        val runtime = Runtime.getRuntime
        val tempDir = "/tmp/cw_bootstrap"
        new File(tempDir).mkdirs()

        val polFile = new ObjectOutputStream(new BufferedOutputStream(new FileOutputStream(s"$tempDir/policy.dat")))
        val valFile = new ObjectOutputStream(new BufferedOutputStream(new FileOutputStream(s"$tempDir/value.dat")))

        val diskCheckInterval = 100
        var polCount = 0
        var valCount = 0
        var i = 0

        while (i < nGames) {
            if (i % diskCheckInterval == 0) {
                val root = new File("/")
                val freeGB = root.getFreeSpace / (1024.0 * 1024.0 * 1024.0)
                if (freeGB < 20.0) {
                    polFile.close()
                    valFile.close()
                    throw new RuntimeException(f"Disk space critical: ${freeGB}%.1fGB free (need 20GB minimum)")
                }
            }

            val (pol, vals) = collectRLGame(policy, value)
            pol.foreach { ex =>
                polFile.writeObject(ex)
                polCount += 1
            }
            vals.foreach { ex =>
                valFile.writeObject(ex)
                valCount += 1
            }

            polFile.reset()
            valFile.reset()

            i += 1

            // Write status to file for dashboard (every game)
            try {
                val statusFile = new java.io.PrintWriter(new java.io.File("/tmp/cw_status.txt"))
                statusFile.println(f"phase=rl_bootstrap")
                statusFile.println(f"game=$i")
                statusFile.println(f"total_games=$nGames")
                statusFile.close()
            } catch {
                case _ : Exception => // Ignore write errors
            }

            if (i % 300 == 0 || i == nGames) {
                val maxMem = runtime.maxMemory() / (1024.0 * 1024.0 * 1024.0)
                val usedMem = (runtime.totalMemory() - runtime.freeMemory()) / (1024.0 * 1024.0 * 1024.0)
                val heapPct = (usedMem / maxMem) * 100.0
                println(f"  RL bootstrap progress: $i%d/$nGames%d games ($polCount%d policy examples, $valCount%d value examples) [heap=${heapPct}%.1f%%]")
            }
        }

        polFile.close()
        valFile.close()

        // Clear status file when done
        try {
            val statusFile = new java.io.PrintWriter(new java.io.File("/tmp/cw_status.txt"))
            statusFile.println(f"phase=training")
            statusFile.close()
        } catch {
            case _ : Exception => // Ignore write errors
        }

        println(f"  RL bootstrap collection done: $polCount%d policy + $valCount%d value examples written to disk")
        println(f"  disk files: $tempDir/policy.dat ($polCount examples), $tempDir/value.dat ($valCount examples)")

        (tempDir, polCount, valCount)
    }

    /** Turn a mean log-loss into the intuitive "win-call confidence" %: how often the
     *  brain's yes/no win call is right (0.5 loss = 50% coin-flip, lower = better). */
    def confidencePct(logLoss : Double) : Double = 100.0 * math.exp(-logLoss)

    /** Average the 10 intermediate metrics across a batch of per-faction game results
     *  into one compact diagnostic line (same quantities the all-bot baseline reports). */
    def avgMetricsLine(ms : Seq[FactionMetrics]) : String = {
        if (ms.isEmpty) return "metrics: (none)"
        val n = ms.size.toDouble
        val doom   = ms.map(_.doom).sum / n
        val sbCnt  = ms.map(_.spellbookCount).sum / n
        val sbrCnt = ms.map(_.sbrsAchieved.size).sum / n
        val gooCnt = ms.map(_.goosAwakened.size).sum / n
        val aps    = ms.map(_.aps).sum / n
        val dpAP   = ms.map(_.doomPerAP).sum / n
        val spAP   = ms.map(_.avgStartPow).sum / n
        val rit    = ms.map(_.rituals).sum / n
        val dpRit  = ms.map(_.doomPerRit).sum / n
        val esRit  = ms.map(_.esPerRit).sum / n
        val es     = ms.map(_.elderSigns).sum / n
        val gAP    = ms.map(_.avgEndGates).sum / n
        val abAP   = ms.map(_.avgEndAband).sum / n
        f"avg/seat: doom=$doom%.1f SB=$sbCnt%.1f/6 SBR=$sbrCnt%.1f GOO=$gooCnt%.2f APs=$aps%.1f " +
        f"doom/AP=$dpAP%.1f startPow/AP=$spAP%.1f rit=$rit%.1f doom/rit=$dpRit%.1f ES/rit=$esRit%.1f ES=$es%.1f " +
        f"gates/AP=$gAP%.1f aband/AP=$abAP%.1f"
    }

    /** Average shaping SCORECARD across every seat in a batch, sorted by contribution, so
     *  we can see WHAT drove the shaping reward this iteration and align it with the metrics.
     *  `cards` is one (faction, breakdown) per seat per game; we average each named term. */
    def avgScorecardLine(cards : Seq[(Faction, Seq[(String, Double)])]) : String = {
        if (cards.isEmpty) return "scorecard: (none)"
        val n = cards.size.toDouble
        val sums = scala.collection.mutable.LinkedHashMap[String, Double]()
        cards.foreach { case (_, terms) => terms.foreach { case (k, v) => sums(k) = sums.getOrElse(k, 0.0) + v } }
        val avg   = sums.map { case (k, s) => (k, s / n) }
        val total = avg.values.sum
        val ranked = avg.toList.sortBy(-_._2)
        val parts  = ranked.map { case (k, v) => f"$k=$v%.3f" }
        f"scorecard avg/seat (total=$total%.3f): " + parts.mkString(" ")
    }

    /** PER-FACTION shaping SCORECARD (user directive 2026-08-04: "I want it BY BRAIN FACTION …
     *  a clear clean breakdown of how each brain gets to its aggregate score"). Because the
     *  learner seat ROTATES across an iteration, `cards` holds games tagged by which faction
     *  was the learner; we bucket by faction and average each named term WITHIN that faction,
     *  so every seat's aggregate score is shown built up from each rewarded/pained activity —
     *  positives then penalties, each labeled, ending in that faction's total. Zero-weight
     *  reserved slots (z:slotNN) are hidden to keep the line readable; every nonzero term shows.
     *  Returns one line per faction that had at least one game this iteration. */
    def perFactionScorecardLines(cards : Seq[(Faction, Seq[(String, Double)])]) : Seq[String] = {
        if (cards.isEmpty) return Seq("scorecard by faction: (none)")
        cards.groupBy(_._1).toList.sortBy(_._1.short).map { case (fac, facCards) =>
            val n = facCards.size.toDouble
            val sums = scala.collection.mutable.LinkedHashMap[String, Double]()
            facCards.foreach { case (_, terms) => terms.foreach { case (k, v) => sums(k) = sums.getOrElse(k, 0.0) + v } }
            val avg   = sums.map { case (k, s) => (k, s / n) }
            val total = avg.values.sum
            // Show only terms that actually contributed (drop the 12 zero reserved slots and any
            // term that averaged exactly 0 this iteration), ranked by magnitude of contribution.
            val shown = avg.toList.filter { case (k, v) => !k.startsWith("z:slot") && math.abs(v) >= 0.0005 }
                                  .sortBy { case (_, v) => -v }
            val parts = shown.map { case (k, v) => f"$k=$v%+.3f" }
            f"  ${fac.short}%2s (n=${facCards.size}%2d) total=$total%.3f: " + parts.mkString(" ")
        }
    }

    /** Print a per-seat arena result block (brain rotates all four seats) and RETURN
     *  (totalBrainWins, totalGames) so the caller can feed the arena win-rate into the
     *  best-checkpoint composite. Callers that only want the printout can ignore it. */
    def reportPerSeat(perSeat : Map[Faction, Arena.ArenaResult]) : (Int, Int) = {
        var totWins = 0; var totGames = 0
        val seatStrs = SelfPlay.brainSeats.toList.map { f =>
            val r = perSeat(f)
            totWins += r.brainWins; totGames += (r.brainWins + r.botWins)
            f"${f.short}:${r.brainWins}%d/${r.brainWins + r.botWins}%d(d${r.brainDoomAvg}%.0f)"
        }
        SelfPlay.brainSeats.toList.map(perSeat).filter(_.allSixGames >= 0).foreach(r =>
            println(f"   ${r.brainSeats.map(_.short).mkString}: all 6 spellbooks ${r.allSixGames}%d/${r.games}%d | avg spellbooks ${r.spellbookAvg}%.2f, doom ${r.brainDoomAvg}%.1f"))
        val wr = if (totGames > 0) 100.0 * totWins / totGames else 0.0
        println(f"   >>> overall ${totWins}%d/${totGames}%d = ${wr}%.0f%% | " + seatStrs.mkString(" "))
        System.out.flush()  // CRITICAL: flush stdout immediately so data is written to log
        (totWins, totGames)
    }

    /** Play `nGames` bot-vs-bot games, recording a PolicyExample at every real decision
     *  (the bot's chosen index among the exploded candidates). */
    def playPolicyBatch(nGames : Int, parallel : Boolean) : Seq[PolicyExample] = {
        def one(i : Int) : Seq[PolicyExample] = playPolicyGame()
        if (parallel) {
            import scala.collection.parallel.CollectionConverters._
            (0 until nGames).par.map(one).toList.flatten
        } else {
            (0 until nGames).flatMap(one)
        }
    }

    /** One bot-vs-bot game. At each decision we encode the state and EVERY candidate,
     *  let the bot choose, and record which candidate index that was. */
    def playPolicyGame(decisionCap : Int = 8000) : Seq[PolicyExample] = {
        val g = SelfPlay.newGame()
        val out = ArrayBuffer[PolicyExample]()

        val recording = new DecisionPolicy {
            def decide(game : Game, faction : Faction, actions : $[Action]) : Action = {
                val chosen = BotPolicy.decide(game, faction, actions)   // the bot's real move
                if (actions.num > 1) {
                    // Encode state + every candidate; find the bot's pick by identity.
                    val acts = actions.toArray
                    val idx  = {
                        val byRef = acts.indexWhere(_ eq chosen)
                        if (byRef >= 0) byRef else acts.indexWhere(_ == chosen)
                    }
                    if (idx >= 0) {
                        val state = Features.of(game, faction)
                        val af = acts.map(a => ActionFeatures.of(game, faction, a))
                        out += new PolicyExample(state, af, idx)
                    }
                }
                chosen
            }
        }

        val s0 = Engine.start(g)
        Engine.rolloutCapped(g, s0, recording, decisionCap, throwOnCap = false)
        out.toList
    }

    /** Fraction of decisions where the policy's argmax equals the bot's choice, in %. */
    def matchAccuracy(model : PolicyModel, data : Array[PolicyExample]) : Double = {
        if (data.isEmpty) return 0.0
        var hit = 0; var i = 0
        while (i < data.length) {
            val ex = data(i)
            if (model.argmax(ex.state, ex.actions) == ex.chosen) hit += 1
            i += 1
        }
        100.0 * hit / data.length
    }

    def intArg(a : Array[String], i : Int, d : Int) : Int = if (a.length > i) a(i).toInt else d
}
