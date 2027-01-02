package cws

import hrf.colmat._
import java.io._
import java.nio.{ByteBuffer, ByteOrder}
import java.util.concurrent.{Callable, Executors}
import scala.collection.mutable.ArrayBuffer

// ─────────────────────────────────────────────────────────────────────────────
// BULK TRAINING on a large corpus of recorded games (10,000 bot games = 6.9M decisions).
// TrainTrace keeps every example in memory as dense doubles, which allows only about
// 120k decisions; this one stores them sparse on disk and streams them.
//
//   runMain cws.BulkPack  <corpusDir> <outDir> --shard i/n [--holdout 0.05] [--max-games N]
//   runMain cws.BulkTrain <packDir[,packDir...]> <outCkptDir> <epochs> <hidden> [--from CKPT] [--lr 0.001]
//                         [--hidden2 N] [--batch 512] [--threads 8] [--max-chunks N] [--tag T]
//   runMain cws.BulkPack --check <corpusDir> <game.log>     packed data equals the dense encoding
//
// CW_KIND_SLOTS and CW_EFFECTS must be the same for packing, training and playing.
// Whole games are held out (by name). Weights start random, not from PolicyModel.initial:
// its sin(a*(j*din+i)+b) pattern has rank 2, so all hidden units start as mixes of two.
//
// Record (little endian): int length of the rest | byte faction index | float label (-1 = none)
//   | sparse state | short chosen (-1 = value only) | short K | K sparse actions
// Sparse vector: short n1, n1 indices whose value is 1 | short n2, n2 x (short index, float)
// ─────────────────────────────────────────────────────────────────────────────

/** Writes records into 64 MB chunk files <kind>-<shard>-<n>.pk. */
final class Sink(out : File, kind : String, si : Int, buf : ByteBuffer) {
    var n = 0; var os : BufferedOutputStream = null; var size = 0L; var recs = 0L
    def write() : Unit = {
        if (os == null) { os = new BufferedOutputStream(new FileOutputStream(new File(out, f"$kind-$si%02d-$n%04d.pk")), 1 << 20); n += 1; size = 0 }
        os.write(buf.array, 0, buf.limit()); size += buf.limit(); recs += 1
        if (size > (64L << 20)) { os.close(); os = null }
    }
    def close() : Unit = if (os != null) os.close()
}

// Corrections: the brain plays a seat against the tuned bots, and at each of its decisions we record what
// the bot of that faction would have done there. A brain trained only on the bots' own games has never seen
// the positions its own mistakes lead to; these examples cover exactly those.
//   runMain cws.BulkCorrect <ckpt> <outDir> <hidden> <games> --shard i/n    (CW_PLAYERS, CW_OPPONENTS, CW_SEED as usual)
// Factions take turns in the brain's seat. The examples carry no value label.
object BulkCorrect {
    def main(args : Array[String]) : Unit = {
        val out = new File(args(1)); out.mkdirs(); val games = args(3).toInt
        val Array(si, sn) = args(args.indexOf("--shard") + 1).split("/").map(_.toInt)
        System.setProperty("cw.ckpt.dir", args(0))
        val pm = Checkpoint.loadPolicy(Features.dim, ActionFeatures.dim, args(2).toInt).getOrElse(sys.error("no policy in " + args(0)))
        val buf = ByteBuffer.allocate(1 << 25).order(ByteOrder.LITTLE_ENDIAN)
        val train = new Sink(out, "train", si, buf); val hold = new Sink(out, "hold", si, buf)
        val seats = sys.env.getOrElse("CW_SEATS", "GC,CC,BG,YS,SL,WW,OW,AN,FB,TS,DS").split(",").map(c => Serialize.parseFaction(c).get)
        val st = Array.fill(seats.length)(new Array[Int](5)); val t0 = System.nanoTime()
        (0 until games).foreach { i =>
            val f = seats((i * sn + si) % seats.length); val g = SelfPlay.focusGame(f); val breaker = new CycleBreaker()
            val sink = if (i % 20 == 19) hold else train
            val seat = new DecisionPolicy {
                def decide(game : Game, fac : Faction, actions : $[Action]) : Action = {
                    val bot = BotPolicy.decide(game, fac, actions); val acts = actions.toArray
                    val s = Features.of(game, fac); val af = acts.map(a => ActionFeatures.of(game, fac, a))
                    val z = pm.logits(s, af); val pick = z.indexOf(z.max); val bi = acts.indexWhere(a => a == bot || a.unwrap == bot.unwrap)
                    if (bi >= 0) { BulkPack.record(buf, fac, -1.0, s, new PolicyExample(s, af, bi)); sink.write(); st(seats.indexOf(f))(3) += 1; if (bi == pick) st(seats.indexOf(f))(4) += 1 }
                    breaker(game, fac, actions, acts(pick))
                }
            }
            val routing = g.setup.map(s => s -> (if (s == f) seat else (BotPolicy : DecisionPolicy))).toMap
            try {
                val (w, _) = Engine.rolloutCapped(g, Engine.start(g), new MixedPolicy(routing), 4000, throwOnCap = false)
                val x = st(seats.indexOf(f)); x(0) += 1; if (g.players(f).hasAllSB) x(1) += 1; if (w.has(f)) x(2) += 1
            } catch { case e : Throwable => println(s"GAMEERROR ${f.short} $e") }
            if (i % 50 == 49) println(f"${i + 1}/$games games ${(System.nanoTime() - t0) / 1e9}%.0fs")
        }
        train.close(); hold.close()
        ActionFeatures.saveVocab(new File(out, f"kinds-$si%02d.txt"))
        val pw = new PrintWriter(new File(out, f"dims-$si%02d.txt")); pw.println(s"${Features.dim} ${ActionFeatures.dim} ${ActionFeatures.KindSlots} ${ActionEffects.width}"); pw.close()
        seats.indices.foreach(k => println(s"SEAT ${seats(k).short} games ${st(k)(0)} all6 ${st(k)(1)} wins ${st(k)(2)} decisions ${st(k)(3)} agree ${st(k)(4)}"))
        println(s"DONE train=${train.recs} hold=${hold.recs} games=$games")
    }
}

