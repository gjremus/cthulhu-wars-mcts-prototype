package cws

import hrf.colmat._
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

// Option A, Phase 7 — the ACTION encoder for the policy head.
//
// The value net answers "how good is this board" (Features.of -> a state vector).
// It is move-BLIND: it never sees WHICH action was taken, so MCTS + a value-only
// net cannot reconstruct the bots' move choices, and three feature expansions
// (12 -> 480 -> 772) all capped at 0% vs the bots. The missing piece is a POLICY
// head that scores ACTIONS. This file is its input half: turn any candidate action,
// seen from the deciding faction's eyes, into a fixed-length vector — the exact
// mirror of Features.of for state.
//
// The hard part: Cthulhu Wars hands each decision a VARIABLE-SIZE, HETEROGENEOUS
// set of legal actions (Move / Summon / Ritual / Capture / Battle / spellbook / ...),
// so there is no fixed AlphaZero-style output vector to softmax over. The fix is an
// action-SCORING head: encode each candidate independently, score it against the
// state, softmax across the legal set. This encoder is what makes the policy able to
// "tell every decision apart" — two candidates that differ in KIND, TARGET REGION,
// TARGET UNIT, TARGET FACTION, SPELLBOOK, or COST produce different vectors.
//
// Faction-agnostic exactly like Features: it never says "if faction==X". It reads an
// action's case-class identity (productPrefix -> a stable KIND slot) and its target
// arguments (productIterator -> Region / UnitClass / UnitRef / Faction / Spellbook /
// UnitType / Int / Boolean), mapping factions to RELATIVE seats (me=0) and unit
// classes to each faction's OWN ordered slot map (shared with Features.slotsOf). A
// Yellow-Sign "Desecrate here" and a Great-Cthulhu "Summon Cthulhu here" land in the
// same vector space, so ONE policy net reads them both.

object ActionFeatures {

    // Stable KIND vocabulary: action case-class name (productPrefix) -> slot. Assigned
    // lazily on first sight, shared across threads. Base-game action kinds number in
    // the dozens; overflow past KIND hashes into the last bucket (never crashes, only
    // collides — acceptable for rare kinds). Faction-agnostic: base action class names
    // ("MoveAction", "SummonAction", "RitualAction") don't name a faction.
    // Kind slots: 64 historically (all checkpoints up to R41). CW_KIND_SLOTS widens it -
    // TT games alone use ~93 action kinds, so at 64 a third of them share 4 hashed
    // slots. Checkpoint.loadPolicy migrates 64-slot weights into a wider layout.
    private val KIND = sys.env.get("CW_KIND_SLOTS").map(_.trim.toInt).filter(_ >= 64).getOrElse(64)
    private val KindMore = NeutralFeatures.KindExtra
    private def extraAt : Int = dim - NeutralFeatures.actionWidth
    private val kindMap   = new ConcurrentHashMap[String, Integer]()
    private val kindNext  = new AtomicInteger(0)
    private def kindSlot(name : String) : Int = {
        val existing = kindMap.get(name)
        if (existing != null) existing.intValue
        else {
            val n0 = kindNext.getAndIncrement()
            // CW_NEUTRALS: kinds that do not fit in the first KIND - 4 slots get their own at the end of the vector
            val n = if (KindMore > 0 && n0 >= KIND - 4 && n0 < KIND - 4 + KindMore) n0 - (KIND - 4) + extraAt else if (n0 >= KIND - 4 && KindMore > 0) KIND else n0
            if (n == KIND || (n > KIND && KindMore == 0)) { // vocab full: deterministic hash into the last slot band
                val h = (math.abs(name.hashCode) % 4) + (KIND - 4)
                kindMap.putIfAbsent(name, Integer.valueOf(h))
                kindMap.get(name).intValue
            } else {
                val prev = kindMap.putIfAbsent(name, Integer.valueOf(n))
                if (prev != null) prev.intValue else n
            }
        }
    }

