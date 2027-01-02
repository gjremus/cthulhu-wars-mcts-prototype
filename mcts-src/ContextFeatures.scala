package cws

import hrf.colmat._

// CONTEXT features (CW_CONTEXT=1, width 0 otherwise so older checkpoints keep their layout).
//
// 2026-12-31: a brain trained on 1.6M bot decisions matched menus and phases well but almost never the
// bots' Moves (2-6%) and Attacks (3-16%). The action encoding said only WHICH Area a move goes to;
// what is IN that Area sat in the state vector, and one hidden layer has to learn "Area 7 is the
// destination AND Area 7 has an enemy Gate with no guard" separately for every Area and map. Several
// facts were in neither vector: Gates nobody controls, which faction each seat is, who still has Power
// to act, and the battle being fought. This file adds
//   * to every action: what is in and next to the Area(s) it names, the acting unit, the faction it
//     targets there, and what negotiation offers add up to;
//   * to the state: the facts above.
// Facts only, no judgement of what is good.
object ContextFeatures {
    val enabled : Boolean = sys.env.get("CW_CONTEXT").exists(_.trim == "1")

    private val Ids : Array[String] = Array("GC", "CC", "BG", "YS", "SL", "WW", "OW", "AN", "FB", "TS", "DS", "TT")
    /** CW_UNKNOWN_FACTIONS=GC,..: play these without telling the brain which faction it is (transfer tests). */
    private val Unknown : Set[String] = sys.env.get("CW_UNKNOWN_FACTIONS").map(_.split(",").map(_.trim).toSet).getOrElse(Set())
    /** Where "which faction am I" sits in the state vector: [lo, hi). */
    def myIdRange : (Int, Int) = { val lo = Features.dim - NeutralFeatures.stateWidth - stateWidth; if (enabled) (lo, lo + IdSlots) else (0, 0) }
    private[cws] val IdSlots = 20                       // spare slots for later factions
    private val Maps = Array("earth33", "earth35", "earth53", "earth55")
    private def F = Features.numFactions
    private def R = Features.maxRegions

    // ---- state ---------------------------------------------------------------------
    // faction ids | power left + hibernating + seat distance per seat | free gates | map | misc | my power steps | my pool | my off-map units | moved, prisoners | battle
    val PowerSteps = 10; val BattleW = 9
    val stateWidth : Int = if (!enabled) 0 else F * IdSlots + F * 3 + R + 6 + 4 + PowerSteps + 2 * Features.unitSlotWidth + 2 + F + R + BattleW

    private def order(game : Game, me : Faction) : Array[Faction] = (Array(me) ++ game.setup.filter(_ != me).toArray[Faction]).take(F)
    private def active(game : Game, f : Faction) : Boolean = { val p = game.players(f); p.power > 0 && !p.hibernating }

