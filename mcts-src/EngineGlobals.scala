package cws

import java.lang.reflect.{Field, Modifier}

// Per-game state the ENGINE keeps on global objects instead of on Game.
//
// Since engine patch 0003 the DS, TS and TT state below lives on Game, so this guard is only a
// backstop for whatever singleton vars remain. It is not thread-safe: with games in parallel,
// restoring can overwrite a value another game has just set. Fix new cases on Game instead.
//
// Cloning.copy deep-copies a Game, but Faction and Expansion objects are singletons that the
// copy shares with the real game (Cloning does not clone Faction instances; Expansions are
// Scala objects). Some of them hold per-game vars: TTExpansion (Fulmination / Ubbo-Sathla /
// Dark Rituals flags and the active library, in every engine before harness patch 0001),
// TSExpansion (Shepherd, Grasping Dead, Dark Hymn rituals...), DS (chaos gates, Azathoth
// track). Performing an action on a copy can change them, and the change shows up in the
// real game: with effect features on, replay of TT game 797 diverged at action 890, when a
// look-ahead set TTExpansion.ttFulminationPending.
//
// `guarded` snapshots every non-final field (static or instance) of those singletons, runs the body,
// and puts the values back. The vars hold immutable values (Boolean, Int, List, Faction),
// so a shallow restore is exact. The list of singletons is found by scanning the engine's
// classes, so it works on every era engine and picks up any faction that adds state later.
object EngineGlobals {

    private lazy val fields : Array[(AnyRef, Field)] = {
        val loader = classOf[Game].getClassLoader
        val names = moduleClassNames()
        val out = scala.collection.mutable.ArrayBuffer[(AnyRef, Field)]()
        names.foreach { n =>
            try {
                val c = Class.forName(n, false, loader)
                if (classOf[Expansion].isAssignableFrom(c) || classOf[Faction].isAssignableFrom(c)) {
                    val inst = c.getField("MODULE$").get(null)
                    var k : Class[_] = c
                    while (k != null && k != classOf[Object]) {
                        k.getDeclaredFields.foreach { f =>
                            val m = f.getModifiers
                            // Scala 2.13 compiles a top-level object's vars as STATIC fields of X$;
                            // vars inherited from a class are instance fields. Take both, never finals.
                            // Skip lazy-val machinery: a faction's lazy regions (reserve, prison, BB moon,
                            // TB mantle) and their bitmap$ flags. Restoring a lazy val that got initialized
                            // inside the body would reset it, and a second Region object would be made.
                            if (!Modifier.isFinal(m) && !f.getName.contains("bitmap$") && !classOf[Region].isAssignableFrom(f.getType)) {
                                try { f.setAccessible(true); out += ((inst, f)) } catch { case _ : Throwable => }
                            }
                        }
                        k = k.getSuperclass
                    }
                }
            } catch { case _ : Throwable => }
        }
        out.toArray
    }

    /** Names of top-level Scala objects in package cws (class files "cws/X$.class"). */
    private def moduleClassNames() : Seq[String] = {
        val loc = classOf[Game].getProtectionDomain.getCodeSource.getLocation
        val isModule = (n : String) => n.startsWith("cws/") && n.endsWith("$.class") && n.indexOf('$') == n.length - 7 && !n.substring(4).contains("/")
        val entries : Seq[String] =
            if (loc.getPath.endsWith(".jar")) {
                val jar = new java.util.jar.JarFile(new java.io.File(loc.toURI))
                try { import scala.jdk.CollectionConverters._; jar.entries.asScala.map(_.getName).toVector } finally jar.close()
            } else {
                val dir = new java.io.File(new java.io.File(loc.toURI), "cws")
                Option(dir.listFiles).map(_.toVector).getOrElse(Vector()).map("cws/" + _.getName)
            }
        entries.filter(isModule).map(n => n.stripSuffix(".class").replace('/', '.'))
    }

    def count : Int = fields.length
    def describe : String = fields.map { case (o, f) => o.getClass.getSimpleName.stripSuffix("$") + "." + f.getName }.mkString(" ")

    def main(args : Array[String]) : Unit = println(s"$count engine globals: $describe")

    def snapshot() : Array[AnyRef] = fields.map { case (o, f) => f.get(o) }

    def restore(s : Array[AnyRef]) : Unit = {
        var i = 0
        while (i < fields.length) { val (o, f) = fields(i); f.set(o, s(i)); i += 1 }
    }

    /** Run `body` (which may perform actions on a cloned Game) without leaving any change in
     *  the engine's global per-game state. */
    def guarded[T](body : => T) : T = {
        val s = snapshot()
        try body finally restore(s)
    }
}