    // ---- vocabulary persistence (TT-BRAIN-PLAN-REVIEW B) ----------------------
    // The kind slots are assigned first-seen, so a net trained in one process and
    // loaded in another saw DIFFERENT slot meanings unless the vocabulary is saved
    // with the weights. Checkpoint writes <name>.kinds beside every policy file and
    // loads it before the policy, so slots mean the same thing across runs.
    def vocab : Seq[(String, Int)] = {
        import scala.jdk.CollectionConverters._
        kindMap.asScala.toSeq.map { case (k, v) => (k, v.intValue) }.sortBy(_._2)
    }
    def vocabSize : Int = kindMap.size
    val KindSlots : Int = KIND
    /** a slot that one kind has for itself (not one of the 4 shared ones) */
    def ownSlot(v : Int) : Boolean = v < KIND - 4 || (KindMore > 0 && v >= extraAt)
    def isKind(i : Int) : Boolean = i < KIND || (KindMore > 0 && i >= extraAt && i < extraAt + KindMore)
    def slotFor(name : String) : Int = kindSlot(name)
    def vocabOverflow : Int = math.max(0, kindNext.get - (KIND - 4))
    // JVM-ONLY-BEGIN (brain-browser strips these blocks)
    def saveVocab(f : java.io.File) : Unit = {
        val pw = new java.io.PrintWriter(f)
        try { pw.println(s"KINDS 1 $KIND"); vocab.foreach { case (k, v) => pw.println(s"$v\t$k") } } finally pw.close()
    }
    /** Load a saved vocabulary. Must run before any action is encoded in this JVM;
     *  returns the number of kinds loaded, or -1 if the file is absent/incompatible. */
    def loadVocab(f : java.io.File) : Int = {
        if (!f.exists) return -1
        val src = scala.io.Source.fromFile(f)
        loadVocabLines(try src.getLines().toVector finally src.close())
    }
    // JVM-ONLY-END
    def loadVocabLines(lines : Vector[String]) : Int = {
        if (lines.isEmpty || !lines.head.startsWith("KINDS")) return -1
        if (kindMap.size > 0) println(s"WARNING: loading kind vocab after ${kindMap.size} kinds were already assigned in this JVM")
        val savedK = scala.util.Try(lines.head.trim.split("\\s+")(2).toInt).getOrElse(KIND)
        lines.drop(1).foreach { l =>
            val i = l.indexOf('\t')
            if (i > 0) {
                val v = l.substring(0, i).toInt
                // kinds that were in the saved hashed-overflow band get a fresh slot when widening
                if ((savedK == KIND && (KindMore == 0 || v < KIND - 4 || v >= extraAt)) || v < savedK - 4) kindMap.put(l.substring(i + 1), Integer.valueOf(v))
            }
        }
        // next fresh slot = after the highest non-overflow slot in use
        val used = vocab.map(_._2).filter(_ < KIND - 4)
        kindNext.set(if (used.isEmpty) 0 else math.max(kindNext.get, used.max + 1))
        if (KindMore > 0) {
            val more = vocab.map(_._2).filter(_ >= extraAt)
            if (more.nonEmpty) kindNext.set(KIND - 4 + more.max - extraAt + 1)
            // kinds that shared the last 4 slots get their own (their old weights were a mix of several kinds)
            lines.drop(1).foreach { l => val i = l.indexOf('\t'); if (i > 0 && !kindMap.containsKey(l.substring(i + 1))) kindSlot(l.substring(i + 1)) }
        }
        lines.size - 1
    }

    // UnitType -> fixed one-hot slot (engine has 7 types; 1 spare).
    private def utypeSlot(t : UnitType) : Int = t match {
        case Cultist  => 0
        case Monster  => 1
        case Terror   => 2
        case GOO      => 3
        case Token    => 4
        case Building => 5
        case MapUnit  => 6
        case _        => 7
    }

    private val UTYPES   = 8
    private val SBSLOTS  = 6            // spellbook library slots per faction
    private val INTS     = 3           // first few Int args (cost / amount), normalised
    private val FLAGS    = 2           // isMore, isCancel (menu-navigation leaves)

    // Derived dimension — stays in lock-step with the blocks written in `of`. Uses the
    // SAME reserved region capacity as the state encoder (Features.maxRegions), so raising
    // CW_MAX_REGIONS grows both vectors together and a smaller map just leaves trailing
    // region slots zero. Default cap reproduces the historical action dim of 128.
    val dim : Int = {
        val nr = Features.maxRegions                 // reserved on-map region slots (Earth 4v3.5 = 17)
        KIND +                                        // 1. action kind one-hot
        nr +                                          // 2. primary target region
        nr +                                          // 3. secondary target region (e.g. move destination)
        Features.unitSlotWidth +                      // 4. target unit-class slot (faction's own order)
        UTYPES +                                      // 5. target unit type
        Features.numFactions +                        // 6. target faction (RELATIVE: me=0)
        SBSLOTS +                                     // 7. target spellbook slot (faction's own library order)
        INTS +                                        // 8. numeric args (cost/amount)
        FLAGS +                                       // 9. menu flags
        1 +                                           // 10. bias
        ActionEffects.width +                         // 11. effect block (CW_EFFECTS=1; 0 otherwise)
        ContextFeatures.actionWidth +                 // 12. context (CW_CONTEXT=1; 0 otherwise)
        NeutralFeatures.actionWidth                   // 13. neutral units and extra kinds (CW_NEUTRALS=1; 0 otherwise)
    }

    private def biasIndex : Int = dim - NeutralFeatures.actionWidth - ContextFeatures.actionWidth - ActionEffects.width - 1