    def writeState(game : Game, me : Faction, a : Array[Double], base : Int) : Unit = {
        if (!enabled) return
        implicit val g : Game = game
        val fs = order(game, me); val (regions, ridx) = Features.regionIndexOf(game)
        val seats = game.setup.toArray[Faction]; val mySeat = seats.indexOf(me)
        var cur = base
        fs.indices.foreach { i => val id = Ids.indexOf(fs(i).short); if (id >= 0 && !(i == 0 && Unknown(fs(i).short))) a(cur + i * IdSlots + id) = 1.0 }
        // Tcho-Tcho knows its own tribe (the last three spare id slots): Leng, Tsang, Sarkomand
        if (me.short == "TT" && !Unknown("TT")) { val v = Seq("Leng", "Tsang", "Sarkomand").indexOf(FocusArena.variantOf(game, me)); if (v >= 0) a(cur + IdSlots - 3 + v) = 1.0 }
        cur += F * IdSlots
        fs.indices.foreach { i =>
            if (active(game, fs(i))) a(cur + i * 3) = 1.0
            if (game.players(fs(i)).hibernating) a(cur + i * 3 + 1) = 1.0
            a(cur + i * 3 + 2) = ((seats.indexOf(fs(i)) - mySeat + seats.length) % seats.length) / 5.0
        }
        cur += F * 3
        val held = game.setup./~(f => game.players(f).allGates).toSet
        game.allGates.foreach { r => val i = ridx.getOrElse(r, -1); if (i >= 0 && i < R && !held(r)) a(cur + i) = 1.0 }
        cur += R
        a(cur + { val m = Maps.indexOf(game.board.id); if (m >= 0) m else 5 }) = 1.0
        cur += 6
        val p = game.players(me)
        if (p.acted) a(cur) = 1.0
        if (!game.setup.exists(f => f != me && active(game, f))) a(cur + 1) = 1.0
        a(cur + 2) = game.setup.filter(_ != me).map(f => game.players(f).doom + game.players(f).es.num * 1.67).max / 30.0
        a(cur + 3) = game.setup.filter(_ != me).map(f => game.players(f).power).max / 12.0
        cur += 4
        a(cur + math.max(0, math.min(PowerSteps - 1, p.power))) = 1.0
        cur += PowerSteps
        val slots = Features.slotsOf(me)
        p.units.foreach { u => if (u.region == me.reserve) { val s = slots.getOrElse(u.uclass, -1); if (s >= 0 && s < Features.unitSlotWidth) a(cur + s) += 1.0 / 3.0 } }
        cur += Features.unitSlotWidth
        // my units that are neither on the map, in the pool nor captured (submerged with Cthulhu, and the like)
        p.units.foreach { u => if (!u.region.glyph.onMap && u.region != me.reserve && u.region.glyph != Prison) { val s = slots.getOrElse(u.uclass, -1); if (s >= 0 && s < Features.unitSlotWidth) a(cur + s) += 1.0 / 3.0 } }
        cur += Features.unitSlotWidth
        a(cur) = p.units.count(u => u.region.glyph.onMap && u.state.contains(Moved)) / 5.0
        a(cur + 1) = game.setup.filter(_ != me).map(f => game.players(f).units.count(_.region == me.prison)).sum / 5.0
        cur += 2
        game.battle.foreach { b =>
            val (mine, theirs, opp) = if (b.attacker == me) (b.attackers, b.defenders, b.defender) else (b.defenders, b.attackers, b.attacker)
            val o = fs.indexOf(opp); if (o >= 0) a(cur + o) = 1.0
            val i = ridx.getOrElse(b.arena, -1); if (i >= 0 && i < R) a(cur + F + i) = 1.0
            val c = cur + F + R
            a(c) = 1.0
            if (b.attacker == me) a(c + 1) = 1.0
            if (b.defender == me) a(c + 2) = 1.0
            a(c + 3) = mine.str / 10.0; a(c + 4) = theirs.str / 10.0
            a(c + 5) = mine.rolls.count(_ == Kill) / 5.0; a(c + 6) = mine.rolls.count(_ == Pain) / 5.0
            a(c + 7) = theirs.rolls.count(_ == Kill) / 5.0; a(c + 8) = theirs.rolls.count(_ == Pain) / 5.0
        }
    }

    // ---- action --------------------------------------------------------------------
    private val RegionBase = 42
    private def RegionW = RegionBase + Features.unitSlotWidth + F      // + my units by class + seat of the gate's owner
    private val UnitW = 10; private val TargetW = 7; private val OfferW = 3
    val actionWidth : Int = if (!enabled) 0 else 2 * RegionW + UnitW + TargetW + OfferW + F + F

    private def count(us : $[UnitFigure], t : UnitType) : Int = us.count(_.uclass.utype == t)
    private def fighters(us : $[UnitFigure]) : Int = us.count(u => u.uclass.utype == Monster || u.uclass.utype == Terror)

