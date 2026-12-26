package com.belcoolboys.chesscoach.vision

import com.belcoolboys.chesscoach.chess.Board
import com.belcoolboys.chesscoach.chess.Move
import com.belcoolboys.chesscoach.chess.QUEEN
import com.belcoolboys.chesscoach.chess.fileOf
import com.belcoolboys.chesscoach.chess.makeSquare
import com.belcoolboys.chesscoach.chess.rankOf
import kotlin.math.max

enum class MatchStatus { NOCHANGE, TOOMANY, UNCLEAR, MOVE }

data class MatchResult(val status: MatchStatus, val move: Move?)

object Recognizer {
    const val LO = 5.0
    const val HI = 15.0
    const val UNEXPLAINED = 0.5
    const val MAX_COST = 0.9
    const val MIN_MARGIN = 0.4

    fun affectedSquares(move: Move): Set<Int> {
        val sqs = mutableSetOf(move.from, move.to)
        val rank = rankOf(move.from)
        if (move.castling) {
            if (fileOf(move.to) > fileOf(move.from)) {
                sqs.add(makeSquare(7, rank))
                sqs.add(makeSquare(5, rank))
            } else {
                sqs.add(makeSquare(0, rank))
                sqs.add(makeSquare(3, rank))
            }
        } else if (move.enPassant) {
            sqs.add(makeSquare(fileOf(move.to), rank))
        }
        return sqs
    }

    fun matchMove(board: Board, scores: FloatArray, sens: Double = 1.0): MatchResult {
        val lo = LO / sens
        val hi = HI / sens
        val sorted = scores.sorted()
        val med = ((sorted[31] + sorted[32]) / 2.0).toDouble()
        if (med > lo) return MatchResult(MatchStatus.TOOMANY, null)
        val n = FloatArray(64) { i ->
            val s = max(scores[i].toDouble() - med, 0.0)
            ((s - lo) / (hi - lo)).coerceIn(0.0, 1.0).toFloat()
        }
        val sortedN = n.sorted()
        if (sortedN[62] < 0.3f) return MatchResult(MatchStatus.NOCHANGE, null)
        if (n.count { it > 0.5f } > 6) return MatchResult(MatchStatus.TOOMANY, null)
        data class Cand(val cost: Double, val move: Move)
        val cands = ArrayList<Cand>()
        for (mv in board.legalMoves()) {
            if (mv.promotion != 0 && mv.promotion != QUEEN) continue
            val mask = affectedSquares(mv)
            var cost = 0.0
            for (sq in 0..63) {
                cost += if (sq in mask) 1.0 - n[sq] else UNEXPLAINED * n[sq]
            }
            cands.add(Cand(cost, mv))
        }
        if (cands.isEmpty()) return MatchResult(MatchStatus.UNCLEAR, null)
        cands.sortBy { it.cost }
        val second = if (cands.size > 1) cands[1].cost else 9.9
        if (cands[0].cost > MAX_COST || second - cands[0].cost < MIN_MARGIN) {
            return MatchResult(MatchStatus.UNCLEAR, null)
        }
        return MatchResult(MatchStatus.MOVE, cands[0].move)
    }
}