object BulkPack {
    val Names = Vector("GC", "CC", "BG", "YS", "SL", "WW", "OW", "AN", "FB", "TS", "DS", "TT")

    def put(b : ByteBuffer, v : Array[Double]) : Unit = {
        var n1 = 0; var n2 = 0; var i = 0
        while (i < v.length) { val x = v(i).toFloat; if (x == 1f) n1 += 1 else if (x != 0f) n2 += 1; i += 1 }
        b.putShort(n1.toShort); i = 0
        while (i < v.length) { if (v(i).toFloat == 1f) b.putShort(i.toShort); i += 1 }
        b.putShort(n2.toShort); i = 0
        while (i < v.length) { val x = v(i).toFloat; if (x != 1f && x != 0f) { b.putShort(i.toShort); b.putFloat(x) }; i += 1 }
    }

    def isHoldout(name : String, frac : Double) : Boolean =
        (new java.util.zip.CRC32 { update(name.getBytes("UTF-8")) }).getValue % 10000 < frac * 10000

    /** One record per decision; `buf` is left flipped. */
    def record(buf : ByteBuffer, fac : Faction, label : Double, state : Array[Double], pol : PolicyExample) : Unit = {
        buf.clear(); buf.putInt(0)
        buf.put(Names.indexOf(fac.short).toByte)
        buf.putFloat(label.toFloat)
        put(buf, state)
        if (pol == null) { buf.putShort((-1).toShort); buf.putShort(0.toShort) }
        else { buf.putShort(pol.chosen.toShort); buf.putShort(pol.actions.length.toShort); pol.actions.foreach(a => put(buf, a)) }
        buf.putInt(0, buf.position() - 4); buf.flip()
    }

    def main(args : Array[String]) : Unit = {
        if (args(0) == "--check") { check(args(2), 0); check(args(2), 16); return }
        def opt(k : String) = { val i = args.indexOf(k); if (i >= 0) Some(args(i + 1)) else None }
        val out = new File(args(1)); out.mkdirs()
        val Array(si, sn) = opt("--shard").getOrElse("0/1").split("/").map(_.toInt)
        val holdF = opt("--holdout").map(_.toDouble).getOrElse(0.05)
        val es = TrainTrace.entries(args(0)).zipWithIndex.filter(_._2 % sn == si).map(_._1).take(opt("--max-games").map(_.toInt).getOrElse(Int.MaxValue))
        val buf = ByteBuffer.allocate(1 << 25).order(ByteOrder.LITTLE_ENDIAN)
        val train = new Sink(out, "train", si, buf); val hold = new Sink(out, "hold", si, buf)
        // --focus TT: only this faction's decisions. --partial: also games without an ending (moves, no value label)
        // and replays that stop early. An entry with policy weight 0 gives value labels only.
        val focus = opt("--focus").map(c => Serialize.parseFaction(c).get); val partial = args.contains("--partial")
        var games = 0; var skipped = 0; var noLabel = 0; var known = 0; var cands = 0L; var polN = 0L
        val t0 = System.nanoTime()
        es.foreach { e =>
            LearnFromUser.fromFile(e.path, focus.map(Set(_)), e.known) match {
                case Some(ge) if partial || ge.result.performed == ge.result.total =>
                    val sink = if (isHoldout(ge.name, holdF)) hold else train
                    if (ge.labelSource == "none") { noLabel += 1; println(s"NOLABEL ${ge.name}") }
                    if (ge.labelSource == "known") { known += 1; println(s"KNOWN ${ge.name} winners=${ge.winners.map(_.short).mkString(",")}") }
                    val pols = ge.policy.iterator.buffered
                    if (ge.value.isEmpty && partial && e.policyWeight > 0) pols.foreach { p => polN += 1; cands += p.actions.length; record(buf, focus.get, -1.0, p.state, p); sink.write() }
                    ge.value.foreach { v =>
                        // value and policy examples of one decision share the state array
                        val p = if (pols.hasNext && (pols.head.state eq v.features)) pols.next() else null
                        if (p != null) { polN += 1; cands += p.actions.length }
                        if (focus.forall(_ == v.faction)) { record(buf, v.faction, v.label, v.features, if (e.policyWeight > 0) p else null); sink.write() }
                    }
                    if (ge.value.nonEmpty && pols.hasNext) sys.error(s"${ge.name}: policy and value examples out of step")
                    games += 1
                case r => skipped += 1; println(s"SKIP ${e.path} ${r.map(_.result.error)}")
            }
            if (games % 100 == 0) println(f"$games/${es.size} games ${(System.nanoTime() - t0) / 1e9}%.0fs train ${train.recs} hold ${hold.recs}")
        }
        train.close(); hold.close()
        ActionFeatures.saveVocab(new File(out, f"kinds-$si%02d.txt"))
        val pw = new PrintWriter(new File(out, f"dims-$si%02d.txt")); pw.println(s"${Features.dim} ${ActionFeatures.dim} ${ActionFeatures.KindSlots} ${ActionEffects.width}"); pw.close()
        if (partial) println("GAME " + es.map(e => new File(e.path).getName).mkString(","))
        println(f"DONE games=$games skipped=$skipped nolabel=$noLabel known=$known train=${train.recs} hold=${hold.recs} policy=$polN avgChoices=${cands.toDouble / math.max(1, polN)}%.1f overflowKinds=${ActionFeatures.vocabOverflow} ${(System.nanoTime() - t0) / 1e9}%.0fs")
    }

