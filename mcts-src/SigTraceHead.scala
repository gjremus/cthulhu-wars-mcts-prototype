package cws

import hrf.colmat._

/** SigTraceHead <outDir> <log>...: like the era-engine SigTrace, on the harness engine. */
object SigTraceHead {
    def main(args : Array[String]) : Unit = args.drop(1).foreach { path =>
        val log = GameLog.load(path); val setup = log.setup.get
        val g = GameLog.newGame(setup); val ser = new Serialize(g)
        val pw = new java.io.PrintWriter(new java.io.File(args(0), log.name.stripSuffix(".log").stripSuffix(".trace") + ".sig"), "UTF-8")
        var i = 0; var ok = true
        while (i < log.actions.size && ok) {
            try { g.perform(ser.parseAction(log.actions(i).replace("&gt;", ">"))); pw.println(i + "\t" + StateSig.of(g)); i += 1 }
            catch { case e : Throwable => ok = false; pw.println(i + "\tERROR " + e) }
        }
        pw.close()
    }
}
