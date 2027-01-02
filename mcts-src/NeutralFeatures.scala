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
    // ---- what each card does ----
    // combat as printed (dice; -1 = depends on the position), fixed Pains, and its powers by kind:
    //  0 takes or gains Power   1 gains Doom   2 gains Elder Signs   3 takes Power / Doom / Signs from enemies   4 moves or is placed without the normal limits
    //  5 adds Cultists of mine  6 changes battle results  7 captures more  8 moves or disables enemy Cultists   9 blocks enemy books, Gates or GOO powers
    // 10 replaces units or awakens GOOs  11 pays off when it dies  12 helps an enemy (gift, or when it dies)  13 makes or costs Gates  14 cannot do something ordinary  15 about Rituals
    private val Traits : Map[String, (Int, Set[Int])] = Map(
        "Ghast" -> (0, Set(4)), "Gug" -> (3, Set(14)), "Shantak" -> (2, Set(4)), "Star Vampire" -> (1, Set(0, 1, 3)), "Voonith" -> (1, Set(6)), "Dimensional Shambler" -> (2, Set(4)),
        "Gnorri" -> (2, Set(1)), "Asteroid Cat" -> (1, Set(9)), "Cat from Mercury" -> (1, Set(5, 10)), "Cat from Venus" -> (1, Set(0, 7)), "Moonbeast" -> (0, Set(9)),
        "Giant Blind Albino Penguins" -> (-2, Set(4, 6)), "Elder Thing" -> (2, Set(9)), "Leng Spider" -> (1, Set(6)), "Satyr" -> (1, Set(5)), "Servitor of the Outer Gods" -> (-1, Set(9, 12)),
        "Insects from Shaggai" -> (0, Set(8)), "Dhole" -> (5, Set(2, 11, 12)), "Great Race of Yith" -> (3, Set(0, 7)), "Quachil Uttaus" -> (1, Set(2)), "The Shadow Pharaoh" -> (2, Set(9)),
        "Hound of Tindalos" -> (4, Set(4, 14)), "Brown Jenkin" -> (0, Set(0, 4)), "Elder Shoggoth" -> (2, Set(10, 12)), "Cat from Neptune" -> (1, Set(11, 15)),
        "Byatis" -> (4, Set(2, 14)), "Abhoth" -> (-1, Set(4, 13)), "Daoloth" -> (0, Set(6, 13)), "Nyogtha" -> (4, Set(4)), "Tulzscha" -> (1, Set(0, 1, 2, 15)), "Y'Golonac" -> (1, Set(10, 12)),
        "Azathoth" -> (-1, Set(0, 2)), "Cthugha" -> (-1, Set(0, 2)), "Mother Hydra" -> (-1, Set(5, 8)), "Yig" -> (2, Set(0, 1, 6)), "Father Dagon" -> (-1, Set(0, 8)), "Ghatanothoa" -> (-1, Set(8)),
        "The Bloated Woman" -> (1, Set(2)), "Atlach-Nacha" -> (4, Set()), "Bokrug" -> (1, Set(3, 11)), "Gla'aki" -> (0, Set(0, 2)), "Hagarg Ryonis" -> (0, Set(2, 3, 6)), "Dire Yog-Sothoth" -> (-1, Set(4, 7)),
        "Lavinia Whateley" -> (0, Set(0, 14)), "Wilbur Whateley" -> (0, Set(13, 15)), "Wizard Whateley" -> (0, Set(0, 5, 10)), "Junior Whateley" -> (4, Set(10)))
    private val TraitW = 28

    /** results a side adds without rolling, for every faction and neutral unit: (my Kills, my Pains, enemy Kills taken away). Vooniths are counted apart (they fill up to a minimum). */
    private def fixed(game : Game, f : Faction, us : $[UnitFigure]) : (Int, Int, Int) = {
        var k = 0; var p = 0; var less = 0
        def has(n : String) = us.exists(u => u.uclass.name == n && u.health != Zeroed)
        if (has("Hagarg Ryonis")) p += 3
        if (f.short == "BB" && has("Bastet")) { k += 1; less += 1 }
        if (has("Queen Nitokris")) p += int(game, "swHunger")
        if (has("Black Sphinx") && !game.setup.exists(x => x != f && game.players(x).at(us.head.region).exists(_.uclass.name == "Elder Thing"))) { k += 1; p += int(game, "swHunger") }
        if ((f.short == "DGT" || f.short == "TRB") && has("Death") && game.players(f).spellbooks.exists(b => b.name == "The Pale Rider" && !flipped(game, b))) k += 1
        (k, p, less)
    }
    private def flipped(game : Game, b : Spellbook) : Boolean = get(game, "trbFlipped") match { case s : Set[_] => s.exists(_ == b); case _ => false }

    // ---- who the enemies are: every faction, book and unit class has its own fixed input ----
    private val Who = Array("GC", "CC", "BG", "YS", "SL", "WW", "OW", "AN", "FB", "TS", "DS", "TT", "BB", "TI", "FBE", "DC", "CS", "DGT", "FM", "PRM", "SW", "TB", "TRB", "XSS")
    private val WhoW = 28; private val WhoBooks = 20; private val WhoUnits = 10
    private val baseBooks = new java.util.concurrent.ConcurrentHashMap[Faction, List[Spellbook]]()
    private def booksOf(game : Game, f : Faction) : List[Spellbook] = baseBooks.computeIfAbsent(f, x =>
        x.abilities.toList ++ (x.getClass.getMethods.find(m => m.getName == "baseLibrary" && m.getParameterCount == 0).map(_.invoke(x)) match { case Some(l : List[_]) => l.collect { case b : Spellbook => b }; case _ => EngineCompat.libraryOf(game, x).toList }))
    /** 0-13 the normal books and innate powers, 14-19 the alternate book in that library position */
    private def whoBook(game : Game, f : Faction, b : Spellbook) : Int = { val i = booksOf(game, f).indexOf(b); if (i >= 0) { if (i < 14) i else -1 } else { val j = EngineCompat.libraryOf(game, f).indexOf(b); if (j >= 0 && j < 6) 14 + j else -1 } }
    /** the faction's innate powers and the books it has earned */
    private def writeBooks(game : Game, f : Faction, a : Array[Double], at : Int) : Unit = { val w = Who.indexOf(f.short); if (w >= 0) (f.abilities ++ game.players(f).spellbooks).foreach { b => val s = whoBook(game, f, b); if (s >= 0) a(at + w * WhoBooks + s) = 1.0 } }
    /** the dice one unit rolls now */
    private def dice(game : Game, u : UnitFigure, me : Faction) : Int = { implicit val g : Game = game; u.faction.strength($(u), if (u.faction == me) game.setup.find(_ != me).get else me) }

    /** game counters that older engines do not have */
    private val getters = new java.util.concurrent.ConcurrentHashMap[String, Option[java.lang.reflect.Method]]()
    private def get(game : Game, n : String) : Any = getters.computeIfAbsent(n, k => classOf[Game].getMethods.find(m => m.getName == k && m.getParameterCount == 0)).map(_.invoke(game)).orNull
    private def int(game : Game, n : String) : Int = get(game, n) match { case i : Int => i; case l : List[_] => l.size; case _ => 0 }

    // ---- how close each iGOO's spellbook is ----
    private val BookOfGoo : Array[(String, String)] = Array("Byatis" -> "God of Forgetfulness", "Abhoth" -> "The Brood", "Daoloth" -> "Interdimensional", "Nyogtha" -> "Nightmare Web", "Tulzscha" -> "Ceremony of Annihilation",
        "Y'Golonac" -> "The Revelations", "Azathoth" -> "Nuclear Chaos", "Cthugha" -> "Firestorm", "Mother Hydra" -> "The Zygote", "Yig" -> "Messenger of Yig", "Father Dagon" -> "The Innsmouth Look",
        "Ghatanothoa" -> "Execration of Mu", "The Bloated Woman" -> "Disaster Looms", "Atlach-Nacha" -> "Cosmic Web", "Bokrug" -> "Doom that Came to Sarnath", "Gla'aki" -> "Green Decay",
        "Hagarg Ryonis" -> "Laziness", "Dire Yog-Sothoth" -> "It Walks Unseen")
    private val GooSlots = 22
    /** 0..1 for `f`, from the engine's own conditions; 1 = met now or by an action it can pay for. With `f` not owning the iGOO: how close it would be. */
    private def progress(game : Game, f : Faction, goo : String) : Double = {
        implicit val g : Game = game
        val p = game.players(f); val on = p.units.filter(_.region.glyph.onMap); val others = game.setup.filter(_ != f)
        def goos(x : Faction, r : Region) = game.players(x).at(r).count(_.uclass.utype == GOO)
        def ocean(x : Faction) = game.players(x).units.count(u => u.region.glyph == Ocean && u.uclass.utype == GOO)
        def facing(mine : UnitFigure => Boolean, theirs : UnitFigure => Boolean) : Double = if (on.exists(u => mine(u) && others.exists(o => game.players(o).at(u.region).exists(theirs)))) 0.5 else 0.0
        def isGoo(u : UnitFigure) = u.uclass.utype == GOO
        val v = goo match {
            case "Byatis"            => facing(_.uclass.name == goo, _ => true)
            case "Abhoth"            => val m = on.filter(_.uclass.utype == Monster); math.max(m.map(_.uclass).distinct.num / 4.0, m.num / 8.0)
            case "Daoloth"           => if (game.setup.exists(x => game.players(x).units.exists(u => isGoo(u) && u.region.glyph.onMap && game.setup.exists(y => y != x && goos(y, u.region) > 0)))) 0.5 else 0.0
            case "Nyogtha"           => facing(_.uclass.name == goo, isGoo)
            case "Cthugha"           => facing(isGoo, isGoo)
            case "Tulzscha"          => if (p.power > 0) 1.0 else 0.0
            case "Azathoth"          => game.setup.count(x => game.players(x).units.exists(u => isGoo(u) && u.region.glyph.onMap)).toDouble / game.setup.num
            case "Mother Hydra"      => if (ocean(f) == 0 || others.exists(ocean(_) == 0)) 1.0 else 0.0
            case "Yig"               => if (p.allGates.any) 1.0 else 0.0
            case "Father Dagon"      => p.units.count(_.region.glyph == Ocean) / 8.0
            case "Ghatanothoa"       => if (p.allGates.num + on.count(_.uclass.utype == Cultist) < 6) 1.0 else p.power / 4.0
            case "The Bloated Woman" => p.spellbooks.num / 6.0
            case "Atlach-Nacha"      => int(game, "webTokens") / 6.0
            case "Bokrug"            => 1.0
            case "Gla'aki"           => if (others.exists(game.players(_).power == 0)) 0.0 else 1.0 - p.power / 12.0
            case "Hagarg Ryonis"     => 1.0 - p.power / 12.0
            case "Dire Yog-Sothoth"  => (0 +: on.filter(isGoo).map(u => others.map(goos(_, u.region)).sum).toList).max / 2.0
            case _                   => 0.0                                                     // The Revelations comes from Y'Golonac changing hands
        }
        math.max(0.0, math.min(1.0, v))
    }

    private val CardSlots = 60; private val BookSlots = 40; private val OptionSlots = 24; private val MapSlots = 32; private val Numbers = 8
    private val Spare = 128                             // for map mechanics and later factions' own counters
    /** extra action-kind slots after the 256 (4 of those were shared by all the kinds that did not fit) */
    val KindExtra : Int = if (enabled) 192 else 0
    private val ActionSpare = 64
    private def F = Features.numFactions
    private def R = Features.maxRegions

    //  state: free cards | card owner by seat | my units on the map | my units in the pool | others' units on the map | Areas with my / others' iGOO
    //         | books by seat | my books already used | options | map | numbers | iGOO books: I still need it, how close I am, an enemy owner still needs it
    //         | enemies' innate powers and earned books | dice one unit of each class rolls now, by seat | spare
    val stateWidth : Int = if (!enabled) 0 else CardSlots * (1 + F + 3) + 2 * R + BookSlots * (F + 1) + OptionSlots + MapSlots + Numbers + 3 * GooSlots + WhoW * WhoBooks + F * WhoUnits + Spare
    //  action: (kinds come first) card named | neutral unit acting | book named | neutral units in the Area: mine GOO, others' GOO, my fighters, others' fighters
    //         | what the card or unit does | battle outlook in the Area with fixed results | neutral changes this move makes
    //         | the enemies in the Area (or the one targeted): which factions, their innate powers and earned books, their units by class | spare
    val actionWidth : Int = if (!enabled) 0 else KindExtra + 2 * CardSlots + BookSlots + 8 + TraitW + 12 + 8 + WhoW * (1 + WhoBooks + WhoUnits) + ActionSpare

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
        if (plays(game)) {
            a(cur + 3) = int(game, "webTokens") / 6.0; a(cur + 4) = int(game, "azathothGlyphPosition") / 10.0
            a(cur + 5) = game.players(me).units.count(u => u.uclass.name == "Filth" && u.region.glyph.onMap) / 5.0
            a(cur + 6) = game.setup.filter(_ != me).map(f => game.players(f).units.count(u => u.uclass.name == "Filth" && u.region.glyph.onMap)).sum / 5.0
            val c = cur + Numbers
            BookOfGoo.indices.foreach { i =>
                val (goo, book) = BookOfGoo(i)
                def owns(f : Faction) = game.players(f).loyaltyCards.exists(x => x.unit.name == goo && x.isInstanceOf[IGOOLoyaltyCard])
                def lacks(f : Faction) = !game.players(f).upgrades.exists(_.name == book)
                val inGame = game.loyaltyCards.exists(x => x.unit.name == goo && x.isInstanceOf[IGOOLoyaltyCard]); val enemy = game.setup.find(f => f != me && owns(f))
                if (owns(me)) { if (lacks(me)) { a(c + i) = 1.0; a(c + GooSlots + i) = progress(game, me, goo) } }
                else if (enemy.isDefined) { if (lacks(enemy.get)) a(c + 2 * GooSlots + i) = 1.0 }
                else if (inGame) a(c + GooSlots + i) = progress(game, me, goo)
            }
        }
        // --- the enemies' powers, and everyone's combat unit by unit (many units' dice depend on the position)
        val cW = cur + Numbers + 3 * GooSlots; val cD = cW + WhoW * WhoBooks
        fs.indices.foreach { i => if (i > 0) writeBooks(game, fs(i), a, cW)
            val slots = Features.slotsOf(fs(i)); val done = new Array[Boolean](WhoUnits)
            game.players(fs(i)).units.foreach { u => val s = slots.getOrElse(u.uclass, -1); if (s >= 0 && s < WhoUnits && !done(s) && u.region.glyph.onMap) { done(s) = true; a(cD + i * WhoUnits + s) = dice(game, u, me) / 6.0 } } }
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
        val cards = plays(game); var r : Region = null; var card : LoyaltyCard = null; var ref : UnitRef = null; var target : Faction = null
        val allCards = if (cards) game.loyaltyCards ++ game.setup./~(f => game.players(f).loyaltyCards) else $[LoyaltyCard]()
        def walk(v : Any) : Unit = v match {
            case c : LoyaltyCard => val s = cardOf.getOrElse(c.unit.name, -1); if (s >= 0) { a(cCard + s) = 1.0; card = c }
            case u : UnitRef     => if (ref == null) ref = u; if (cards) { val s = cardSlot(game, u.uclass); if (s >= 0) a(cUnit + s) = 1.0 }
            case u : UnitClass   => if (cards) { val s = cardSlot(game, u); if (s >= 0) a(cUnit + s) = 1.0 }
            case b : Spellbook   => val s = bookSlot(b); if (s >= 0) a(cBook + s) = 1.0
            case x : Region      => r = x                       // the last Area named is where a move ends
            case f : Faction     => if (f != me && target == null) target = f
            case Some(x)         => walk(x)
            case _               =>
        }
        action.unwrap match { case p : Product => p.productIterator.foreach(walk); case _ => }
        if (cards && r != null && r.glyph.onMap) game.setup.foreach { f =>
            val us = game.players(f).at(r).filter(u => cardSlot(game, u.uclass) >= 0)
            if (us.any) { val o = if (f == me) 0 else 1; if (us.exists(_.uclass.utype == GOO)) a(cArea + o) = 1.0; a(cArea + 2 + o) += us.count(_.uclass.utype != GOO) / 3.0 }
        }
        // --- what the card or unit does -----------------------------------------------
        val cT = cArea + 8
        val unit : UnitFigure = if (ref == null) null else game.players(ref.faction).units.find(u => u.uclass == ref.uclass && u.index == ref.index).orNull
        if (unit != null && unit.region.glyph.onMap) {
            a(cT + 23) = dice(game, unit, me) / 6.0; val (k, p, l) = fixed(game, unit.faction, $(unit)); a(cT + 24) = k; a(cT + 25) = p / 3.0; a(cT + 26) = l      // what it brings to a battle right now
        }
        if (cards) {
            if (card == null) { val uc = action.unwrap match { case p : Product => p.productIterator.collectFirst { case u : UnitClass => u; case u : UnitRef => u.uclass }; case _ => None }; card = uc.flatMap(u => allCards.find(_.unit == u)).orNull }
            if (card != null) Traits.get(card.unit.name).foreach { case (dice, kinds) =>
                a(cT) = 1.0; a(cT + 1) = dice / 6.0; if (Set("Abhoth", "Azathoth", "Cthugha", "Mother Hydra", "Father Dagon", "Ghatanothoa", "Dire Yog-Sothoth", "Nyogtha")(card.unit.name)) a(cT + 2) = 1.0
                a(cT + 3) = card.cost / 6.0; a(cT + 4) = card.quantity / 4.0; a(cT + 5) = card.power / 6.0; a(cT + 6) = card.doom / 4.0
                kinds.foreach(k => a(cT + 7 + k) = 1.0)
            }
        }
        // --- the battle this Area would give ------------------------------------------
        // dice are in the context block already; this adds the results that need no dice. Kill = 1 die in 6, Pain = 2 in 6.
        val cB = cT + TraitW
        if (r == null && unit != null) r = unit.region                       // kills, pains and the like name only the unit
        if (r != null && r.glyph.onMap) {
            implicit val g : Game = game
            val foes = game.setup.filter(f => f != me && game.players(f).at(r).any); val foe = if (target != null && foes.contains(target)) target else if (ref != null && foes.contains(ref.faction)) ref.faction else if (foes.any) foes.maxBy(f => f.strength(game.players(f).at(r), me)) else null
            val my = game.players(me).at(r); val (mk, mp, ml) = fixed(game, me, my)
            val (tk, tp, tl) = if (foe == null) (0, 0, 0) else fixed(game, foe, game.players(foe).at(r))
            locally {
                val md = if (my.any && foe != null) math.max(0, me.strength(my, foe)) else 0; val td = if (foe != null) math.max(0, foe.strength(game.players(foe).at(r), me)) else 0
                val mV = my.count(_.uclass.name == "Voonith"); val tV = if (foe == null) 0 else game.players(foe).at(r).count(_.uclass.name == "Voonith")
                a(cB) = mk / 2.0; a(cB + 1) = mp / 3.0; a(cB + 2) = ml; a(cB + 3) = tk / 2.0; a(cB + 4) = tp / 3.0; a(cB + 5) = tl
                a(cB + 6) = math.max(mV, math.max(0.0, md / 6.0 + mk - tl)) / 3.0; a(cB + 7) = (md / 3.0 + mp) / 3.0
                a(cB + 8) = math.max(tV, math.max(0.0, td / 6.0 + tk - ml)) / 3.0; a(cB + 9) = (td / 3.0 + tp) / 3.0
                a(cB + 10) = my.num / 5.0; a(cB + 11) = if (foe == null) 0.0 else game.players(foe).at(r).num / 5.0
            }
        }
        // --- neutral changes this move makes ------------------------------------------
        val cE = cB + 12; val after = if (cards) ActionEffects.lastAfter.get else null
        if (after != null) {
            val p = game.players(me); val q = after.players(me)
            a(cE) = q.upgrades.num - p.upgrades.num                                                       // earns an iGOO or neutral spellbook
            a(cE + 1) = q.loyaltyCards.num - p.loyaltyCards.num
            def onMap(g : Game, pl : Player) = pl.units.count(u => u.region.glyph.onMap && cardSlot(g, u.uclass) >= 0)
            a(cE + 2) = (onMap(after, q) - onMap(game, p)) / 3.0
            BookOfGoo.foreach { case (goo, book) => if (p.loyaltyCards.exists(x => x.unit.name == goo && x.isInstanceOf[IGOOLoyaltyCard]) && !p.upgrades.exists(_.name == book)) {
                val d = (if (q.upgrades.exists(_.name == book)) 1.0 else progress(after, me, goo)) - progress(game, me, goo)
                if (d > 0) a(cE + 3) += d else a(cE + 4) -= d
            } }
            game.setup.foreach(f => if (f != me) { a(cE + 5) += after.players(f).upgrades.num - game.players(f).upgrades.num; a(cE + 6) += after.players(f).loyaltyCards.num - game.players(f).loyaltyCards.num })
        }
        // --- who is there --------------------------------------------------------------
        val cF = cE + 8; val cP = cF + WhoW; val cN = cP + WhoW * WhoBooks
        game.setup.foreach { f => if (f != me) {
            val us = if (r != null && r.glyph.onMap) game.players(f).at(r) else $[UnitFigure](); val w = Who.indexOf(f.short)
            if (w >= 0 && (us.any || f == target)) {
                a(cF + w) = 1.0; writeBooks(game, f, a, cP)
                val slots = Features.slotsOf(f); us.foreach { u => val s = slots.getOrElse(u.uclass, -1); if (s >= 0 && s < WhoUnits) a(cN + w * WhoUnits + s) += 1.0 / 3.0 }
            }
        } }
    }

    /** the faction part of both vectors in words, for checks */
    def describe(game : Game, me : Faction, st : Array[Double], ac : Array[Double]) : String = {
        val fs = (Array(me) ++ game.setup.filter(_ != me).toArray[Faction]).take(F)
        def book(f : Faction, s : Int) = if (s < 14) booksOf(game, f).lift(s).map(_.name).getOrElse("?") else EngineCompat.libraryOf(game, f).lift(s - 14).map(_.name).getOrElse("?")
        def books(a : Array[Double], at : Int) = fs.toList.drop(1).map { f => val w = Who.indexOf(f.short); f.short + "[" + (0 until WhoBooks).filter(s => a(at + w * WhoBooks + s) > 0).map(book(f, _)).mkString(", ") + "]" }.mkString(" ")
        val cD = Features.dim - Spare - F * WhoUnits; val cF = ActionFeatures.dim - ActionSpare - WhoW * (1 + WhoBooks + WhoUnits); val cB = cF - 20
        "enemy powers and books: " + books(st, cD - WhoW * WhoBooks) +
        "\n      dice per unit: " + fs.zipWithIndex.map { case (f, i) => f.short + "[" + Features.slotsOf(f).toList.sortBy(_._2).collect { case (u, s) if s < WhoUnits && st(cD + i * WhoUnits + s) != 0 => u.name + " " + math.round(st(cD + i * WhoUnits + s) * 6) }.mkString(", ") + "]" }.mkString(" ") +
        "\n      enemies in the Area: " + fs.toList.drop(1).filter(f => ac(cF + Who.indexOf(f.short)) > 0).map { f => val w = Who.indexOf(f.short); f.short + "[" + Features.slotsOf(f).toList.collect { case (u, s) if s < WhoUnits && ac(cF + WhoW * (1 + WhoBooks) + w * WhoUnits + s) > 0 => u.name + " x" + math.round(ac(cF + WhoW * (1 + WhoBooks) + w * WhoUnits + s) * 3) }.mkString(", ") + "]" }.mkString(" ") +
        f"\n      fixed Kills/Pains/taken: mine ${ac(cB) * 2}%.0f/${ac(cB + 1) * 3}%.0f/${ac(cB + 2)}%.0f theirs ${ac(cB + 3) * 2}%.0f/${ac(cB + 4) * 3}%.0f/${ac(cB + 5)}%.0f | expected Kills+Pains: mine ${ac(cB + 6) * 3}%.1f+${ac(cB + 7) * 3}%.1f theirs ${ac(cB + 8) * 3}%.1f+${ac(cB + 9) * 3}%.1f"
    }
}