    /** Pack one game, read it back, and compare a model's outputs on both forms. */
    def check(path : String, h2 : Int) : Unit = {
        val ge = LearnFromUser.fromFile(path).get
        val S = Features.dim; val A = ActionFeatures.dim
        val net = new BulkNet(S, A, 32, 7L, h2); val pm = net.toPolicy; val vm = net.toValue
        val buf = ByteBuffer.allocate(1 << 25).order(ByteOrder.LITTLE_ENDIAN)
        val w = new net.Worker(Array.tabulate(A)(i => i))
        var worst = 0.0; var n = 0
        val pols = ge.policy.iterator.buffered
        ge.value.foreach { v =>
            val p = if (pols.hasNext && (pols.head.state eq v.features)) pols.next() else null
            record(buf, v.faction, v.label, v.features, p)
            w.forward(buf, 0)
            worst = math.max(worst, math.abs(w.valueOut - vm.eval(v.features)))
            if (p != null) { val z = pm.logits(p.state, p.actions); z.indices.foreach(i => worst = math.max(worst, math.abs(z(i) - w.logit(i)))); n += 1 }
        }
        println(f"check ${ge.name}: ${ge.value.size} states, $n decisions, largest output difference $worst%.2e")
        // gradient check against finite differences on the first few policy decisions
        ge.policy.slice(5, 8).foreach { p =>
            record(buf, ge.value.head.faction, 0.3, p.state, p)
            w.zero(); w.forward(buf, 0); w.backward()
            val g = w.grad.clone(); val r = new java.util.Random(3)
            var bad = 0; var tested = 0
            while (tested < 300) {
                val i = r.nextInt(net.w.length)
                if (math.abs(g(i)) > 1e-3) {
                    val o = net.w(i); val h = 1e-2f
                    net.w(i) = o + h; w.forward(buf, 0); val up = w.loss + w.vloss
                    net.w(i) = o - h; w.forward(buf, 0); val dn = w.loss + w.vloss
                    net.w(i) = o; tested += 1
                    if (math.abs((up - dn) / (2 * h) - g(i)) > 0.05 * math.abs(g(i)) + 2e-3) bad += 1
                }
            }
            println(s"gradient check: $bad of $tested weights off")
        }
    }
}

/** Policy scorer + value net (same shapes and functions as PolicyModel / MLPModel) in one flat float
 *  array, stored input-major so a sparse input touches only its own rows. */
final class BulkNet(val S : Int, val A : Int, val H : Int, seed : Long, val H2 : Int = 0) {
    // H2 > 0: the policy has a second hidden layer of H2 units between the first and the output
    // offsets: policy state rows | policy action rows | b1 | w2 | b2 | [layer 2: H rows of H2 | b] | value state rows | b1 | w2 | b2
    val oPS = 0; val oPA = S * H; val oPB = oPA + A * H; val oPW = oPB + H; val HO = if (H2 > 0) H2 else H; val oPb = oPW + HO; val oP2 = oPb + 1; val oP2b = oP2 + H * H2
    val oVS = oP2b + H2; val oVB = oVS + S * H; val oVW = oVB + H; val oVb = oVW + H
    val size = oVb + 1
    val w = new Array[Float](size)
    locally {
        val r = new java.util.Random(seed)
        def fill(o : Int, n : Int, sd : Double) : Unit = { var i = 0; while (i < n) { w(o + i) = (r.nextGaussian() * sd).toFloat; i += 1 } }
        fill(oPS, S * H, 0.05); fill(oPA, A * H, 0.15); fill(oPW, HO, 1.0 / math.sqrt(HO)); fill(oP2, H * H2, 1.0 / math.sqrt(H))
        fill(oVS, S * H, 0.05); fill(oVW, H, 1.0 / math.sqrt(H)); w(oVb) = -1f
    }