    // All candidates of one decision ask about the same few Areas. The cache is dropped as soon as the
    // game, the deciding faction or anything these facts depend on (units, Gates, Power, Doom) changes.
    private final class Cache { var game : Game = null; var me : Faction = null; var stamp = 0; val m = new java.util.HashMap[Region, Array[Double]]() }
    private val caches = ThreadLocal.withInitial[Cache](() => new Cache)
    private def stamp(game : Game) : Int = {
        var h = 17
        game.setup.foreach { f =>
            val p = game.players(f)
            h = h * 31 + p.power; h = h * 31 + p.doom; h = h * 31 + (if (p.hibernating) 1 else 0); h = h * 31 + p.spellbooks.num
            p.units.foreach { u => h = h * 31 + System.identityHashCode(u.region) }
            p.allGates.foreach { r => h = h * 31 + System.identityHashCode(r) }
        }
        game.allGates.foreach { r => h = h * 31 + System.identityHashCode(r) }
        h * 31 + game.desecrated.num
    }
    private def region(game : Game, me : Faction, fs : Array[Faction], r : Region, a : Array[Double], c : Int) : Unit = {
        val k = caches.get; val st = stamp(game)
        if ((k.game ne game) || k.me != me || k.stamp != st) { k.game = game; k.me = me; k.stamp = st; k.m.clear() }
        var v = k.m.get(r)
        if (v == null) { v = new Array[Double](RegionW); compute(game, me, fs, r, v, 0); k.m.put(r, v) }
        System.arraycopy(v, 0, a, c, RegionW)
    }
    private def compute(game : Game, me : Faction, fs : Array[Faction], r : Region, a : Array[Double], c : Int) : Unit = {
        implicit val g : Game = game
        val p = game.players(me)
        val mine = p.at(r)
        val foes = game.setup.filter(_ != me)
        val there = foes.map(f => f -> game.players(f).at(r)).filter(_._2.nonEmpty)
        val owner = game.setup.find(f => game.players(f).allGates.contains(r))
        val myGoo = count(mine, GOO); val myF = fighters(mine); val myC = count(mine, Cultist)
        a(c) = 1.0
        if (game.allGates.contains(r)) a(c + 1) = 1.0
        owner match {
            case Some(`me`) => a(c + 2) = 1.0
            case Some(f)    =>
                a(c + 3) = 1.0
                val i = fs.indexOf(f); if (i >= 0) a(c + RegionBase + Features.unitSlotWidth + i) = 1.0
                val q = game.players(f); a(c + 5) = q.power / 12.0; a(c + 6) = q.doom / 30.0; a(c + 7) = f.strength(q.at(r), me) / 10.0
                if (count(q.at(r), GOO) > 0) a(c + 8) = 1.0
                if (fighters(q.at(r)) > 0) a(c + 9) = 1.0
            case None       => if (game.allGates.contains(r)) a(c + 4) = 1.0
        }
        a(c + 10) = myC / 3.0; a(c + 11) = myF / 3.0; if (myGoo > 0) a(c + 12) = 1.0
        if (mine.isEmpty) a(c + 13) = 1.0
        if (myC == 1) a(c + 14) = 1.0
        if (mine.num == 1) a(c + 15) = 1.0
        val myS = if (mine.isEmpty) 0 else me.strength(mine, foes.head)
        a(c + 16) = myS / 10.0
        var fc = 0; var ff = 0; var sum = 0; var top = 0; var canTake = false; var canTakeNow = false; var exposed = 0
        there.foreach { case (f, us) =>
            val goo = count(us, GOO) > 0; val fi = fighters(us); val cu = count(us, Cultist); val s = f.strength(us, me)
            fc += cu; ff += fi; sum += s; top = math.max(top, s); if (goo) a(c + 17) = 1.0
            if (myGoo == 0 && (goo || (myF == 0 && fi > 0))) { canTake = true; if (active(game, f)) canTakeNow = true }
            if (!goo && cu > 0) { if (fi == 0) exposed += cu; a(c + 18) = 1.0 }
        }
        if (there.isEmpty) a(c + 19) = 1.0
        a(c + 20) = fc / 3.0; a(c + 21) = ff / 3.0; a(c + 22) = sum / 10.0; a(c + 23) = top / 10.0
        if (canTake) a(c + 24) = 1.0
        if (canTakeNow) a(c + 25) = 1.0
        a(c + 26) = exposed / 3.0
        if (myC > 0 && canTakeNow) a(c + 27) = 1.0
        if (r.glyph == Ocean) a(c + 28) = 1.0
        if (game.starting.get(me).contains(r)) a(c + 29) = 1.0
        if (foes.exists(f => game.starting.get(f).contains(r))) a(c + 30) = 1.0
        if (game.desecrated.contains(r)) a(c + 31) = 1.0
        if (myS > top) a(c + 32) = 1.0
        // next to it
        val near = if (r.glyph.onMap) game.board.connected(r).filter(_.glyph.onMap) else $[Region]()
        val held = game.setup./~(f => game.players(f).allGates)
        a(c + 33) = near.count(n => game.allGates.contains(n) && !held.contains(n)) / 2.0
        a(c + 34) = near.count(n => p.allGates.contains(n)) / 3.0
        a(c + 35) = near.count(n => held.contains(n) && !p.allGates.contains(n)) / 3.0
        val nm = near./~(n => p.at(n)); a(c + 36) = count(nm, Cultist) / 3.0; a(c + 37) = fighters(nm) / 3.0; if (count(nm, GOO) > 0) a(c + 38) = 1.0
        foes.foreach { f =>
            val us = near./~(n => game.players(f).at(n))
            if (count(us, GOO) > 0) { a(c + 39) = 1.0; if (active(game, f)) a(c + 40) = 1.0 }
            if (fighters(us) > 0 && active(game, f)) a(c + 41) = 1.0
        }
        val slots = Features.slotsOf(me)
        mine.foreach { u => val s = slots.getOrElse(u.uclass, -1); if (s >= 0 && s < Features.unitSlotWidth) a(c + RegionBase + s) += 1.0 / 3.0 }
    }

