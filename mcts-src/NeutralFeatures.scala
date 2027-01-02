package cws

import hrf.colmat._

// NEUTRAL features (CW_NEUTRALS=1, width 0 otherwise). Appended after everything else in both vectors, so a
// brain saved without them loads with the new inputs at weight zero and plays exactly as before.
// Everything here stays zero in an Earth game without neutral units, iGOOs, neutral spellbooks or the options below.
// Facts only. Names, not engine objects, so it also compiles against the older engines the human games ran on.
object NeutralFeatures {
    val enabled : Boolean = sys.env.get("CW_NEUTRALS").exists(_.trim == "1")

    // fixed order: only ever append, up to CardSlots / BookSlots
    private val Cards : Array[String] = Array(
        "Ghast", "Gug", "Shantak", "Star Vampire", "Voonith", "Dimensional Shambler", "Gnorri", "Asteroid Cat", "Cat from Mercury", "Cat from Venus", "Moonbeast", "Giant Blind Albino Penguins",
        "Elder Thing", "Leng Spider", "Satyr", "Servitor of the Outer Gods", "Insects from Shaggai",
        "Dhole", "Great Race of Yith", "Quachil Uttaus", "The Shadow Pharaoh", "Hound of Tindalos", "Brown Jenkin", "Elder Shoggoth", "Cat from Neptune",
        "Byatis", "Abhoth", "Daoloth", "Nyogtha", "Tulzscha", "Y'Golonac", "Azathoth", "Cthugha", "Mother Hydra", "Yig", "Father Dagon", "Ghatanothoa", "The Bloated Woman", "Atlach-Nacha", "Bokrug",
        "Gla'aki", "Hagarg Ryonis", "Dire Yog-Sothoth", "Lavinia Whateley", "Wilbur Whateley", "Wizard Whateley", "Junior Whateley")
    private val Books : Array[String] = Array(
        "Toad of Berkeley", "God of Forgetfulness", "Lost Abhoth", "The Brood", "Cosmic Unity", "Interdimensional", "From Below", "Nyogtha Primed", "Nyogtha Mourning", "Nightmare Web",
        "Ceremony of Annihilation", "The Revelations", "Messenger of Yig", "The Zygote", "The Innsmouth Look", "Firestorm", "Execration of Mu", "Disaster Looms", "Cosmic Web",
        "Doom that Came to Sarnath", "Green Decay", "Nuclear Chaos", "Laziness", "It Walks Unseen", "The Mao Ceremony", "Recriminations", "Shriveling", "Stars Are Right", "Umr at-Tawil", "Undimensioned")
    private val Options : Array[String] = Array("NeutralSpellbooks", "NeutralMonsters", "NeutralTerrors", "IGOOs", "WhateleyClan", "WhateleyTheftAllowed", "BBAlternateSpellbooks", "ANAlternateSpellbooks",
        "DSAlternateSpellbooks", "SleeperEasierSBR", "SleeperEnergyNexusPreBattle", "OpenerYogCurseDie", "TINoFiendWithoutHighPriests", "PrimevalNoGlaciers", "IceAgeAffectsLethargy")
    private val Maps : Array[String] = Array("library3", "library35", "library53", "library5", "yuggoth3", "yuggoth35", "yuggoth53", "yuggoth5", "prim33", "prim35", "prim53", "prim55",
        "shaggai33", "shaggai35", "shaggai53", "shaggai55", "dreamlands33", "dreamlands35", "dreamlands53", "dreamlands55", "earth66")
    private val CardSlots = 60; private val BookSlots = 40; private val OptionSlots = 24; private val MapSlots = 32; private val Numbers = 8
    private val Spare = 128                             // for map mechanics and later factions' own counters
    /** extra action-kind slots after the 256 (4 of those were shared by all the kinds that did not fit) */
    val KindExtra : Int = if (enabled) 192 else 0
    private val ActionSpare = 64
    private def F = Features.numFactions
    private def R = Features.maxRegions

    //  state: free cards | card owner by seat | my units on the map | my units in the pool | others' units on the map | Areas with my / others' iGOO
    //         | books by seat | my books already used | options | map | numbers | spare
    val stateWidth : Int = if (!enabled) 0 else CardSlots * (1 + F + 3) + 2 * R + BookSlots * (F + 1) + OptionSlots + MapSlots + Numbers + Spare
    //  action: (kinds come first) card named | neutral unit acting | book named | neutral units in the Area: mine GOO, others' GOO, my fighters, others' fighters | spare
    val actionWidth : Int = if (!enabled) 0 else KindExtra + 2 * CardSlots + BookSlots + 8 + ActionSpare

