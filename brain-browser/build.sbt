// Browser (Scala.js) build of the brain: the pinned engine + the search from ../mcts-src, for speed
// tests. Not the live game. See README.md.
enablePlugins(ScalaJSPlugin)

name := "CW brain browser"
version := "0.1"
scalaVersion := "2.13.16"
scalacOptions := Seq("-language:postfixOps", "-language:implicitConversions",
    "-Wconf:msg=will become a keyword:s,msg=procedure syntax:s,msg=match may not be exhaustive:s,msg=unreachable code:s,cat=deprecation:s,cat=feature:s")

// UI-only engine files; engine-stubs + the top of Host.scala stand in for what the rules need from them.
val uiOnly = Set("LiveValues.scala", "ReflectStub.scala", "Stats.scala", "web.scala", "loader.scala", "utils.canvas.scala",
    "CthulhuWarsSolo.scala", "overlay.scala", "hrf.scala", "quine.scala", "resources.scala", "GlyphPlacement.scala", "PanelText.scala", "Host.scala")
val brainFiles = Seq("ActionEffects", "ActionFeatures", "EncodingLayout", "Engine", "Evaluator", "FactionScoring", "GameLog",
    "GameMetrics", "GreedyPolicy", "MCTS", "Outcome", "PolicyModel", "SelfPlay", "Shaping", "SpeedProbe", "WeightsConfig")

Compile / unmanagedSourceDirectories := Seq(baseDirectory.value / "js-src")
Compile / unmanagedSources ++= {
    val solo = sys.env.get("CW_ENGINE_DIR").map(file).getOrElse(baseDirectory.value / ".." / "build" / "engine" / "solo")
    (solo * "*.scala").get.filterNot(f => uiOnly(f.getName)) :+ (baseDirectory.value / ".." / "build" / "engine-stubs" / "LiveValuesStub.scala")
}
// The brain sources are used as they are, minus the blocks marked JVM-ONLY and with the environment
// (which a browser does not have) read from ClientEnv.
Compile / sourceGenerators += Def.task {
    val out = (Compile / sourceManaged).value
    val src = baseDirectory.value / ".." / "mcts-src"
    val solo = sys.env.get("CW_ENGINE_DIR").map(file).getOrElse(baseDirectory.value / ".." / "build" / "engine" / "solo")
    def put(name : String, text : String) : File = { val f = out / name; if (!f.exists || IO.read(f) != text) IO.write(f, text); f }
    val brain = brainFiles.map { n =>
        var keep = true
        val text = IO.readLines(src / (n + ".scala")).filter { l =>
            if (l.contains("JVM-ONLY-BEGIN")) keep = false
            val k = keep && !l.contains("JVM-ONLY-LINE")
            if (l.contains("JVM-ONLY-END")) keep = true
            k
        }.mkString("\n").replace("sys.env", "ClientEnv.env").replace("scala.collection.concurrent.TrieMap", "scala.collection.mutable.HashMap").replace("System.getenv(", "ClientEnv.getenv(")
        put(n + ".scala", text)
    }
    val host = IO.readLines(solo / "Host.scala").takeWhile(!_.contains("def main(")).filterNot(_.contains("scala.collection.parallel")).mkString("\n") + "\n}\n"
    val info = put("info.scala", """package hrf { object BuildInfo { val name = "brain" ; val version = "0.1" ; val time = 0L ; val seed = "prototypeseed0000" } }""")
    brain ++ Seq(put("Host.scala", host), info)
}.taskValue

libraryDependencies ++= Seq("com.lihaoyi" %%% "fastparse" % "3.0.2", "com.lihaoyi" %%% "pprint" % "0.7.0", "com.lihaoyi" %%% "fansi" % "0.4.0")

// Field names must survive (DeepCopy and EngineGlobals read them), so no Closure compiler or minifying.
scalaJSLinkerConfig ~= { _.withClosureCompiler(false).withMinify(false).withSourceMap(false) }
Compile / fullLinkJS / scalaJSLinkerConfig ~= { _.withClosureCompiler(false).withMinify(false).withSourceMap(false) }
bspEnabled := false
maxErrors := 60
