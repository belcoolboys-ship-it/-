package com.belcoolboys.chesscoach

import com.belcoolboys.chesscoach.chess.Board
import com.belcoolboys.chesscoach.chess.Engine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineTest {

    @Test
    fun findsMateInOne() {
        val board = Board.fromFen("r1bqkb1r/pppp1ppp/2n2n2/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 4 4")
        val engine = Engine(thinkMs = 1000, maxDepth = 2)
        try {
            engine.ask(board)
            var analysis = engine.state
            val deadline = System.currentTimeMillis() + 15000
            while (!analysis.done && System.currentTimeMillis() < deadline) {
                Thread.sleep(50)
                analysis = engine.state
            }
            assertTrue("движок не завершил анализ: $analysis", analysis.done)
            assertEquals("h5f7", analysis.best?.uci())
            assertEquals(1, analysis.mateIn)
        } finally {
            engine.close()
        }
    }

    @Test
    fun returnsLegalMoveFromStart() {
        val board = Board.start()
        val engine = Engine(thinkMs = 500, maxDepth = 2)
        try {
            engine.ask(board)
            var analysis = engine.state
            val deadline = System.currentTimeMillis() + 15000
            while (!analysis.done && System.currentTimeMillis() < deadline) {
                Thread.sleep(50)
                analysis = engine.state
            }
            assertTrue(analysis.done)
            assertTrue(analysis.best != null && board.legalMoves().contains(analysis.best))
        } finally {
            engine.close()
        }
    }
}