    private val cardOf = Cards.zipWithIndex.toMap; private val bookOf = Books.zipWithIndex.toMap; private val optOf = Options.zipWithIndex.toMap; private val mapOf = Maps.zipWithIndex.toMap
    // a faction's own unit can share a name with a neutral one (Firstborn's Ghatanothoa, Sleeper's Abhoth...), so a unit counts only if it is of a loyalty card's class
    private val neutralClass = new java.util.concurrent.ConcurrentHashMap[UnitClass, Integer]()
    private def cardSlot(game : Game, uc : UnitClass) : Int = {
        val v = neutralClass.get(uc); if (v != null) return v
        val c = (game.loyaltyCards ++ game.setup./~(f => game.players(f).loyaltyCards)).find(_.unit == uc)
        if (c.isEmpty) -1 else { val s = cardOf.getOrElse(uc.name, -1); neutralClass.put(uc, s); s }
    }
    private def bookSlot(b : Spellbook) : Int = b match { case n : NeutralSpellbook => bookOf.getOrElse(n.name, -1); case _ => -1 }     // Green Decay is also a Spider book
    private def plays(game : Game) : Boolean = game.loyaltyCards.any || game.setup.exists(f => game.players(f).loyaltyCards.any)

    def writeState(game : Game, me : Faction, a : Array[Double], base : Int) : Unit = {
        if (!enabled) return
        val fs = (Array(me) ++ game.setup.filter(_ != me).toArray[Faction]).take(F); var cur = base
        if (plays(game)) {
            val owned = fs.map(f => game.players(f).loyaltyCards)
            game.loyaltyCards.foreach { c => val s = cardOf.getOrElse(c.unit.name, -1); if (s >= 0 && !owned.exists(_.contains(c))) a(cur + s) = 1.0 }
            fs.indices.foreach(i => owned(i).foreach { c => val s = cardOf.getOrElse(c.unit.name, -1); if (s >= 0) a(cur + CardSlots * (1 + i) + s) = 1.0 })
            val u0 = cur + CardSlots * (1 + F); val r0 = cur + CardSlots * (1 + F + 3)
            val (_, ridx) = Features.regionIndexOf(game)
            game.setup.foreach { f => game.players(f).units.foreach { u =>
                val s = cardSlot(game, u.uclass)
                if (s >= 0) {
                    if (u.region.glyph.onMap) {
                        a(u0 + (if (f == me) 0 else 2 * CardSlots) + s) += 1.0 / 3.0
                        if (u.uclass.utype == GOO) { val i = ridx.getOrElse(u.region, -1); if (i >= 0 && i < R) a(r0 + (if (f == me) 0 else R) + i) = 1.0 }
                    } else if (f == me && u.region == me.reserve) a(u0 + CardSlots + s) += 1.0 / 3.0
                }
            } }
        }
        cur += CardSlots * (1 + F + 3) + 2 * R
        fs.indices.foreach { i => val p = game.players(fs(i)); (p.spellbooks ++ p.upgrades).foreach { b =>
            val s = bookSlot(b)
            if (s >= 0) { a(cur + i * BookSlots + s) = 1.0; if (i == 0 && (p.oncePerGame.contains(b) || p.oncePerTurn.contains(b) || p.oncePerRound.contains(b))) a(cur + F * BookSlots + s) = 1.0 }
        } }
        cur += BookSlots * (F + 1)
        game.options.foreach { o => val s = optOf.getOrElse(o.toString, -1); if (s >= 0) a(cur + s) = 1.0 }
        cur += OptionSlots
        mapOf.get(game.board.id).foreach(i => a(cur + i) = 1.0)
        cur += MapSlots
        val mine = game.players(me).loyaltyCards.filter(c => cardOf.contains(c.unit.name))
        if (mine.any) {
            a(cur) = mine.count(_.unit.utype == GOO) / 2.0; a(cur + 1) = mine.count(_.unit.utype != GOO) / 2.0
            a(cur + 2) = game.players(me).units.count(u => u.region.glyph.onMap && u.uclass.utype != GOO && cardSlot(game, u.uclass) >= 0) / 5.0     // what Otherworld Alliances counts
        }
    }

    /** `kindAt` is the absolute start of this block, where the extra action kinds sit (written by ActionFeatures). */
    def writeAction(game : Game, me : Faction, action : Action, a : Array[Double], kindAt : Int) : Unit = {
        if (!enabled) return
        val cCard = kindAt + KindExtra; val cUnit = cCard + CardSlots; val cBook = cUnit + CardSlots; val cArea = cBook + BookSlots
        val cards = plays(game); var r : Region = null
        def walk(v : Any) : Unit = v match {
            case c : LoyaltyCard => val s = cardOf.getOrElse(c.unit.name, -1); if (s >= 0) a(cCard + s) = 1.0
            case u : UnitRef     => if (cards) { val s = cardSlot(game, u.uclass); if (s >= 0) a(cUnit + s) = 1.0 }
            case u : UnitClass   => if (cards) { val s = cardSlot(game, u); if (s >= 0) a(cUnit + s) = 1.0 }
            case b : Spellbook   => val s = bookSlot(b); if (s >= 0) a(cBook + s) = 1.0
            case x : Region      => r = x                       // the last Area named is where a move ends
            case Some(x)         => walk(x)
            case _               =>
        }
        action.unwrap match { case p : Product => p.productIterator.foreach(walk); case _ => }
        if (cards && r != null && r.glyph.onMap) game.setup.foreach { f =>
            val us = game.players(f).at(r).filter(u => cardSlot(game, u.uclass) >= 0)
            if (us.any) { val o = if (f == me) 0 else 1; if (us.exists(_.uclass.utype == GOO)) a(cArea + o) = 1.0; a(cArea + 2 + o) += us.count(_.uclass.utype != GOO) / 3.0 }
        }
    }
}
