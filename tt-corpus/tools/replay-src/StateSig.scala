package cws

import hrf.colmat._

/** Engine-version-independent fingerprint of a game state, used to check that a log
 *  replayed on the current engine reproduces the game it recorded (compared with the
 *  same fingerprint taken while replaying the log on the engine it was played on). */
object StateSig {
    def of(g : Game) : String = g.setup.map { f =>
        val p = g.players(f)
        val units = p.units.%(_.region.onMap)./(u => u.uclass.name + "@" + u.region.id).sorted.mkString("+")
        f.short + ":" + p.doom + "," + p.power + "," + p.es.size + "," + p.spellbooks.size + "," +
            p.gates./(_.id).sorted.mkString("+") + "," + units
    }.mkString("|")
}
