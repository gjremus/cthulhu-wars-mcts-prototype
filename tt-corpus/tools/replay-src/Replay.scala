package cws

import hrf.colmat._
import scala.io.Source

/** Replays CWO server game logs (line0 version, line1 name, line2 setup, then actions)
 *  through the engine and prints one TSV row per faction with the final result. */
object Replay {
    def board(opts : $[GameOption]) = opts.of[MapOption].starting match {
        case Some(MapEarth33) => EarthMap3
        case Some(MapEarth35) | None => EarthMap4v35
        case Some(MapEarth53) => EarthMap4v53
        case Some(MapEarth55) => EarthMap5
        case Some(MapLibrary55) => LibraryCelaeno55
        case Some(MapLibrary33) => LibraryCelaeno33
        case Some(MapLibrary35) => LibraryCelaeno35
        case Some(MapLibrary53) => LibraryCelaeno53
    }

    def main(args : Array[String]) : Unit = {
        args.foreach { path =>
            val id = new java.io.File(path).getName.stripSuffix(".log")
            val lines = Source.fromFile(path, "UTF-8").getLines().toVector
            try {
                val factions = lines(2).split(" ")(0).split("/").toList.map(_.split(":")(0)).map(s => Serialize.parseFaction(s).get)
                val options = lines(2).split(" ").toList.drop(1).map(o => Serialize.parseGameOption(o).get)
                val track = factions.size match { case 3 => RitualTrack.for3 case 4 => RitualTrack.for4 case 5 => RitualTrack.for5 }
                val g = new Game(board(options), track, factions, false, options)
                val ser = new Serialize(g)
                val actions = lines.drop(3).filter(_.trim.nonEmpty)
                var ok = 0; var firstErr = -1; var errMsg = ""
                var i = 0
                var cont : Continue = null
                while (i < actions.size && firstErr < 0) {
                    try {
                        val a = ser.parseAction(actions(i).replace("&gt;", ">"))
                        cont = g.perform(a)._2
                        ok += 1
                    } catch { case e : Throwable => firstErr = i; errMsg = (e.getClass.getSimpleName + ":" + String.valueOf(e.getMessage)).take(120).replace("\t"," ").replace("\n"," ") }
                    i += 1
                }
                val over = cont match { case GameOver(ws) => "OVER:" + ws.map(_.short).mkString(",") case _ => "NOTOVER" }
                factions.foreach { f =>
                    val p = g.players(f)
                    val es = p.es.map(_.value).sum
                    println(Seq(id, f.short, p.doom, es, p.doom + es, p.spellbooks.size, p.hasAllSB, p.gates.size, over, actions.size, ok, firstErr, errMsg).mkString("\t"))
                }
            } catch { case e : Throwable => println(Seq(id, "SETUPFAIL", (e.getClass.getSimpleName + ":" + String.valueOf(e.getMessage)).take(150).replace("\t"," ")).mkString("\t")) }
        }
    }
}
