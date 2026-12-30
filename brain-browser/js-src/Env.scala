package cws

/** Stand-in for environment variables; the page fills it in before anything else runs. */
object ClientEnv {
    var env : Map[String, String] = Map()
    def getenv(name : String) : String = env.getOrElse(name, null)
}

object TraceLog { def log(msg : String) : Unit = () }