    private def rows(o : Int, D : Int) : Array[Double] = { val a = new Array[Double](D * H); for (i <- 0 until D; j <- 0 until H) a(j * D + i) = w(o + i * H + j); a }
    private def vec(o : Int, n : Int) : Array[Double] = Array.tabulate(n)(i => w(o + i).toDouble)
    def toPolicy = new PolicyModel(S, A, H, rows(oPS, S), rows(oPA, A), vec(oPB, H), vec(oPW, HO), w(oPb), H2, vec(oP2, H * H2), vec(oP2b, H2))
    def toValue  = new MLPModel(S, H, rows(oVS, S), vec(oVB, H), vec(oVW, H), w(oVb))
    def load(p : PolicyModel, v : MLPModel) : Unit = {
        for (j <- 0 until H) {
            for (i <- 0 until S) { w(oPS + i * H + j) = p.w1s(j * S + i).toFloat; w(oVS + i * H + j) = v.w1(j * S + i).toFloat }
            for (i <- 0 until A) w(oPA + i * H + j) = p.w1a(j * A + i).toFloat
            w(oPB + j) = p.b1(j).toFloat; w(oVB + j) = v.b1(j).toFloat; w(oVW + j) = v.w2(j).toFloat
        }
        require(p.hidden2 == H2, "second layer width differs")
        p.w2.indices.foreach(i => w(oPW + i) = p.w2(i).toFloat); p.w3.indices.foreach(i => w(oP2 + i) = p.w3(i).toFloat); p.b3.indices.foreach(i => w(oP2b + i) = p.b3(i).toFloat)
        w(oPb) = p.b2.toFloat; w(oVb) = v.b2.toFloat
    }

    /** Per-thread scratch: forward/backward for one record. `remap` maps packed action indices to this net's. */
    final class Worker(var remap : Array[Int]) {
        val grad = new Array[Float](BulkNet.this.size)
        def zero() : Unit = java.util.Arrays.fill(grad, 0f)
        private val MaxNZ = 1 << 20
        private val idx = new Array[Int](MaxNZ); private val value = new Array[Float](MaxNZ)
        private var start = new Array[Int](4096)
        private var act = new Array[Float](1024 * H); private var act2 = new Array[Float](1024 * HO); private val tmp2 = new Array[Float](HO); private var z = new Array[Float](1024); private var pr = new Array[Double](1024)
        private val sp = new Array[Float](H); private val va = new Array[Float](H); private val tmp = new Array[Float](H); private val acc = new Array[Float](H)
        /** action kind (slot) of the recorded move */
        def chosenKind : Int = { var i = start(chosen); while (i < start(chosen + 1)) { if (ActionFeatures.isKind(idx(i))) return idx(i); i += 1 }; 0 }
        /** leave out "which faction am I" for this record */
        var hideMe = false
        /** train only the value net on this record */
        var valueOnly = false
        private val (idLo, idHi) = ContextFeatures.myIdRange
        var K = 0; var chosen = -1; var label = 0f; var fac = 0; var loss = 0.0; var vloss = 0.0; var valueOut = 0.0; var top1 = false
        def logit(k : Int) : Float = z(k)

        private var pos = 0; private var nz = 0
        private def readVec(b : ByteBuffer, isAct : Boolean) : Unit = {
            var n = b.getShort(pos) & 0xffff; pos += 2
            while (n > 0) { val i = b.getShort(pos) & 0xffff; idx(nz) = if (isAct) remap(i) else i; value(nz) = 1f; nz += 1; pos += 2; n -= 1 }
            n = b.getShort(pos) & 0xffff; pos += 2
            while (n > 0) { val i = b.getShort(pos) & 0xffff; idx(nz) = if (isAct) remap(i) else i; value(nz) = b.getFloat(pos + 2); nz += 1; pos += 6; n -= 1 }
        }
        private def axpy(a : Float, x : Array[Float], xo : Int, y : Array[Float], yo : Int, L : Int = H) : Unit = { var j = 0; while (j < L) { y(yo + j) += a * x(xo + j); j += 1 } }
        private def dot(x : Array[Float], xo : Int, y : Array[Float], yo : Int, L : Int = H) : Float = {
            var a = 0f; var b = 0f; var c = 0f; var d = 0f; var j = 0
            while (j + 3 < L) { a += x(xo + j) * y(yo + j); b += x(xo + j + 1) * y(yo + j + 1); c += x(xo + j + 2) * y(yo + j + 2); d += x(xo + j + 3) * y(yo + j + 3); j += 4 }
            while (j < L) { a += x(xo + j) * y(yo + j); j += 1 }
            a + b + c + d
        }

