package com.belcoolboys.chesscoach.chess

import kotlin.math.abs

class Engine(private val thinkMs: Int = 2000, private val maxDepth: Int = 3) {

    data class Analysis(
        val fen: String = "",
        val depth: Int = 0,
        val scoreCp: Int = 0,
        val mateIn: Int? = null,
        val best: Move? = null,
        val done: Boolean = false,
        val error: String = "",
    )

    companion object {
        private const val MATE = 100000
        private const val MATE_THRESHOLD = MATE / 2
        private const val INF = 1000000
    }

    @Volatile
    var state: Analysis = Analysis()
        private set

    private val lock = Object()

    @Volatile
    private var pending: Board? = null

    @Volatile
    private var epoch: Int = 0

    @Volatile
    private var stopped = false

    @Volatile
    private var nodes = 0

    private val worker = Thread({ loop() }, "chess-engine").apply {
        isDaemon = true
        start()
    }

    fun ask(board: Board) {
        synchronized(lock) {
            epoch++
            pending = board
            state = Analysis(fen = board.fen())
            lock.notify()
        }
    }

    fun cancel() {
        synchronized(lock) {
            epoch++
            pending = null
            state = Analysis()
        }
    }

    fun close() {
        synchronized(lock) {
            stopped = true
            lock.notify()
        }
    }

    private fun loop() {
        while (true) {
            val board: Board
            val myEpoch: Int
            synchronized(lock) {
                while (pending == null && !stopped) {
                    try {
                        lock.wait()
                    } catch (e: InterruptedException) {
                        return
                    }
                }
                if (stopped) return
                board = pending!!
                pending = null
                myEpoch = epoch
            }
            try {
                think(board, myEpoch)
            } catch (e: Exception) {
                publish(myEpoch, Analysis(fen = board.fen(), error = e.message ?: e.javaClass.simpleName))
            }
        }
    }

    private fun publish(myEpoch: Int, analysis: Analysis): Boolean {
        if (stopped || myEpoch != epoch) return false
        state = analysis
        return true
    }

    private class SearchTimeout : RuntimeException()

    private fun checkTime(deadline: Long) {
        nodes++
        if (nodes and 1023 == 0 && System.currentTimeMillis() > deadline) throw SearchTimeout()
    }

    private fun think(board: Board, myEpoch: Int) {
        val deadline = System.currentTimeMillis() + thinkMs
        var best = Analysis(fen = board.fen())
        var completed = false
        try {
            for (depth in 1..maxDepth) {
                val (move, rawScore) = searchRoot(board, depth, deadline)
                if (stopped || myEpoch != epoch) return
                val whiteScore = if (board.whiteTurn) rawScore else -rawScore
                best = Analysis(
                    fen = board.fen(),
                    depth = depth,
                    scoreCp = whiteScore,
                    mateIn = mateInWhite(whiteScore),
                    best = move,
                )
                publish(myEpoch, best)
                completed = true
                if (abs(rawScore) >= MATE_THRESHOLD) break
            }
        } catch (t: SearchTimeout) {
        }
        if (completed && !stopped && myEpoch == epoch) publish(myEpoch, best.copy(done = true))
    }

    private fun mateInWhite(scoreWhite: Int): Int? {
        if (abs(scoreWhite) < MATE_THRESHOLD) return null
        val plies = MATE - abs(scoreWhite)
        val n = (plies + 1) / 2
        return if (scoreWhite > 0) n else -n
    }

    private fun searchRoot(board: Board, depth: Int, deadline: Long): Pair<Move?, Int> {
        val moves = orderedMoves(board)
        if (moves.isEmpty()) return null to 0
        var alpha = -INF
        var bestMove: Move? = null
        var bestScore = -INF
        for (mv in moves) {
            val score = -negamax(board.played(mv), depth - 1, -INF, -alpha, 1, deadline)
            if (score > bestScore) {
                bestScore = score
                bestMove = mv
            }
            if (score > alpha) alpha = score
        }
        return bestMove to bestScore
    }

    private fun negamax(board: Board, depth: Int, alpha: Int, beta: Int, ply: Int, deadline: Long): Int {
        checkTime(deadline)
        val moves = board.legalMoves()
        if (moves.isEmpty()) return if (board.inCheck()) -MATE + ply else 0
        if (depth == 0) return evaluateSide(board)
        var best = -INF
        var a = alpha
        for (mv in orderedMoves(board, moves)) {
            val score = -negamax(board.played(mv), depth - 1, -beta, -a, ply + 1, deadline)
            if (score > best) best = score
            if (best > a) a = best
            if (a >= beta) break
        }
        return best
    }

