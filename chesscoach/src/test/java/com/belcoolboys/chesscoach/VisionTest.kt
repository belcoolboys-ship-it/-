package com.belcoolboys.chesscoach

import com.belcoolboys.chesscoach.chess.Board
import com.belcoolboys.chesscoach.chess.squareFromName
import com.belcoolboys.chesscoach.vision.BoardGeometry
import com.belcoolboys.chesscoach.vision.Frame
import com.belcoolboys.chesscoach.vision.Frames
import com.belcoolboys.chesscoach.vision.MatchStatus
import com.belcoolboys.chesscoach.vision.Point
import com.belcoolboys.chesscoach.vision.Recognizer
import com.belcoolboys.chesscoach.vision.Stability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class VisionTest {

    @Test
    fun homographyMapsCorners() {
        val corners = listOf(Point(100f, 400f), Point(700f, 400f), Point(700f, 100f), Point(100f, 100f))
        val geo = BoardGeometry(corners, 256)
        val a1 = geo.toTop(Point(100f, 400f))
        assertEquals(0.0, a1.x.toDouble(), 0.01)
        assertEquals(256.0, a1.y.toDouble(), 0.01)
        val center = geo.squareCenter(squareFromName("e4"))
        val back = geo.toCamera(Point(144f, 144f))
        assertEquals(center.x.toDouble(), back.x.toDouble(), 0.01)
        assertEquals(center.y.toDouble(), back.y.toDouble(), 0.01)
    }

    @Test
    fun warpIdentityKeepsImage() {
        val geo = BoardGeometry(
            listOf(Point(0f, 256f), Point(256f, 256f), Point(256f, 0f), Point(0f, 0f)),
            256,
        )
        val pattern = FloatArray(256 * 256) { (it % 251).toFloat() }
        val warped = Frames.warp(Frame(256, 256, pattern), geo.topToCam, 256)
        for (i in pattern.indices) {
            assertTrue("пиксель $i изменился", abs(warped.gray[i] - pattern[i]) < 0.01f)
        }
    }

    @Test
    fun squareScoresPeakAtChangedSquare() {
        val n = 256
        val base = FloatArray(n * n) { 100f }
        val changed = base.copyOf()
        for (y in 192 until 224) for (x in 128 until 160) changed[y * n + x] = 200f
        val scores = Frames.squareScores(Frame(n, n, base), Frame(n, n, changed), margin = 7)
        val e2 = squareFromName("e2")
        assertEquals(e2, scores.toList().indexOf(scores.max()))
        assertTrue(scores[e2] > 50f)
        assertTrue(scores[squareFromName("a1")] < 1f)
    }

    @Test
    fun matchMoveRecognizesDoublePawnPush() {
        val board = Board.start()
        val move = board.parseMove("e2e4")!!
        val raw = FloatArray(64) { 0f }
        for (sq in Recognizer.affectedSquares(move)) raw[sq] = 20f
        val result = Recognizer.matchMove(board, raw)
        assertEquals(MatchStatus.MOVE, result.status)
        assertEquals("e2e4", result.move?.uci())
    }

    @Test
    fun matchMoveStatuses() {
        val board = Board.start()
        assertEquals(MatchStatus.NOCHANGE, Recognizer.matchMove(board, FloatArray(64)).status)
        assertEquals(MatchStatus.TOOMANY, Recognizer.matchMove(board, FloatArray(64) { 20f }).status)
    }

    @Test
    fun stabilityFiresAfterSettle() {
        val stability = Stability(200)
        val frame = Frame(64, 64, FloatArray(64 * 64) { 100f })
        assertNull(stability.update(frame, 1000))
        assertNull(stability.update(frame, 1100))
        assertTrue(stability.update(frame, 1300) != null)
    }
}
