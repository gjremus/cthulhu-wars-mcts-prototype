package cws
import hrf.colmat._
object AllBots {
    val factions : $[Faction] = $(GC, CC, BG, YS, SL, WW, OW, AN, FB, TS, DS)
    def reset() { BotGateLockout.gc(100000) }
    def clear() { Bot3.lastEval = $ }
    def last(g : Game, c : Continue) : $[(Action, Boolean)] = Bot3.lastEval./(e => e.action -> !e.evaluations.exists(v => v.weight != 0 && v.desc != "random"))
    def ask(f : Faction, a : $[Action], g : Game) : Action = f match {
        case GC => BotGC.ask(a, 0.03)(g)
        case CC => BotCC.ask(a, 0.03)(g)
        case BG => Bot3(BG).ask(a, 0.03)(g)
        case YS => BotYS.ask(a, 0.03)(g)
        case SL => BotSL.ask(a, 0.03)(g)
        case WW => BotWW.ask(a, 0.03)(g)
        case OW => BotOW.ask(a, 0.03)(g)
        case AN => BotAN.ask(a, 0.03)(g)
        case FB => BotFB.ask(a, 0.03)(g)
        case TS => BotTS.ask(a, 0.03)(g)
        case DS => BotDS.ask(a, 0.03)(g)
        case _ => println("NO BOT " + f); a.head
    }
}