    /** Encode one candidate `action`, seen by `me` in `game`, into a dim-length vector.
     *  `me` is the deciding faction (relative seat 0); faction args are placed relative
     *  to it, so the encoding is identical across seats. */
    def of(game : Game, me : Faction, action : Action) : Array[Double] = {
        val a = new Array[Double](dim)
        val unw = action.unwrap
        val (_, ridx) = Features.regionIndexOf(game)
        // Reserved region capacity as the block STRIDE (matches state encoder), so the
        // two region blocks land at constant offsets on any map. Region writes are
        // guarded against `stride` below; overflow regions (bigger map than the cap) are
        // dropped rather than corrupting later blocks.
        val stride = Features.maxRegions
        val slots = Features.slotsOf(me)

        // Relative faction order (me first), for placing faction args by seat.
        val order : Array[Faction] = {
            val rest = game.setup.filter(_ != me).toArray
            (Array(me) ++ rest).take(Features.numFactions)
        }
        def relFaction(f : Faction) : Int = { val i = order.indexOf(f); if (i >= 0) i else -1 }

        var cur = 0
        // --- 1. action KIND one-hot -------------------------------------------------
        val kname = unw match { case p : Product => p.productPrefix; case _ => unw.getClass.getSimpleName }
        a(cur + kindSlot(kname)) = 1.0
        cur += KIND

        val regA = cur;             cur += stride
        val regB = cur;             cur += stride
        val uslot = cur;            cur += Features.unitSlotWidth
        val utype = cur;            cur += UTYPES
        val fac  = cur;             cur += Features.numFactions
        val sbase = cur;            cur += SBSLOTS
        val ibase = cur;            cur += INTS
        val fbase = cur;            cur += FLAGS

        // --- walk the action's fields (Product args) --------------------------------
        // Regions fill primary then secondary (from/to for a move); unit classes and
        // types mark their own-order slot; factions map to relative seat; spellbooks
        // to the deciding faction's library slot; the first ints become numeric slots.
        var regionsSeen = 0
        var intsSeen = 0
        val lib = EngineCompat.libraryOf(game, me)
        def sbSlot(sb : Spellbook) : Int = { val i = lib.indexOf(sb); if (i >= 0 && i < SBSLOTS) i else -1 }

        def markRegion(r : Region) : Unit = {
            val ri = ridx.getOrElse(r, -1)
            if (ri >= 0 && ri < stride) {
                if (regionsSeen == 0)      a(regA + ri) = 1.0
                else if (regionsSeen == 1) a(regB + ri) = 1.0
                // 3rd+ region (rare) folds into the secondary block
                else                        a(regB + ri) = 1.0
            }
            regionsSeen += 1
        }
        def markUnitClass(uc : UnitClass) : Unit = {
            val s = slots.getOrElse(uc, -1)
            if (s >= 0 && s < Features.unitSlotWidth) a(uslot + s) = 1.0
            a(utype + utypeSlot(uc.utype)) = 1.0
        }
        def markFaction(f : Faction) : Unit = {
            val r = relFaction(f); if (r >= 0) a(fac + r) = 1.0
        }
        def markInt(n : Int) : Unit = {
            if (intsSeen < INTS) a(ibase + intsSeen) = n / 12.0
            intsSeen += 1
        }
        def markOne(v : Any) : Unit = v match {
            case r : Region    => markRegion(r)
            case uc : UnitClass => markUnitClass(uc)
            case ur : UnitRef  => markUnitClass(ur.uclass); markFaction(ur.faction)
            case f : Faction   => markFaction(f)
            case sb : Spellbook => val s = sbSlot(sb); if (s >= 0) a(sbase + s) = 1.0
            case ut : UnitType => a(utype + utypeSlot(ut)) = 1.0
            case n : Int       => markInt(n)
            case b : Boolean   => if (b && intsSeen < INTS) { a(ibase + intsSeen) = 1.0; intsSeen += 1 }
            case Some(x)       => markOne(x)          // unwrap |[Spellbook] etc. one level
            case _             => // nested actions / other: ignored (kept out of the noise)
        }

        unw match {
            case p : Product => p.productIterator.foreach(markOne)
            case _           =>
        }

        // --- 9. menu-navigation flags ----------------------------------------------
        if (action.isMore)   a(fbase + 0) = 1.0
        if (action.isCancel) a(fbase + 1) = 1.0

        // --- 10. bias ---------------------------------------------------------------
        a(biasIndex) = 1.0

        // --- 11. effects: what the action changes (ActionEffects) --------------------
        ActionEffects.write(game, me, action, a, biasIndex + 1)
        ContextFeatures.writeAction(game, me, action, a, biasIndex + 1 + ActionEffects.width)
        NeutralFeatures.writeAction(game, me, action, a, extraAt)
        a
    }
}
