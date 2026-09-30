package cws

import hrf.colmat._
import java.io.File
import scala.io.Source

/** Training on saved trace files — converts game action logs into labeled examples
 *  via LearnFromUser.examplesFrom and trains the value net on them. */
object TrainTrace {

    /** Load checkpoint from ckptDir, train on all .txt files in traceDir, save back to checkpoints/ */
    def run(traceDir : String, ckptDir : String, epochs : Int, hidden : Int, lr : Double) : Unit = {
        println(f"\n========== TRAIN ON TRACE CORPUS ==========")
        println(f"trace dir: $traceDir")
        println(f"checkpoint: $ckptDir")
        println(f"epochs: $epochs, hidden: $hidden, lr: $lr\n")

        // Load checkpoint
        val policyFile = new File(ckptDir, "best.policy")
        val valueFile = new File(ckptDir, "best.value")
        val metaFile = new File(ckptDir, "best.meta")

        if (!policyFile.exists || !valueFile.exists) {
            println(s"ERROR: Checkpoint files not found in $ckptDir")
            System.exit(1)
        }

        val meta = if (metaFile.exists) Source.fromFile(metaFile).getLines().mkString(" ").trim else "(no meta)"
        println(f"Loaded checkpoint [$meta]\n")

        // Set CW_CKPT_DIR to the source checkpoint directory so Checkpoint.loadPolicy/loadValue load from there
        System.setProperty("CW_CKPT_DIR", ckptDir)

        val policy = Checkpoint.loadPolicy(Features.dim, ActionFeatures.dim, hidden).getOrElse {
            println("ERROR: Failed to load policy from checkpoint")
            System.exit(1)
            null
        }
        val value = Checkpoint.loadValue(Features.dim, hidden).getOrElse {
            println("ERROR: Failed to load value from checkpoint")
            System.exit(1)
            null
        }

        // Reset CW_CKPT_DIR to default for saving
        System.clearProperty("CW_CKPT_DIR")

        // Load all trace files - either from a file list or directory
        val traceFiles = {
            val fileListPath = new File(traceDir, "corpus_files.txt")
            if (fileListPath.exists) {
                // Read from corpus_files.txt (one path per line)
                println(f"Loading trace files from $fileListPath")
                Source.fromFile(fileListPath).getLines().map(_.trim).filter(_.nonEmpty).map(new File(_)).toArray
            } else {
                // Fall back to directory listing
                new File(traceDir).listFiles().filter(_.getName.endsWith(".txt")).sortBy(_.getName)
            }
        }

        if (traceFiles.isEmpty) {
            println(s"ERROR: No trace files found")
            System.exit(1)
        }

        println(f"Found ${traceFiles.length} trace files\n")

        // Convert traces to Examples
        val allExamples = scala.collection.mutable.ArrayBuffer[Example]()
        val allWinners = scala.collection.mutable.ArrayBuffer[$[Faction]]()
        var gamesLoaded = 0
        var gamesWithWinners = 0

        traceFiles.foreach { f =>
            val lines = Source.fromFile(f).getLines().toSeq
            // Filter out HTML lines, blank lines, and metadata - only keep action strings
            // Actions either end with ) or are simple phase markers (StartAction, DoomPhaseAction, etc.)
            val actionLines = lines.filter { line =>
                val trimmed = line.trim
                if (trimmed.isEmpty) false
                else if (trimmed.startsWith("<")) false
                else if (trimmed.startsWith("FINAL_SCORE")) false
                else if (trimmed.startsWith("BREAKDOWN")) false
                else if (trimmed.startsWith("ALL_DOOM")) false
                else if (trimmed.contains("Action")) true  // Anything with "Action" is likely an action
                else false
            }
            val (examples, winners) = LearnFromUser.examplesFrom(actionLines)
            allExamples ++= examples
            allWinners += winners
            if (winners.nonEmpty) gamesWithWinners += 1
            gamesLoaded += 1
            if (gamesLoaded % 10 == 0) print(f"  loaded $gamesLoaded games\r")
        }
        println(f"  loaded $gamesLoaded games (${allExamples.length} examples, $gamesWithWinners with winners)")

        if (allExamples.isEmpty) {
            println("ERROR: No examples extracted from traces")
            System.exit(1)
        }

        // Train value net on the examples
        println(f"\nTraining value net for $epochs epochs on ${allExamples.length} examples...")
        val data = allExamples.toArray
        var beforeLoss = SelfPlay.logLoss(value, data)
        println(f"  initial loss: ${beforeLoss}%.6f")

        var e = 0
        while (e < epochs) {
            // Train on all examples (no shuffle for now, deterministic)
            var k = 0
            while (k < data.length) {
                val ex = data(k)
                value.train(ex.features, ex.label, lr)
                k += 1
            }
            val loss = SelfPlay.logLoss(value, data)
            println(f"  epoch ${e + 1}%2d | loss: ${loss}%.6f")
            e += 1
        }

        val afterLoss = SelfPlay.logLoss(value, data)
        println(f"\nFinal loss: ${afterLoss}%.6f (delta: ${beforeLoss - afterLoss}%.6f)\n")

        // Save as iter 14 checkpoint
        val runTag = "R39"
        val saveIter = 14
        val bestGameScore = 0.614225  // iter 11's best
        println(f"Saving trained checkpoint as ${runTag}_iter$saveIter...")
        Checkpoint.save(policy, value, saveIter, 0.0, bestGameScore, runTag)
        println(f"Saved to ${Checkpoint.Dir}/best.*")

        // Also save a dated copy
        val timestamp = new java.text.SimpleDateFormat("yyyyMMdd_HHmm").format(new java.util.Date())
        val archiveDir = s"${Checkpoint.Dir}/${runTag}_iter${saveIter}_${timestamp}"
        Checkpoint.saveToDir(archiveDir, policy, value, saveIter, 0.0, bestGameScore, runTag)
        println(f"Archived to $archiveDir/")
    }
}
