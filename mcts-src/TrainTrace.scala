package cws

import hrf.colmat._
import java.io._
import java.util.zip.{GZIPInputStream, GZIPOutputStream}
import scala.io.Source
import scala.collection.mutable.ArrayBuffer

// ─────────────────────────────────────────────────────────────────────────────
// TRAIN ON RECORDED GAMES — the iter-0 pretrain step (TT-BRAIN-PLAN-REVIEW A2/A3/A4/D).
//
//   PolicyRun traintrace <corpus> <ckptIn|cold> <epochs> <hidden> <lr> [options]
//   PolicyRun extract    <corpus> <ckptIn|cold> <out.ex.gz> [--shard i/n] [--focus TT] [--max-games N]
//
// <corpus> is any of:
//   * a tt-corpus dir or its manifest.tsv  -> per-game value_weight / policy_weight / known result
//   * a dir with corpus_files.txt          -> paths relative to that dir, repeats = weight
//   * a text file listing trace paths
//   * a dir of *.trace / *.txt / *.log     -> recursive, weight 1 (the Run-1 bot corpus)
//   * a dir of *.ex.gz caches written by `extract` (sharded, one JVM per shard)
//
// traintrace options:
//   --out DIR       where to save (default checkpoints/<tag>_iter<iter>_<time>); NEVER best.* of <ckptIn>
//   --tag T         run tag in the checkpoint meta (default Run1)
//   --iter N        iteration number (default 0)
//   --focus TT      policy examples only from this faction's decisions (comma list ok)
//   --holdout F     fraction of games held out for evaluation (default 0.1)
//   --value-only / --policy-only
//   --max-games N   cap games loaded (sampling the large bot corpus)
//   --weights M     with a cache dir: take each game's value/policy weight from manifest M
//                   (matched by file name); games M omits or zero-weights are dropped
//
// What changed from the old TrainTrace: it trained the value net only, could not
// load the checkpoint it was given (it set a System property Checkpoint never read),
// built every game as base-4 GC/BG/YS/CC, ignored *.trace files, and always saved
// over best.* as "R39 iter14".
// ─────────────────────────────────────────────────────────────────────────────

/** One game's worth of extracted training data, as written to an .ex.gz cache. */
@SerialVersionUID(1L)
final class CachedGame(val name : String, val valueWeight : Double, val policyWeight : Double,
                       val value : Array[Example], val policy : Array[PolicyExample],
                       val summary : String) extends Serializable

object TrainTrace {

    final case class Entry(path : String, valueWeight : Double, policyWeight : Double, known : Option[KnownOutcome])

    private def opt(args : Seq[String], k : String) : Option[String] = {
        val i = args.indexOf(k); if (i >= 0 && i + 1 < args.length) Some(args(i + 1)) else None
    }

    private def readLines(f : File) : Vector[String] = { val s = Source.fromFile(f, "UTF-8"); try s.getLines().toVector finally s.close() }

    /** Resolve <corpus> into weighted entries. */
    def entries(corpus : String) : Vector[Entry] = {
        val c = new File(corpus)
        val manifest = if (c.isFile && c.getName.endsWith(".tsv")) Some(c) else Some(new File(c, "manifest.tsv")).filter(_.exists)
        manifest match {
            case Some(m) =>
                val rows = readLines(m)
                val hdr = rows.head.split("\t", -1).toVector
                def col(r : Array[String], n : String) = { val i = hdr.indexOf(n); if (i >= 0 && i < r.length) r(i) else "" }
                rows.drop(1).map(_.split("\t", -1)).flatMap { r =>
                    val file = col(r, "file")
                    val vw = scala.util.Try(col(r, "value_weight").toDouble).getOrElse(0.0)
                    val pw = scala.util.Try(col(r, "policy_weight").toDouble).getOrElse(0.0)
                    if (file.isEmpty || (vw <= 0 && pw <= 0)) None
                    else Some(Entry(new File(m.getParentFile, file).getPath, vw, pw, KnownOutcome.parse(col(r, "winners"), col(r, "field"))))
                }
            case None =>
                val list = if (c.isFile) Some(c) else Some(new File(c, "corpus_files.txt")).filter(_.exists)
                list match {
                    case Some(l) =>
                        val base = l.getParentFile
                        readLines(l).map(_.trim).filter(_.nonEmpty).groupBy(identity).toVector.sortBy(_._1).map { case (p, reps) =>
                            val f = if (new File(p).isAbsolute) new File(p) else new File(base, p)
                            Entry(f.getPath, reps.size.toDouble, 1.0, None)
                        }
                    case None =>
                        def walk(d : File) : Vector[File] = Option(d.listFiles).map(_.toVector).getOrElse(Vector()).flatMap(f => if (f.isDirectory) walk(f) else Vector(f))
                        // known-winners.tsv (game name <tab> winner): games whose recorded end the replay cannot
                        // reach, e.g. Daemon Sultan winning on an unpaid demand (random auction timer)
                        val kw = new File(c, "known-winners.tsv")
                        val known : Map[String, KnownOutcome] = if (!kw.exists) Map() else readLines(kw).map(_.split("\t")).filter(_.length >= 2)
                            .map(r => (r(0) + ".log") -> KnownOutcome(r(1).split(",").toSet, Map(), Set(), wholeGame = true)).toMap
                        walk(c).filter(f => f.getName.endsWith(".trace") || f.getName.endsWith(".txt") || f.getName.endsWith(".log"))
                               .filterNot(_.getName == "corpus_files.txt").sortBy(_.getPath).map(f => Entry(f.getPath, 1.0, 1.0, known.get(f.getName)))
                }
        }
    }

