package cws
object LiveValues {
    def loadAll() : Unit = ()
    def get[T](faction : String, key : String, default : T) : T = default
}