        def forward(b : ByteBuffer, at : Int) : Unit = {
            pos = at + 4; nz = 0
            fac = b.get(pos); label = b.getFloat(pos + 1); pos += 5
            readVec(b, false); start(0) = nz
            if (hideMe) { var q = 0; while (q < nz) { if (idx(q) >= idLo && idx(q) < idHi) value(q) = 0f; q += 1 } }
            chosen = b.getShort(pos); K = b.getShort(pos + 2) & 0xffff; pos += 4
            if (K + 1 > start.length) { val s = new Array[Int](K * 2); s(0) = start(0); start = s }
            if (K > z.length) { act = new Array[Float](K * 2 * H); act2 = new Array[Float](K * 2 * HO); z = new Array[Float](K * 2); pr = new Array[Double](K * 2) }
            var k = 0
            while (k < K) { readVec(b, true); start(k + 1) = nz; k += 1 }
            // value
            System.arraycopy(w, oVB, va, 0, H)
            var i = 0; while (i < start(0)) { axpy(value(i), w, oVS + idx(i) * H, va, 0); i += 1 }
            var j = 0; while (j < H) { va(j) = math.tanh(va(j)).toFloat; j += 1 }
            valueOut = 1.0 / (1.0 + math.exp(-(w(oVb) + dot(w, oVW, va, 0))))
            vloss = if (label < 0) 0.0 else -(label * math.log(math.max(1e-9, valueOut)) + (1 - label) * math.log(math.max(1e-9, 1 - valueOut)))
            // policy
            loss = 0; top1 = false
            if (valueOnly) chosen = -1
            if (chosen >= 0 && K > 1) {
                System.arraycopy(w, oPB, sp, 0, H)
                i = 0; while (i < start(0)) { axpy(value(i), w, oPS + idx(i) * H, sp, 0); i += 1 }
                k = 0; var mx = Double.NegativeInfinity; var best = 0
                while (k < K) {
                    val o = k * H; System.arraycopy(sp, 0, act, o, H)
                    i = start(k); while (i < start(k + 1)) { axpy(value(i), w, oPA + idx(i) * H, act, o); i += 1 }
                    j = 0; while (j < H) { act(o + j) = BulkNet.tanh(act(o + j)); j += 1 }
                    if (H2 == 0) z(k) = w(oPb) + dot(w, oPW, act, o)
                    else {
                        val o2 = k * H2; System.arraycopy(w, oP2b, act2, o2, H2)
                        j = 0; while (j < H) { axpy(act(o + j), w, oP2 + j * H2, act2, o2, H2); j += 1 }
                        j = 0; while (j < H2) { act2(o2 + j) = BulkNet.tanh(act2(o2 + j)); j += 1 }
                        z(k) = w(oPb) + dot(w, oPW, act2, o2, H2)
                    }
                    if (z(k) > mx) { mx = z(k); best = k }
                    k += 1
                }
                var s = 0.0; k = 0; while (k < K) { pr(k) = math.exp(z(k) - mx); s += pr(k); k += 1 }
                k = 0; while (k < K) { pr(k) /= s; k += 1 }
                loss = -math.log(math.max(1e-12, pr(chosen))); top1 = best == chosen
            }
        }

        /** Add this record's gradient (after forward). */
        def backward() : Unit = {
            var i = 0; var j = 0
            if (label >= 0) {
                val d = (valueOut - label).toFloat
                axpy(d, va, 0, grad, oVW); grad(oVb) += d
                j = 0; while (j < H) { tmp(j) = d * w(oVW + j) * (1f - va(j) * va(j)); j += 1 }
                axpy(1f, tmp, 0, grad, oVB)
                i = 0; while (i < start(0)) { axpy(value(i), tmp, 0, grad, oVS + idx(i) * H); i += 1 }
            }
            if (chosen >= 0 && K > 1) {
                java.util.Arrays.fill(acc, 0f)
                var k = 0
                while (k < K) {
                    val d = (pr(k) - (if (k == chosen) 1.0 else 0.0)).toFloat; val o = k * H
                    if (math.abs(d) > 1e-6f) {
                        if (H2 == 0) {
                            axpy(d, act, o, grad, oPW)
                            j = 0; while (j < H) { tmp(j) = d * w(oPW + j) * (1f - act(o + j) * act(o + j)); j += 1 }
                        } else {
                            val o2 = k * H2
                            axpy(d, act2, o2, grad, oPW, H2)
                            j = 0; while (j < H2) { tmp2(j) = d * w(oPW + j) * (1f - act2(o2 + j) * act2(o2 + j)); j += 1 }
                            axpy(1f, tmp2, 0, grad, oP2b, H2)
                            j = 0; while (j < H) {
                                axpy(act(o + j), tmp2, 0, grad, oP2 + j * H2, H2)
                                tmp(j) = dot(w, oP2 + j * H2, tmp2, 0, H2) * (1f - act(o + j) * act(o + j)); j += 1
                            }
                        }
                        axpy(1f, tmp, 0, acc, 0)
                        i = start(k); while (i < start(k + 1)) { axpy(value(i), tmp, 0, grad, oPA + idx(i) * H); i += 1 }
                    }
                    k += 1
                }
                axpy(1f, acc, 0, grad, oPB)
                i = 0; while (i < start(0)) { axpy(value(i), acc, 0, grad, oPS + idx(i) * H); i += 1 }
            }
        }
    }
}

