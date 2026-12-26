package com.belcoolboys.chesscoach

import com.belcoolboys.chesscoach.chess.Board
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardTest {

    @Test
    fun perftStartPosition() {
        val board = Board.start()
        assertEquals(20L, board.perft(1))
        assertEquals(400L, board.perft(2))
        assertEquals(8902L, board.perft(3))
        assertEquals(197281L, board.perft(4))
    }

    @Test
    fun perftKiwipete() {
        val board = Board.fromFen("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1")
        assertEquals(48L, board.perft(1))
        assertEquals(2039L, board.perft(2))
        assertEquals(97862L, board.perft(3))
    }

    @Test
    fun perftEndgameWithEnPassant() {
        val board = Board.fromFen("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1")
        assertEquals(14L, board.perft(1))
        assertEquals(191L, board.perft(2))
        assertEquals(2812L, board.perft(3))
        assertEquals(43238L, board.perft(4))
    }

    @Test
    fun perftPromotions() {
        val board = Board.fromFen("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1")
        assertEquals(6L, board.perft(1))
        assertEquals(264L, board.perft(2))
        assertEquals(9467L, board.perft(3))
    }

    @Test
    fun perftTrickyCastling() {
        val board = Board.fromFen("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8")
        assertEquals(44L, board.perft(1))
        assertEquals(1486L, board.perft(2))
        assertEquals(62379L, board.perft(3))
    }

    @Test
    fun fenRoundTrip() {
        assertEquals(Board.STARTER_FEN, Board.start().fen())
    }

    @Test
    fun movesProduceExpectedFen() {
        var board = Board.start()
        for (text in listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1b5")) {
            val move = board.parseMove(text)
            assertTrue("не удалось разобрать ход $text", move != null)
            board = board.played(move!!)
        }
        assertEquals(
            "r1bqkbnr/pppp1ppp/2n5/1B2p3/4P3/5N2/PPPP1PPP/RNBQK2R b KQkq - 3 3",
            board.fen(),
        )
    }

    @Test
    fun parsesSanAndUci() {
        val board = Board.start()
        assertEquals("g1f3", board.parseMove("Nf3")?.uci())
        assertEquals("e2e4", board.parseMove("e4")?.uci())
        assertEquals("e2e4", board.parseMove("e2e4")?.uci())
        val castling = Board.fromFen("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1")
        assertEquals("e1g1", castling.parseMove("O-O")?.uci())
        assertEquals("e1c1", castling.parseMove("O-O-O")?.uci())
    }

    @Test
    fun detectsCheckmate() {
        val mate = Board.fromFen("rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3")
        assertTrue(mate.isCheckmate())
    }

    @Test
    fun describesMoveInRussian() {
        val board = Board.start()
        val move = board.parseMove("e2e4")!!
        assertEquals("Пешка e2-e4 (e4)", board.describeMove(move))
    }
}
