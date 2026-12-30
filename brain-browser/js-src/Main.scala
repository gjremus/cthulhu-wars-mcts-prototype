package cws

import hrf.colmat._
import scala.scalajs.js
import scala.scalajs.js.annotation._

/** What the test page (page/) and node call. */
@JSExportTopLevel("Brain")
object Main {
    private var policy : PolicyModel = null
    private var value : MLPModel = null

    @JSExport def env(d : js.Dictionary[String]) : Unit = ClientEnv.env = d.toMap

    @JSExport def load(policyText : String, valueText : String, kinds : String) : String = {
        ActionFeatures.loadVocabLines(kinds.split("\n").toVector)
        def nums(text : String) : (Array[Int], Double, Array[Double]) = {
            val l = text.split("\n")
            (l(1).trim.split("\\s+").map(_.toInt), l(2).trim.toDouble, l.drop(3).flatMap(_.trim.split("\\s+")).filter(_.nonEmpty).map(_.toDouble))
        }
        val (ph, pb, pw) = nums(policyText); val (vh, vb, vw) = nums(valueText)
        val (s, a, h) = (ph(0), ph(1), ph(2))
        require(s == Features.dim && a == ActionFeatures.dim && vh(0) == s, s"brain is $s/$a, this build expects ${Features.dim}/${ActionFeatures.dim}")
        require(pw.length == h * s + h * a + 2 * h, "policy file length"); val w = vh(1)
        require(vw.length == w * s + 2 * w, "value file length")
        policy = new PolicyModel(s, a, h, pw.slice(0, h * s), pw.slice(h * s, h * (s + a)), pw.slice(h * (s + a), h * (s + a + 1)), pw.slice(h * (s + a + 1), h * (s + a + 2)), pb)
        value = new MLPModel(s, w, vw.slice(0, w * s), vw.slice(w * s, w * (s + 1)), vw.slice(w * (s + 1), w * (s + 2)), vb)
        s"policy $s+$a x $h, value $s x $w"
    }

    private def log(text : String, seating : String) : LoadedLog = {
        val l = GameLog.loadLines("game", text.split("\n", -1).toVector)
        val seats = seating.split(",").toList.map(c => Serialize.parseFaction(c).get)
        LoadedLog("game", Some(GameSetup(seats, List(MapEarth35), true)), l.actions)
    }
    private def me = SelfPlay.focusFaction.get

    @JSExport def parity(text : String, seating : String, out : js.Function1[String, Unit]) : Unit =
        SpeedProbe.parity(log(text, seating), me, policy, value, EngineGlobals.watch, s => out(s))

    @JSExport def speed(text : String, seating : String, sims : Int, every : Int, offset : Int, out : js.Function4[Int, Int, Int, Double, Unit]) : Unit =
        SpeedProbe.speed(log(text, seating), me, policy, value, sims, every, offset, EngineGlobals.watch, (a, b, c, d) => out(a, b, c, d))

    @JSExport def report() : String = ActionEffects.report + s"; ${Cloning.copies} copies, ${(Cloning.objects / math.max(1.0, Cloning.copies.toDouble)).round} objects each"
}
