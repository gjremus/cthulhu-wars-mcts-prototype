package cws

import hrf.colmat._

// Bot-only training games in server-log format (version, name, setup line, one action per line).
// Owner's choices (2026-12-30): Earth maps only; the seven core neutral Monsters in 25% of games; no
// iGOOs, neutral Terrors or neutral Cultists, which the bots are not tuned for. Always: OW needs 10 Gates
// with 4 players, OW's Mutants cost 1 Power, and Demand Sacrifice needs Tsathoggua (each when its faction plays).
// args: <games> <pool e.g. GC,CC,SL> <outDir> <tag>
object CorpusGen {
    def main(args : Array[String]) {
        val n = args(0).toInt
        val pool : $[Faction] = args(1).split(",").toList./(x => AllBots.factions.find(_.short == x).get)
        val dir = new java.io.File(args(2)); val tag = args(3)
        new java.io.File(dir, "games").mkdirs(); new java.io.File(dir, "errors").mkdirs(); new java.io.File(dir, "stats").mkdirs()
        val stats = new java.io.PrintWriter(new java.io.File(dir, "stats/" + tag + ".tsv"))
        val rnd = scala.util.Random
        def coin(p : Double) = rnd.nextDouble() < p

        val nms : $[GameOption] = $(UseGhast, UseGug, UseShantak, UseStarVampire, UseVoonith, UseDimensionalShamblers, UseGnorri)
        val toggles : $[GameOption] = $(NeutralSpellbooks, IceAgeAffectsLethargy, GateDiplomacy, AsyncActions)

        def ask(g : Game, c : Continue) : Action = c match {
            case Force(a) => a
            case Then(a) => a
            case DelayedContinue(_, c) => ask(g, c)
            case RollD6(_, roll) => roll((1::2::3::4::5::6).shuffle.first)
            case RollBattle(_, n, roll) => roll(1.to(n)./(_ => BattleRoll.roll()))
            case DrawES(_, 0, 0, 0, draw) => draw(0, true)
            case DrawES(_, a, b, c, draw) => draw((a.times(1) ++ b.times(2) ++ c.times(3)).maxBy(_ => random()), false)
            case MultiAsk(asks) => ask(g, asks(rnd.nextInt(asks.num)))
            case Ask(f, actions) =>
                val real = actions.%!(_.isInfo)
                if (actions.num == 1) actions(0)
                else if (real.num == 1 && actions.has(NeedOk).not) real(0)
                else AllBots.ask(f, actions, g)
        }

        0.until(n).foreach { i =>
            val pc = 3 + rnd.nextInt(3)
            val seating = { val ss = pool.shuffle.take(pc).permutations.$.%(s => if (s.contains(GC)) s(0) == GC else s(0) != WW); ss(rnd.nextInt(ss.num)) }
            val (board, map, track) : (Board, GameOption, $[Int]) = pc match {
                case 3 => (EarthMap3, MapEarth33, RitualTrack.for3)
                case 4 => (EarthMap4v35, MapEarth35, RitualTrack.for4)
                case 5 => (EarthMap5, MapEarth55, RitualTrack.for5)
            }
            val none : $[GameOption] = $
            val hp : $[GameOption] = $(HighPriests)
            val o1 : $[GameOption] = if (coin(0.25)) nms else none
            val o2 : $[GameOption] = if (coin(0.5)) hp else none
            val o4 : $[GameOption] = toggles.%(_ => coin(0.3))
            val o5 : $[GameOption] = $(map)
            val ow : $[GameOption] = if (!seating.contains(OW)) none else if (pc == 4) $(Opener4P10Gates, OpenerCheapMutants) else $(OpenerCheapMutants)
            val sl : $[GameOption] = if (seating.contains(SL)) $(DemandTsathoggua) else none
            val options : $[GameOption] = o1 ++ o2 ++ o4 ++ ow ++ sl ++ o5
            AllBots.reset()
            val game = new Game(board, track, seating, true, options)
            val ser = new Serialize(game)
            val log = new StringBuilder
            val counts = scala.collection.mutable.Map[(String, String), Int]().withDefaultValue(0)
            var steps = 0; var err : Throwable = null; var winners = "?"
            try {
                var c : Continue = game.perform(StartAction)._2
                while (!c.isInstanceOf[GameOver]) {
                    steps += 1
                    val who = c match { case Ask(f, _) => f.short; case _ => "-" }
                    AllBots.clear()
                    val a = ask(game, c).unwrap
                    log.append(ser.write(a)).append('\n')
                    if (who != "-") counts((who, a.getClass.getSimpleName.stripSuffix("$"))) += 1
                    c = game.perform(a)._2
                    if (steps > 15000) throw new Exception("too long")
                }
                winners = c.asInstanceOf[GameOver].winners./(_.short).mkString("+")
            } catch { case e : Throwable => err = e }
            val name = f"$tag-$i%05d"
            val head = "Cthulhu Wars HRF sim\n" + name + "\n" + seating./(_.short + ":Normal").mkString("/") + " " + (options./(_.toString) :+ ("PlayerCount(" + pc + ")")).mkString(" ") + "\n"
            val out = new java.io.PrintWriter(new java.io.File(dir, (if (err == null) "games/" else "errors/") + name + ".log"))
            out.print(head); out.print(log); if (err != null) { out.println("ERROR " + err); err.getStackTrace.take(12).foreach(x => out.println("  " + x)) }; out.close()
            stats.println(s"${if (err == null) "G" else "E"}\t$name\t$winners\t${game.turn}\t$steps\t${seating./(_.short).mkString("-")}\t$pc")
            implicit val g : Game = game
            seating.foreach(f => stats.println(s"F\t${f.short}\t${winners.split('+').contains(f.short)}\t${f.doom}\t${f.es.num}\t${f.spellbooks.num}\t${f.gates.num}"))
            counts.toList.sorted.foreach { case ((f, k), v) => stats.println(s"C\t$f\t$k\t$v") }
            stats.flush()
        }
        stats.close()
    }
}
