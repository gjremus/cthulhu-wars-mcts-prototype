name := "CW MCTS Prototype"
version := "0.1"
scalaVersion := "2.13.16"

scalacOptions := Seq(
    "-language:postfixOps",
    "-language:implicitConversions",
    "-Wconf:msg=will become a keyword:s,msg=procedure syntax:s,msg=match may not be exhaustive:s,msg=unreachable code:s,cat=deprecation:s,cat=feature:s"
)

// Engine: pinned fork commit fetched by ./fetch-engine.sh (see ENGINE_COMMIT),
// or any solo/ dir via CW_ENGINE_DIR.  Only top-level solo/*.scala is compiled.
lazy val engineDir = settingKey[File]("engine solo/ directory")
engineDir := sys.env.get("CW_ENGINE_DIR").map(file).getOrElse(baseDirectory.value / "engine" / "solo")

// Browser/JS-only engine files, replaced on the JVM by engine-stubs/.
val jsSpecific = Set(
    "LiveValues.scala",
    "ReflectJS.scala","StatsStub.scala","web.scala","loader.scala",
    "utils.canvas.scala","CthulhuWarsSolo.scala","overlay.scala","hrf.scala",
    "quine.scala","resources.scala","GlyphPlacement.scala","PanelText.scala"
)

Compile / unmanagedSourceDirectories := Seq(baseDirectory.value / ".." / "mcts-src")
Compile / unmanagedSources ++= {
    val soloDir = engineDir.value
    val engine = (soloDir * "*.scala").get.filterNot(f => jsSpecific(f.getName))
    if (engine.isEmpty) sys.error(s"No engine sources in $soloDir - run ./fetch-engine.sh first")
    // JVM stand-ins for browser-only engine objects, added only where the engine lacks them
    // (newer engines define CthulhuWarsSolo/Overlays in Host.scala; older ones don't).
    val text = engine.map(f => IO.read(f)).mkString("\n")
    val stubs = baseDirectory.value / "engine-stubs"
    Seq(
        (stubs / "JvmStubs.scala")       -> !text.contains("object Overlays"),
        (baseDirectory.value / "engine-tests" / "PerGameStateTest.scala") -> text.contains("ttTribePicked"),
        (stubs / "JsStub.scala")         -> text.contains("scala.scalajs"),
        (stubs / "LiveValuesStub.scala") -> (soloDir / "LiveValues.scala").exists
    ).collect { case (f, true) => f } ++ engine
}
Compile / unmanagedSources / excludeFilter := new SimpleFileFilter(f =>
    jsSpecific(f.getName) || f.getAbsolutePath.contains("/target/"))

libraryDependencies += "com.lihaoyi" %% "fastparse" % "3.0.2"
libraryDependencies += "com.lihaoyi" %% "pprint" % "0.7.0"
libraryDependencies += "com.lihaoyi" %% "fansi" % "0.4.0"
libraryDependencies += "org.scala-lang.modules" %% "scala-parallel-collections" % "1.0.4"
libraryDependencies += "org.scala-lang" % "scala-reflect" % scalaVersion.value
// reflection-based deep cloner (no Serializable needed)
libraryDependencies += "io.github.kostaskougios" % "cloning" % "1.10.3"

Compile / sourceGenerators += Def.task {
    val f = (Compile / sourceManaged).value / "info.scala"
    IO.write(f, """package hrf { object BuildInfo { val name = "mcts" ; val version = "0.1" ; val time = 0L ; val seed = "prototypeseed0000" } }""")
    Seq(f)
}.taskValue

run / fork := true
run / javaOptions ++= Seq("-Xmx8g", "-Xss16m")
bspEnabled := false
maxErrors := 60
