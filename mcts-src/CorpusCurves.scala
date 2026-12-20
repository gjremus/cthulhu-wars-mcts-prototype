package cws

import hrf.colmat._

// Progress curves of one faction across a recorded corpus, for setting that faction's
// early-termination threshold and curriculum targets from real games (review item E).
//
//   runMain cws.CorpusCurves <corpus> <FACTION>   -> TSV on stdout:
//   game tier est_ap round doom spellbooks shaping
// est_ap = performed actions / 32, the same estimate EarlyTermination uses.
object CorpusCurves {
    def main(args : Array[String]) : Unit = {
        val Array(corpus, code) = args.take(2)
        val f = Serialize.parseFaction(code).get
        val tiers = {
            val m = new java.io.File(new java.io.File(corpus), "manifest.tsv")
            if (!m.exists) Map[String, String]()
            else { val src = scala.io.Source.fromFile(m); try { val ls = src.getLines().toVector; val h = ls.head.split("\t").toVector
                ls.drop(1).map(_.split("\t", -1)).filter(_.length > 2).map(r => new java.io.File(r(h.indexOf("file"))).getName -> r(h.indexOf("tier"))).toMap } finally src.close() }
        }
        println("game\ttier\test_ap\tround\tdoom\tspellbooks\tshaping")
        TrainTrace.entries(corpus).map(_.path).distinct.foreach { path =>
            val log = GameLog.load(path)
            GameLog.setupFor(log).filter(_.seating.contains(f)).foreach { setup =>
                var traj : Trajectory = null
                var nextAP = 1
                GameLog.replay(setup, log.actions, { dp =>
                    val g = dp.game
                    if (traj == null) traj = new Trajectory(g.setup)
                    traj.observe(g)
                    while (dp.index >= nextAP * 32) {
                        val p = g.players(f)
                        val sh = traj.score(g).getOrElse(f, 0.0)
                        println(Seq(log.name, tiers.getOrElse(log.name, ""), nextAP, g.turn, p.doom, p.spellbooks.num, f"$sh%.4f").mkString("\t"))
                        nextAP += 1
                    }
                })
            }
        }
    }
}
