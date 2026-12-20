package cws

import hrf.colmat._
import scala.io.Source

/** SigTrace <log> <out.sig>: replay a CWO log on THIS engine, writing "i<TAB>sig" after
 *  every recorded action (i = index among action lines, 0-based). */
object SigTrace {
    def main(args : Array[String]) : Unit = {
        val lines = Source.fromFile(args(0), "UTF-8").getLines().toVector
        val factions = lines(2).split(" ")(0).split("/").toList.map(_.split(":")(0)).map(s => Serialize.parseFaction(s).get)
        val options = lines(2).split(" ").toList.drop(1).map(o => Serialize.parseGameOption(o).get)
        val track = factions.size match { case 3 => RitualTrack.for3 case 4 => RitualTrack.for4 case 5 => RitualTrack.for5 }
        val g = new Game(Replay.board(options), track, factions, false, options)
        val ser = new Serialize(g)
        val actions = lines.drop(3).map(_.trim).filter(_.nonEmpty)
        val pw = new java.io.PrintWriter(args(1), "UTF-8")
        var i = 0; var ok = true
        while (i < actions.size && ok) {
            try { g.perform(ser.parseAction(actions(i).replace("&gt;", ">"))); pw.println(i + "\t" + StateSig.of(g)); i += 1 }
            catch { case e : Throwable => ok = false; pw.println(i + "\tERROR " + e) }
        }
        pw.close()
        println(args(0) + "\t" + i + "/" + actions.size)
    }
}