    private def parseFocus(s : Option[String]) : Option[Set[Faction]] =
        s.map(_.split(",").map(_.trim).filter(_.nonEmpty).map(code => Serialize.parseFaction(code).getOrElse(sys.error("unknown faction " + code))).toSet)

    /** Load the source checkpoint (or cold-init) — loads its action-kind vocabulary FIRST. */
    private def loadModels(ckptIn : String, hidden : Int) : (PolicyModel, MLPModel, String) = {
        if (ckptIn == "cold") return (PolicyModel.initial(Features.dim, ActionFeatures.dim, hidden), MLPModel.initial(Features.dim, hidden), "cold start")
        System.setProperty("cw.ckpt.dir", ckptIn)
        try {
            val p = Checkpoint.loadPolicy(Features.dim, ActionFeatures.dim, hidden).getOrElse(sys.error(s"cannot load policy from $ckptIn (hidden=$hidden?)"))
            val v = Checkpoint.loadValue(Features.dim, hidden).getOrElse(sys.error(s"cannot load value from $ckptIn (hidden=$hidden?)"))
            (p, v, Checkpoint.metaLine)
        } finally System.clearProperty("cw.ckpt.dir")
    }

    private def extractOne(e : Entry, focus : Option[Set[Faction]]) : Option[CachedGame] = {
        val t0 = System.nanoTime()
        try LearnFromUser.fromFile(e.path, focus, e.known) match {
            case None =>
                println(f"  SKIP ${new File(e.path).getName}: no setup recorded and none could be inferred"); None
            case Some(ge) =>
                val r = ge.result
                val sum = f"${ge.name}%-48s ${r.performed}%5d/${r.total}%-5d dec=${r.decisions}%4d legal=${r.matched}%4d value=${ge.value.size}%4d policy=${ge.policy.size}%4d label=${ge.labelSource}%-8s ${if (r.over) "OVER:" + ge.winners.map(_.short).mkString(",") else "NOTOVER"} ${r.error.map(_.take(70)).getOrElse("")} (${(System.nanoTime() - t0) / 1e9}%.1fs)"
                println("  " + sum)
                Some(new CachedGame(ge.name, e.valueWeight, e.policyWeight, ge.value.toArray, ge.policy.toArray, sum))
        } catch { case t : Throwable => println(s"  FAIL ${e.path}: $t"); None }
    }

    // ---- extract (sharded; one JVM per shard = no cross-game singleton leakage) ----

    def extract(args : Seq[String]) : Unit = {
        val Seq(corpus, ckptIn, out) = args.take(3)
        val rest = args.drop(3)
        val (si, sn) = opt(rest, "--shard").map { s => val Array(a, b) = s.split("/"); (a.toInt, b.toInt) }.getOrElse((0, 1))
        val focus = parseFocus(opt(rest, "--focus"))
        val maxGames = opt(rest, "--max-games").map(_.toInt).getOrElse(Int.MaxValue)
        loadModels(ckptIn, opt(rest, "--hidden").map(_.toInt).getOrElse(256)) // vocabulary only
        val es = entries(corpus).zipWithIndex.filter(_._2 % sn == si).map(_._1).take(maxGames)
        println(s"extract shard $si/$sn: ${es.size} games -> $out")
        val oos = new ObjectOutputStream(new BufferedOutputStream(new GZIPOutputStream(new FileOutputStream(out))))
        try {
            // The kind vocabulary goes AFTER the games: kinds are assigned as actions are
            // encoded, so written first (as before) it was empty for a cold start and the
            // reader could not remap slots between caches written by different JVMs.
            oos.writeObject(CacheFormat)
            es.foreach(e => extractOne(e, focus).foreach { cg => oos.writeObject(cg); oos.reset() })
            oos.writeObject("END")
            oos.writeObject(ActionFeatures.vocab.toVector)
            oos.writeObject(Integer.valueOf(ActionFeatures.KindSlots))
            oos.writeObject(Integer.valueOf(ActionEffects.width))
            println(ActionEffects.report)
        } finally oos.close()
    }

