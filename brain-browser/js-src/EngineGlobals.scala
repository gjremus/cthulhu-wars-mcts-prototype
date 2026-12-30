package cws

import hrf.colmat._
import scala.scalajs.js

/** Browser twin of mcts-src/EngineGlobals.scala: puts back what a search changes on the engine's
 *  shared faction and expansion objects. Set `watch` to the running game's objects first. */
object EngineGlobals {
    private var objs = new js.Array[js.Dictionary[js.Any]]()
    private var keys = new js.Array[js.Array[String]]()

    def watch(g : Game) : Unit = {
        objs = new js.Array(); keys = new js.Array()
        (g.setup ++ g.expansions).foreach { x =>
            val d = x.asInstanceOf[js.Dictionary[js.Any]]
            objs.push(d)
            keys.push(js.Object.keys(d.asInstanceOf[js.Object]).filterNot(_.contains("bitmap$")))
        }
    }

    def guarded[T](body : => T) : T = {
        val old = new js.Array[js.Any]()
        var i = 0
        while (i < objs.length) { val o = objs(i); val ks = keys(i); var j = 0; while (j < ks.length) { old.push(o(ks(j))); j += 1 }; i += 1 }
        try body finally {
            var n = 0; i = 0
            while (i < objs.length) {
                val o = objs(i); val ks = keys(i); var j = 0
                // null before = a lazy value that had not been made yet: leave it made
                while (j < ks.length) { val v = old(n); if (v != null && (o(ks(j)).asInstanceOf[AnyRef] ne v.asInstanceOf[AnyRef])) o(ks(j)) = v; n += 1; j += 1 }
                i += 1
            }
        }
    }
}
