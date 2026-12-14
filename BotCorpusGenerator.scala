package cws

import java.io.{File, PrintWriter}
import scala.util.Random

/**
 * Generates bot-vs-bot games for training corpus.
 * Tracks win rates by faction to balance corpus generation.
 */
object BotCorpusGenerator extends App {

  val outputDir = new File("bot-corpus-R40")
  outputDir.mkdirs()

  val factions = List("GC", "BG", "YS", "CC", "OW", "WW", "AN", "SL", "TS", "FB", "DS")

  // Track wins per faction
  val wins = scala.collection.mutable.Map[String, Int]().withDefaultValue(0)
  val gamesPlayed = scala.collection.mutable.Map[String, Int]().withDefaultValue(0)

  val testSize = args.headOption.map(_.toInt).getOrElse(100)
  val targetWinsPerFaction = 10000

  println(s"=== BOT CORPUS GENERATOR ===")
  println(s"Test phase: $testSize games")
  println(s"Factions: ${factions.mkString(", ")}")
  println()

  val startTime = System.currentTimeMillis()

  // Phase 1: Test run to measure speed and win rates
  println("PHASE 1: Speed test and win rate measurement")
  for (i <- 0 until testSize) {
    val gameStart = System.currentTimeMillis()

    // Random 4-player matchup
    val players = Random.shuffle(factions).take(4)

    // Run bot game via SimRunner
    val result = runBotGame(players, i)

    val gameTime = (System.currentTimeMillis() - gameStart) / 1000.0

    // Track results
    val winner = result._1
    wins(winner) += 1
    players.foreach(f => gamesPlayed(f) += 1)

    // Save trace
    saveTrace(result._2, s"test-${players.mkString("-")}-game$i.txt")

    if ((i + 1) % 10 == 0) {
      val elapsed = (System.currentTimeMillis() - startTime) / 1000.0
      val avgTime = elapsed / (i + 1)
      println(f"  $i%4d games | ${gameTime}%.1f sec/game | avg ${avgTime}%.1f sec/game")
    }
  }

  val totalTime = (System.currentTimeMillis() - startTime) / 1000.0
  val avgGameTime = totalTime / testSize

  println()
  println("=== TEST RESULTS ===")
  println(f"Total time: ${totalTime}%.1f seconds")
  println(f"Avg per game: ${avgGameTime}%.1f seconds")
  println(f"Projected for 110k games: ${avgGameTime * 110000 / 3600}%.1f hours")
  println()

  println("Win rates:")
  factions.foreach { f =>
    val winRate = if (gamesPlayed(f) > 0) wins(f).toDouble / gamesPlayed(f) * 100 else 0.0
    println(f"  $f: ${wins(f)}%4d / ${gamesPlayed(f)}%4d games (${winRate}%.1f%%)")
  }
  println()

  // Phase 2: Calculate how many games needed per faction matchup
  println("PHASE 2: Calculating game distribution for 10k wins per faction")

  val avgWinRate = factions.map { f =>
    if (gamesPlayed(f) > 0) wins(f).toDouble / gamesPlayed(f) else 0.25
  }.sum / factions.size

  println(f"Average win rate: ${avgWinRate * 100}%.1f%%")

  factions.foreach { f =>
    val winRate = if (gamesPlayed(f) > 0) wins(f).toDouble / gamesPlayed(f) else avgWinRate
    val gamesNeeded = (targetWinsPerFaction / winRate).toInt
    val totalTime = gamesNeeded * avgGameTime / 3600.0
    println(f"  $f needs ~$gamesNeeded%6d games for 10k wins (${totalTime}%.1f hours)")
  }

  println()
  println("Next step: Run full corpus generation with balanced faction distribution")


  // Helper: Run a bot game
  def runBotGame(players: List[String], gameNum: Int): (String, String) = {
    // TODO: This needs to call actual SimRunner with bot players
    // For now, placeholder that simulates game structure

    // Simulate game trace
    val winner = players(Random.nextInt(players.size))
    val doom = 8 + Random.nextInt(15)
    val spellbooks = 1 + Random.nextInt(4)
    val aps = 5 + Random.nextInt(5)

    val trace = s"""GAME START: ${players.mkString(" vs ")}
|WINNER: $winner
|DOOM: $doom
|SPELLBOOKS: $spellbooks
|ACTION_PHASES: $aps
|GAME END
""".stripMargin

    (winner, trace)
  }

  // Helper: Save trace file
  def saveTrace(content: String, filename: String): Unit = {
    val file = new File(outputDir, filename)
    val writer = new PrintWriter(file)
    try {
      writer.write(content)
    } finally {
      writer.close()
    }
  }
}