    private val CacheFormat = "cw-extract-2"

    /** Read caches, remapping each cache's action-kind one-hot onto this JVM's vocabulary. */
    private def readCache(f : File) : Vector[CachedGame] = {
        val ois = new ObjectInputStream(new BufferedInputStream(new GZIPInputStream(new FileInputStream(f))))
        try {
            if (ois.readObject() != CacheFormat) sys.error(s"$f: old extract cache format (kind vocabulary not recoverable) - re-run extract")
            val out = ArrayBuffer[CachedGame]()
            var o = ois.readObject()
            while (o != "END") { out += o.asInstanceOf[CachedGame]; o = ois.readObject() }
            val vocab = ois.readObject().asInstanceOf[Vector[(String, Int)]]
            val cacheK = ois.readObject().asInstanceOf[Integer].intValue
            val K = ActionFeatures.KindSlots
            if (cacheK != K) sys.error(s"$f was extracted with CW_KIND_SLOTS=$cacheK but this JVM has $K - feature widths differ")
            // effect-block width (written after the kind width; absent in caches from before CW_EFFECTS)
            val cacheE = try ois.readObject().asInstanceOf[Integer].intValue catch { case _ : java.io.EOFException => 0 }
            if (cacheE != ActionEffects.width) sys.error(s"$f was extracted with effect width $cacheE but this JVM has ${ActionEffects.width} (CW_EFFECTS) - re-extract or match CW_EFFECTS")
            val remap = Array.tabulate(K)(i => i)
            vocab.foreach { case (name, slot) => if (slot < K - 4) remap(slot) = ActionFeatures.slotFor(name) }
            out.foreach(_.policy.foreach(_.actions.foreach { a =>
                var s = 0; while (s < K && a(s) == 0.0) s += 1
                if (s < K && remap(s) != s) { a(s) = 0.0; a(remap(s)) = 1.0 }
            }))
            out.toVector
        } finally ois.close()
    }

    // ---- train ---------------------------------------------------------------------