    def writeAction(game : Game, me : Faction, action : Action, a : Array[Double], base : Int) : Unit = {
        if (!enabled) return
        implicit val g : Game = game
        val fs = order(game, me)
        var rs = List[Region](); var ref : UnitRef = null; var target : Faction = null
        var offers = 0.0; var hasOffers = false; var myOffer = 0.0
        val cUnit = base + 2 * RegionW; val cTarget = cUnit + UnitW; val cOffer = cTarget + TargetW; val cOrder = cOffer + OfferW; val cBook = cOrder + F
        def walk(v : Any) : Unit = v match {
            case r : Region  => rs = rs :+ r
            case u : UnitRef => if (ref == null) ref = u
            case f : Faction => if (f != me && target == null) target = f
            case s : Spellbook =>
                if (!EngineCompat.libraryOf(game, me).contains(s)) {
                    val i = fs.indexWhere(f => f != me && (f.abilities.contains(s) || EngineCompat.libraryOf(game, f).contains(s)))
                    if (i >= 0) a(cBook + i) = 1.0
                }
            case Some(x)     => walk(x)
            case l : List[_] => l match {
                case (f : Faction) :: rest => if (rest.nonEmpty) rest.head match { case n : Faction => val i = fs.indexOf(n); if (i >= 0) a(cOrder + i) = 1.0; case _ => }
                case _ => l.foreach {
                    case o : Product if o.productArity >= 2 && o.productElement(0).isInstanceOf[Faction] =>
                        val n = o.productIterator.collect { case i : Int => i }.sum
                        hasOffers = true; offers += n; if (o.productElement(0) == me) myOffer += n
                    case _ =>
                }
            }
            case _ =>
        }
        action.unwrap match { case p : Product => p.productIterator.foreach(walk); case _ => }
        val unit : UnitFigure = if (ref == null) null else game.players(ref.faction).units.find(u => u.uclass == ref.uclass && u.index == ref.index).orNull
        // an action that names only a unit (kills, pains, sacrifices) is about the Area the unit is in
        if (rs.isEmpty && unit != null && unit.region.glyph.onMap) rs = List(unit.region)
        rs.take(2).zipWithIndex.foreach { case (r, i) => if (r.glyph.onMap) region(game, me, fs, r, a, base + i * RegionW) }
        if (unit != null) {
            a(cUnit) = 1.0
            if (unit.faction == me) a(cUnit + 1) = 1.0
            if (unit.onGate) a(cUnit + 2) = 1.0
            if (unit.state.contains(Moved)) a(cUnit + 3) = 1.0
            if (unit.health != Alive) a(cUnit + 4) = 1.0
            if (unit.health == Pained) a(cUnit + 5) = 1.0
            a(cUnit + 6) = unit.uclass.cost / 10.0
            val with_ = game.players(unit.faction).at(unit.region)
            if (unit.region.glyph.onMap) {
                if (unit.uclass.utype == Cultist && count(with_, Cultist) == 1) a(cUnit + 7) = 1.0
                if (unit.uclass.utype != Cultist && count(with_, Cultist) > 0 && fighters(with_) + count(with_, GOO) == 1) a(cUnit + 8) = 1.0
                if (game.players(unit.faction).allGates.contains(unit.region)) a(cUnit + 9) = 1.0
            }
        }
        if (target != null && game.setup.contains(target)) {
            val q = game.players(target); a(cTarget) = 1.0; a(cTarget + 1) = q.power / 12.0; a(cTarget + 2) = q.doom / 30.0
            rs.headOption.filter(_.glyph.onMap).foreach { r =>
                val us = q.at(r); val mine = game.players(me).at(r)
                val s = if (us.isEmpty) 0 else target.strength(us, me); val m = if (mine.isEmpty) 0 else me.strength(mine, target)
                a(cTarget + 3) = s / 10.0; a(cTarget + 4) = (m - s) / 10.0; a(cTarget + 5) = us.num / 5.0; if (count(us, GOO) > 0) a(cTarget + 6) = 1.0
            }
        }
        if (hasOffers) { a(cOffer) = 1.0; a(cOffer + 1) = offers / 6.0; a(cOffer + 2) = myOffer / 6.0 }
    }
}