object BulkNet {
    // tanh by table with linear interpolation (error below 1e-6); math.tanh would dominate the run time
    private val N = 1 << 14; private val R = 9f; private val Scale = N / (2 * R)
    private val T = Array.tabulate(N + 2)(i => math.tanh(i / Scale.toDouble - R).toFloat)
    def tanh(x : Float) : Float =
        if (x >= R) 1f else if (x <= -R) -1f
        else { val u = (x + R) * Scale; val i = u.toInt; val f = u - i; T(i) + f * (T(i + 1) - T(i)) }
}

object BulkTrain {
    final class Tally {
        val n = new Array[Long](16); val top = new Array[Long](16); val nll = new Array[Double](16)
        var vn = 0L; var vl = 0.0; var chance = 0.0
        val kn = new Array[Long](ActionFeatures.dim); val kt = new Array[Long](ActionFeatures.dim)
        def add(w : BulkNet#Worker) : Unit = {
            if (w.chosen >= 0 && w.K > 1) { n(w.fac) += 1; if (w.top1) top(w.fac) += 1; val k = w.chosenKind; kn(k) += 1; if (w.top1) kt(k) += 1; nll(w.fac) += w.loss; chance += 1.0 / w.K }
            if (w.label >= 0) { vn += 1; vl += w.vloss }
        }
        def merge(o : Tally) : Unit = { for (i <- n.indices) { n(i) += o.n(i); top(i) += o.top(i); nll(i) += o.nll(i) }; for (i <- kn.indices) { kn(i) += o.kn(i); kt(i) += o.kt(i) }; vn += o.vn; vl += o.vl; chance += o.chance }
        def line : String = { val s = math.max(1L, n.sum); f"top1 ${100.0 * top.sum / s}%.2f%% nll ${nll.sum / s}%.4f (chance ${100 * chance / s}%.1f%%) value logloss ${vl / math.max(1L, vn)}%.4f n=$s" }
        def byKind : String = { val nm = ActionFeatures.vocab.map(_.swap).toMap; kn.indices.sortBy(i => -kn(i)).take(26).filter(kn(_) > 0).map(i => f"${nm.getOrElse(i, "?").stripSuffix("Action")} ${100.0 * kt(i) / kn(i)}%.0f").mkString("  ") }
        def byFaction : String = BulkPack.Names.indices.filter(n(_) > 0).map(i => f"${BulkPack.Names(i)} ${100.0 * top(i) / n(i)}%.1f").mkString("  ")
    }

    private def readChunk(f : File) : ByteBuffer = ByteBuffer.wrap(java.nio.file.Files.readAllBytes(f.toPath)).order(ByteOrder.LITTLE_ENDIAN)
    private def offsets(b : ByteBuffer) : Array[Int] = { val o = new ArrayBuffer[Int](); var p = 0; while (p < b.limit()) { o += p; p += 4 + b.getInt(p) }; o.toArray }