    private fun orderedMoves(board: Board, moves: List<Move> = board.legalMoves()): List<Move> =
        moves.sortedByDescending { mv ->
            val victim = board.squares[mv.to]
            val captureValue = when {
                mv.enPassant -> PIECE_VALUES[PAWN]
                victim != 0 -> PIECE_VALUES[typeOf(victim)]
                else -> 0
            }
            captureValue - PIECE_VALUES[typeOf(board.squares[mv.from])] / 10
        }

    private fun evaluateSide(board: Board): Int {
        val e = evaluateWhite(board)
        return if (board.whiteTurn) e else -e
    }

    private fun evaluateWhite(board: Board): Int {
        var score = 0
        for (sq in 0..63) {
            val p = board.squares[sq]
            if (p == 0) continue
            val t = typeOf(p)
            val white = isWhitePiece(p)
            val idx = if (white) (7 - rankOf(sq)) * 8 + fileOf(sq) else rankOf(sq) * 8 + fileOf(sq)
            val value = PIECE_VALUES[t] + (PST[t]?.get(idx) ?: 0)
            score += if (white) value else -value
        }
        return score
    }

    private val PST: Map<Int, IntArray> = mapOf(
        PAWN to intArrayOf(
            0, 0, 0, 0, 0, 0, 0, 0,
            50, 50, 50, 50, 50, 50, 50, 50,
            10, 10, 20, 30, 30, 20, 10, 10,
            5, 5, 10, 25, 25, 10, 5, 5,
            0, 0, 0, 20, 20, 0, 0, 0,
            5, -5, -10, 0, 0, -10, -5, 5,
            5, 10, 10, -20, -20, 10, 10, 5,
            0, 0, 0, 0, 0, 0, 0, 0,
        ),
        KNIGHT to intArrayOf(
            -50, -40, -30, -30, -30, -30, -40, -50,
            -40, -20, 0, 0, 0, 0, -20, -40,
            -30, 0, 10, 15, 15, 10, 0, -30,
            -30, 5, 15, 20, 20, 15, 5, -30,
            -30, 0, 15, 20, 20, 15, 0, -30,
            -30, 5, 10, 15, 15, 10, 5, -30,
            -40, -20, 0, 5, 5, 0, -20, -40,
            -50, -40, -30, -30, -30, -30, -40, -50,
        ),
        BISHOP to intArrayOf(
            -20, -10, -10, -10, -10, -10, -10, -20,
            -10, 0, 0, 0, 0, 0, 0, -10,
            -10, 0, 5, 10, 10, 5, 0, -10,
            -10, 5, 5, 10, 10, 5, 5, -10,
            -10, 0, 10, 10, 10, 10, 0, -10,
            -10, 10, 10, 10, 10, 10, 10, -10,
            -10, 5, 0, 0, 0, 0, 5, -10,
            -20, -10, -10, -10, -10, -10, -10, -20,
        ),
        ROOK to intArrayOf(
            0, 0, 0, 0, 0, 0, 0, 0,
            5, 10, 10, 10, 10, 10, 10, 5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            0, 0, 0, 5, 5, 0, 0, 0,
        ),
        QUEEN to intArrayOf(
            -20, -10, -10, -5, -5, -10, -10, -20,
            -10, 0, 0, 0, 0, 0, 0, -10,
            -10, 0, 5, 5, 5, 5, 0, -10,
            -5, 0, 5, 5, 5, 5, 0, -5,
            0, 0, 5, 5, 5, 5, 0, -5,
            -10, 5, 5, 5, 5, 5, 0, -10,
            -10, 0, 5, 0, 0, 0, 0, -10,
            -20, -10, -10, -5, -5, -10, -10, -20,
        ),
        KING to intArrayOf(
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -20, -30, -30, -40, -40, -30, -30, -20,
            -10, -20, -20, -20, -20, -20, -20, -10,
            20, 20, 0, 0, 0, 0, 20, 20,
            20, 30, 10, 0, 0, 10, 30, 20,
        ),
    )
}
