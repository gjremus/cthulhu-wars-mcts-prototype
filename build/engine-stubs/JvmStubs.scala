package cws
object CthulhuWarsSolo {
    val DottedLine = "............................................................................................................................................................................................................................................"
    val DoubleLine = "======================================================================================================================="
}
object Overlays {
    var currentGame : Option[Game] = None
    def imageSource(s : String) : String = s
    def onExternalClick(s : Any*) : Unit = ()
    def refreshIfShowing() : Unit = ()
    def refreshMoonIfShowing(a : Any*) : Unit = ()
    def fbeTintedBackground(a : Any*) : String = ""
}