    def main(args : Array[String]) : Unit = {
        def opt(k : String) = { val i = args.indexOf(k); if (i >= 0) Some(args(i + 1)) else None }
        val dirs = args(0).split(",").map(new File(_)); val out = args(1); val epochs = args(2).toInt; val H = args(3).toInt
        val lr0 = opt("--lr").map(_.toDouble).getOrElse(0.001); val batch = opt("--batch").map(_.toInt).getOrElse(512)
        val T = opt("--threads").map(_.toInt).getOrElse(8); val tag = opt("--tag").getOrElse("Bulk")
        val S = Features.dim; val A = ActionFeatures.dim
        // --eval DIR,..: these dirs are never trained on; all their records are evaluated after each epoch
        val evalDirs = opt("--eval").map(_.split(",").toVector.map(new File(_))).getOrElse(Vector())
        val files = (dirs.toVector ++ evalDirs).flatMap(_.listFiles.toVector.sortBy(_.getName))
        files.filter(_.getName.startsWith("dims-")).foreach { f =>
            val l = scala.io.Source.fromFile(f).mkString.trim
            // data packed before CW_NEUTRALS has the same layout without the blocks at the end, which are zero in games without neutral units
            val before = s"${S - NeutralFeatures.stateWidth} ${A - NeutralFeatures.actionWidth} ${ActionFeatures.KindSlots} ${ActionEffects.width}"
            if (l != s"$S $A ${ActionFeatures.KindSlots} ${ActionEffects.width}" && l != before) sys.error(s"$f: $l does not match this JVM ($S $A ${ActionFeatures.KindSlots} ${ActionEffects.width}): check CW_KIND_SLOTS / CW_EFFECTS")
        }
        // transfer tests: --skip-factions leaves out every decision of these factions, --hide-id P hides "which
        // faction am I" in a share P of the training decisions; skipped factions are evaluated with it hidden.
        def facs(k : String) = opt(k).map(_.split(",").map(BulkPack.Names.indexOf(_)).toSet).getOrElse(Set[Int]())
        val skip = facs("--skip-factions"); val only = facs("--only-factions"); val hideP = opt("--hide-id").map(_.toFloat).getOrElse(0f)
        def wanted(f : Int) = !skip(f) && (only.isEmpty || only(f))
        if (skip.nonEmpty || only.nonEmpty || hideP > 0) println(s"skip ${skip.map(BulkPack.Names(_))} only ${only.map(BulkPack.Names(_))} hide-id $hideP")
        val net = new BulkNet(S, A, H, 20261231L, opt("--hidden2").map(_.toInt).getOrElse(0))
        opt("--from").foreach { c =>
            System.setProperty("cw.ckpt.dir", c)
            net.load(Checkpoint.loadPolicy(S, A, H).getOrElse(sys.error("no policy in " + c)), Checkpoint.loadValue(S, H).getOrElse(sys.error("no value in " + c)))
            System.clearProperty("cw.ckpt.dir")
        }
        // each packing JVM numbered the action kinds in its own order: map them all to this JVM's
        val KS = ActionFeatures.KindSlots
        val remaps : Map[String, Array[Int]] = files.filter(_.getName.startsWith("kinds-")).map { f =>
            val m = Array.tabulate(A)(i => i)
            scala.io.Source.fromFile(f).getLines().drop(1).foreach { l => val Array(v, k) = l.split("\t", 2); if (ActionFeatures.ownSlot(v.toInt)) m(v.toInt) = ActionFeatures.slotFor(k) }
            (f.getParent + "#" + f.getName.drop(6).take(2)) -> m
        }.toMap
        // --value-only DIR,..: these training dirs teach the value net only, not the moves
        val voDirs = opt("--value-only").map(_.split(",").map(new File(_).getPath).toSet).getOrElse(Set[String]())
        val voMaps = remaps.toVector.collect { case (k, m) if voDirs(k.split("#")(0)) => m }
        if (voDirs.nonEmpty) { require(voMaps.nonEmpty, "--value-only dirs are not among the training dirs"); println("value only: " + voDirs.mkString(", ")) }
        println(s"kinds: ${ActionFeatures.vocabSize}, overflowing: ${ActionFeatures.vocabOverflow}")
        def shard(f : File) = f.getParent + "#" + f.getName.split("-")(1)
        val train = files.filter(f => f.getName.startsWith("train-") && !evalDirs.contains(f.getParentFile)).take(opt("--max-chunks").map(_.toInt).getOrElse(Int.MaxValue))
        val hold = files.filter(f => f.getName.startsWith("hold-") || (f.getName.startsWith("train-") && evalDirs.contains(f.getParentFile)))
        println(s"train chunks ${train.size}, holdout chunks ${hold.size}; S=$S A=$A H=$H weights=${net.size} lr=$lr0 batch=$batch epochs=$epochs")

        val pool = Executors.newFixedThreadPool(T + 1, (r : Runnable) => { val t = new Thread(r); t.setDaemon(true); t })
        def par(f : Int => Unit) : Unit = (0 until T).map(t => pool.submit((() => { f(t); null }) : Callable[Null])).foreach(_.get())
        val workers = Array.fill(T)(new net.Worker(null))

        def evaluate(d : File = null) : Tally = {
            val total = new Tally
            hold.filter(d == null || _.getParentFile == d).foreach { f =>
                val b = readChunk(f); val o = offsets(b); val ts = Array.fill(T)(new Tally)
                par { t => val w = workers(t); w.remap = remaps(shard(f)); w.valueOnly = false; var i = t; while (i < o.length) { w.hideMe = skip(b.get(o(i) + 4)); w.forward(b, o(i)); ts(t).add(w); i += T } }
                ts.foreach(total.merge)
            }
            total
        }
        println("before    holdout " + evaluate().line)

        val P = net.size; val m1 = new Array[Float](P); val m2 = new Array[Float](P)
        val PoolChunks = 8
        val poolsPerEpoch = (train.size + PoolChunks - 1) / PoolChunks
        var step = 0L; var done = 0.0; val total = epochs.toDouble * poolsPerEpoch
        val rng = new java.util.Random(5L); val rnd = Array.tabulate(T)(t => new java.util.Random(77L + t))
        val warm = opt("--warmup").map(_.toDouble).getOrElse(500.0)      // steps to reach the full step size
        def load(fs : Vector[File]) = { val bs = fs.map(f => (readChunk(f), remaps(shard(f)))); (bs, bs.map(x => { val o = offsets(x._1); if (skip.isEmpty && only.isEmpty) o else o.filter(p => wanted(x._1.get(p + 4))) })) }
        val t0 = System.nanoTime()
        (1 to epochs).foreach { ep =>
            val order = new scala.util.Random(ep * 7919L).shuffle(train).grouped(PoolChunks).toVector
            var next = pool.submit((() => load(order.head)) : Callable[(Vector[(ByteBuffer, Array[Int])], Vector[Array[Int]])])
            val epT = new Tally
            order.indices.foreach { gi =>
                val (bs, os) = next.get()
                if (gi + 1 < order.size) { val g = order(gi + 1); next = pool.submit((() => load(g)) : Callable[(Vector[(ByteBuffer, Array[Int])], Vector[Array[Int]])]) }
                val n = os.map(_.length).sum
                val ref = new Array[Long](n); var q = 0
                os.indices.foreach(c => os(c).foreach { o => ref(q) = (c.toLong << 32) | o; q += 1 })
                var i = n - 1; while (i > 0) { val j = rng.nextInt(i + 1); val x = ref(i); ref(i) = ref(j); ref(j) = x; i -= 1 }
                val ts = Array.fill(T)(new Tally)
                var at = 0
                while (at < n) {
                    val end = math.min(n, at + batch); val a0 = at
                    par { t => var r = a0 + t; while (r < end) { val c = (ref(r) >>> 32).toInt; val w = workers(t); w.remap = bs(c)._2; w.valueOnly = voMaps.exists(_ eq w.remap); w.hideMe = hideP > 0 && rnd(t).nextFloat() < hideP; w.forward(bs(c)._1, ref(r).toInt); w.backward(); ts(t).add(w); r += T } }
                    step += 1
                    val frac = (done + at.toDouble / n) / total
                    val lr = lr0 * math.min(1.0, step / warm) * (0.02 + 0.98 * 0.5 * (1 + math.cos(math.Pi * frac)))
                    val c1 = 1 - math.pow(0.9, step.toDouble); val c2 = math.sqrt(1 - math.pow(0.999, step.toDouble))
                    val rate = (lr * c2 / c1).toFloat; val inv = 1f / (end - a0)
                    par { t =>
                        val lo = (P.toLong * t / T).toInt; val hi = (P.toLong * (t + 1) / T).toInt
                        val g = workers(0).grad
                        workers.foreach { u => val x = u.grad
                            if (x ne g) { var p = lo; while (p < hi) { g(p) += x(p); p += 1 }; java.util.Arrays.fill(x, lo, hi, 0f) } }
                        var p = lo
                        while (p < hi) {
                            val d = g(p) * inv
                            m1(p) = 0.9f * m1(p) + 0.1f * d
                            m2(p) = 0.999f * m2(p) + 0.001f * d * d
                            p += 1
                        }
                        p = lo; while (p < hi) { net.w(p) -= rate * m1(p) / (math.sqrt(m2(p)).toFloat + 1e-8f); p += 1 }
                        java.util.Arrays.fill(g, lo, hi, 0f)
                    }
                    at = end
                }
                done += 1; ts.foreach(epT.merge)
                if (gi % 5 == 0) { val x = new Tally; ts.foreach(x.merge); val el = (System.nanoTime() - t0) / 1e9
                    println(f"  epoch $ep pool ${gi + 1}/${order.size} ${x.line} | ${el / 60}%.1f min, about ${el / 60 * (total - done) / done}%.0f min left") }
            }
            println(s"epoch $ep  train   ${epT.line}")
            // inputs never seen in training keep their random starting weights, which is noise for a faction or an
            // action kind the brain has not met: set them to zero (they can still be learned later)
            if (opt("--from").isEmpty) Seq((net.oPS, S), (net.oPA, A), (net.oVS, S)).foreach { case (o, n) => for (i <- 0 until n) {
                val b = o + i * H; if ((0 until H).forall(j => m2(b + j) == 0f)) for (j <- 0 until H) net.w(b + j) = 0f } }
            val h = evaluate()
            println(s"epoch $ep  holdout ${h.line}\n          ${h.byFaction}\n          ${h.byKind}")
            if (dirs.length > 1 && dirs.length < 9) dirs.foreach(d => println(s"          ${d.getName}: ${evaluate(d).line}"))
            Seq(s"$out-epoch$ep", out).foreach(d => Checkpoint.saveToDir(d, net.toPolicy, net.toValue, 0, 0.0, 0.0, tag))
        }
        println(f"finished in ${(System.nanoTime() - t0) / 6e10}%.1f min, saved $out")
        pool.shutdownNow()
    }
}