    def run(args : Seq[String]) : Unit = {
        val corpus = args.lift(0).getOrElse(sys.error("usage: traintrace <corpus> <ckptIn|cold> <epochs> <hidden> <lr> [options]"))
        val ckptIn = args.lift(1).getOrElse("cold")
        val epochs = args.lift(2).map(_.toInt).getOrElse(8)
        val hidden = args.lift(3).map(_.toInt).getOrElse(256)
        val lr     = args.lift(4).map(_.toDouble).getOrElse(0.0001)
        val rest   = args.drop(5)
        val tag    = opt(rest, "--tag").getOrElse("Run1")
        val iter   = opt(rest, "--iter").map(_.toInt).getOrElse(0)
        val focus  = parseFocus(opt(rest, "--focus"))
        val holdF  = opt(rest, "--holdout").map(_.toDouble).getOrElse(0.1)
        val maxGames = opt(rest, "--max-games").map(_.toInt).getOrElse(Int.MaxValue)
        val doValue  = !rest.contains("--policy-only")
        val doPolicy = !rest.contains("--value-only")
        val stamp  = new java.text.SimpleDateFormat("yyyyMMdd_HHmm").format(new java.util.Date())
        val outDir = opt(rest, "--out").getOrElse(new File(Checkpoint.Dir, s"${tag}_iter${iter}_$stamp").getPath)

        println("\n========== TRAIN ON RECORDED GAMES ==========")
        println(s"corpus: $corpus\nfrom:   $ckptIn\nout:    $outDir  (tag=$tag iter=$iter)")
        println(s"epochs=$epochs hidden=$hidden lr=$lr focus=${focus.map(_.map(_.short).mkString(",")).getOrElse("all seats")} value=$doValue policy=$doPolicy holdout=$holdF\n")

        val (policy, value, meta) = loadModels(ckptIn, hidden)
        println(s"loaded: $meta")

        val cdir = new File(corpus)
        val caches = if (cdir.isDirectory) Option(cdir.listFiles).map(_.toVector).getOrElse(Vector()).filter(_.getName.endsWith(".ex.gz")).sortBy(_.getName) else Vector()
        val games0 : Vector[CachedGame] =
            if (caches.nonEmpty) { println(s"reading ${caches.size} extract caches"); caches.flatMap(readCache).take(maxGames) }
            else {
                val es = entries(corpus).take(maxGames)
                println(s"replaying ${es.size} games (in-process; use `extract --shard` for large corpora)")
                es.flatMap(e => extractOne(e, focus))
            }
        if (games0.isEmpty) sys.error("no games extracted")
        // --weights <manifest.tsv>: re-tier cached games without re-extracting them
        // (caches carry the weights they were extracted with; a game the manifest gives
        // zero weight, or does not list, is dropped).
        val games : Vector[CachedGame] = opt(rest, "--weights") match {
            case None => games0
            case Some(m) =>
                val w = entries(m).map(e => new File(e.path).getName -> e).toMap
                val kept = games0.flatMap(g => w.get(g.name).map(e => new CachedGame(g.name, e.valueWeight, e.policyWeight, g.value, g.policy, g.summary)))
                println(s"re-weighted from $m: kept ${kept.size} of ${games0.size} cached games")
                kept
        }

        // hold out whole games, deterministically by name
        // --fold K/N: k-fold cross-validation instead (games sorted by name, every N-th from offset K held out)
        val (hold, train) = opt(rest, "--fold") match {
            case Some(f) =>
                val Array(k, n) = f.split("/").map(_.toInt)
                val order = games.map(_.name).sorted.zipWithIndex.toMap
                games.partition(g => order(g.name) % n == k)
            case None => games.partition(g => holdF > 0 && (math.abs(g.name.hashCode) % 1000) < holdF * 1000)
        }
        def flatV(gs : Vector[CachedGame]) = gs.flatMap(g => g.value.map(e => (e, g.valueWeight))).filter(_._2 > 0)
        def flatP(gs : Vector[CachedGame]) = gs.flatMap(g => g.policy.map(e => (e, g.policyWeight))).filter(_._2 > 0)
        val trV = flatV(train); val trP = flatP(train); val hoV = flatV(hold); val hoP = flatP(hold)
        println(f"\ngames: ${games.size} (train ${train.size}, holdout ${hold.size})")
        println(f"value examples:  train ${trV.size}%7d  holdout ${hoV.size}%6d")
        println(f"policy examples: train ${trP.size}%7d  holdout ${hoP.size}%6d   kinds in vocab: ${ActionFeatures.vocabSize} (overflowing into shared slots: ${ActionFeatures.vocabOverflow})")

        def vLoss(d : Vector[(Example, Double)]) = SelfPlay.logLoss(value, d.map(_._1).toArray)
        def pStats(d : Vector[(PolicyExample, Double)]) : (Double, Double) = {
            if (d.isEmpty) return (0.0, 0.0)
            var top1 = 0; var nll = 0.0
            d.foreach { case (ex, _) =>
                val z = policy.logits(ex.state, ex.actions); val m = z.max
                val lse = m + math.log(z.map(x => math.exp(x - m)).sum)
                nll += lse - z(ex.chosen)
                if (z.indexOf(m) == ex.chosen) top1 += 1
            }
            (100.0 * top1 / d.size, nll / d.size)
        }
        val chance = if (hoP.isEmpty) 0.0 else 100.0 * hoP.map(p => 1.0 / p._1.actions.length).sum / hoP.size
        def report(when : String) : Unit = {
            val (pa, pn) = pStats(hoP); val (ta, tn) = pStats(trP)
            println(f"  [$when] value logloss train ${vLoss(trV)}%.4f holdout ${vLoss(hoV)}%.4f | policy top1 train $ta%.1f%% holdout $pa%.1f%% (chance $chance%.1f%%) nll holdout $pn%.3f")
        }
        report("before")

        // weight w -> ceil(w) passes at lr * w / ceil(w)  (10x wins without 10x step size)
        val rng = new scala.util.Random(20261220L)
        var e = 0
        while (e < epochs) {
            if (doValue) rng.shuffle(trV).foreach { case (ex, w) =>
                val reps = math.ceil(w).toInt; val l = lr * w / reps
                var r = 0; while (r < reps) { value.train(ex.features, ex.label, l); r += 1 }
            }
            if (doPolicy) rng.shuffle(trP).foreach { case (ex, w) =>
                val reps = math.ceil(w).toInt; val l = lr * w / reps
                var r = 0; while (r < reps) { policy.trainDecision(ex.state, ex.actions, ex.chosen, l); r += 1 }
            }
            report(s"epoch ${e + 1}")
            e += 1
        }

        Checkpoint.saveToDir(outDir, policy, value, iter, 0.0, 0.0, tag)
        val pw = new PrintWriter(new File(outDir, "traintrace.txt"))
        try {
            pw.println(s"corpus=$corpus from=$ckptIn epochs=$epochs hidden=$hidden lr=$lr focus=${focus.map(_.map(_.short).mkString(",")).getOrElse("all")}")
            games.foreach(g => pw.println(g.summary))
        } finally pw.close()
        println(s"\nsaved $outDir/{best.policy,best.value,best.kinds,best.meta,traintrace.txt}")
    }

    /** Old signature, kept for callers: traintrace <dir> <ckpt> <epochs> <hidden> <lr>. */
    def run(traceDir : String, ckptDir : String, epochs : Int, hidden : Int, lr : Double) : Unit =
        run(Seq(traceDir, ckptDir, epochs.toString, hidden.toString, lr.toString))
}
