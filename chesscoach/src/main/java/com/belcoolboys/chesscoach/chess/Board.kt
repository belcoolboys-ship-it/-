package com.belcoolboys.chesscoach.chess

const val PAWN = 1
const val KNIGHT = 2
const val BISHOP = 3
const val ROOK = 4
const val QUEEN = 5
const val KING = 6
const val WHITE_FLAG = 8

val PIECE_VALUES = intArrayOf(0, 100, 320, 330, 500, 900, 20000)

val KNIGHT_DIRS = listOf(1 to 2, 2 to 1, 2 to -1, 1 to -2, -1 to -2, -2 to -1, -2 to 1, -1 to 2)
val KING_DIRS = listOf(1 to 0, 1 to 1, 0 to 1, -1 to 1, -1 to 0, -1 to -1, 0 to -1, 1 to -1)
val ROOK_DIRS = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
val BISHOP_DIRS = listOf(1 to 1, 1 to -1, -1 to 1, -1 to -1)

fun fileOf(sq: Int) = sq % 8
fun rankOf(sq: Int) = sq / 8
fun makeSquare(file: Int, rank: Int) = file + rank * 8
fun squareName(sq: Int): String = "" + ('a'.code + fileOf(sq)).toChar() + (rankOf(sq) + 1)

fun squareFromName(name: String): Int {
    require(name.length == 2) { "Плохой квадрат: $name" }
    val f = name[0].lowercaseChar() - 'a'
    val r = name[1] - '1'
    require(f in 0..7 && r in 0..7) { "Плохой квадрат: $name" }
    return makeSquare(f, r)
}

fun typeOf(p: Int) = p and 7
fun isWhitePiece(p: Int) = p and WHITE_FLAG != 0

fun pieceChar(type: Int, white: Boolean): Char {
    val c = " pnbrqk"[type]
    return if (white) c.uppercaseChar() else c
}

data class Move(
    val from: Int,
    val to: Int,
    val promotion: Int = 0,
    val enPassant: Boolean = false,
    val castling: Boolean = false,
) {
    fun uci(): String {
        val promo = when (promotion) {
            KNIGHT -> "n"
            BISHOP -> "b"
            ROOK -> "r"
            QUEEN -> "q"
            else -> ""
        }
        return squareName(from) + squareName(to) + promo
    }
}

class Board(
    val squares: IntArray,
    val whiteTurn: Boolean,
    val castling: Int,
    val epSquare: Int,
    val halfmove: Int,
    val fullmove: Int,
) {
    companion object {
        const val STARTER_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

        fun start(): Board = fromFen(STARTER_FEN)

        fun fromFen(fen: String): Board {
            val parts = fen.trim().split(Regex("\\s+"))
            require(parts.size >= 4) { "FEN: не хватает полей" }
            val squares = IntArray(64)
            var rank = 7
            var file = 0
            for (ch in parts[0]) {
                when {
                    ch == '/' -> {
                        rank--
                        file = 0
                    }
                    ch.isDigit() -> file += ch - '0'
                    else -> {
                        val type = " pnbrqk".indexOf(ch.lowercaseChar())
                        require(type in 1..6 && file in 0..7 && rank in 0..7) { "FEN: плохая расстановка" }
                        squares[makeSquare(file, rank)] = type or (if (ch.isUpperCase()) WHITE_FLAG else 0)
                        file++
                    }
                }
            }
            require(rank == 0 && file <= 8) { "FEN: плохая расстановка" }
            val whiteTurn = parts[1] == "w"
            var castling = 0
            if ('K' in parts[2]) castling = castling or 1
            if ('Q' in parts[2]) castling = castling or 2
            if ('k' in parts[2]) castling = castling or 4
            if ('q' in parts[2]) castling = castling or 8
            val epSquare = if (parts[3] == "-") -1 else squareFromName(parts[3])
            val halfmove = parts.getOrElse(4) { "0" }.toIntOrNull() ?: 0
            val fullmove = parts.getOrElse(5) { "1" }.toIntOrNull() ?: 1
            return Board(squares, whiteTurn, castling, epSquare, halfmove, fullmove)
        }

        private fun rookRightMask(sq: Int): Int = when (sq) {
            0 -> 2
            7 -> 1
            56 -> 8
            63 -> 4
            else -> 0
        }
    }

    fun fen(): String {
        val sb = StringBuilder()
        for (rank in 7 downTo 0) {
            var empty = 0
            for (file in 0..7) {
                val p = squares[makeSquare(file, rank)]
                if (p == 0) {
                    empty++
                } else {
                    if (empty > 0) {
                        sb.append(empty)
                        empty = 0
                    }
                    sb.append(pieceChar(typeOf(p), isWhitePiece(p)))
                }
            }
            if (empty > 0) sb.append(empty)
            if (rank > 0) sb.append('/')
        }
        sb.append(if (whiteTurn) " w " else " b ")
        val c = StringBuilder()
        if (castling and 1 != 0) c.append('K')
        if (castling and 2 != 0) c.append('Q')
        if (castling and 4 != 0) c.append('k')
        if (castling and 8 != 0) c.append('q')
        sb.append(if (c.isEmpty()) "-" else c.toString()).append(' ')
        sb.append(if (epSquare >= 0) squareName(epSquare) else "-")
        sb.append(' ').append(halfmove).append(' ').append(fullmove)
        return sb.toString()
    }

    fun kingSquare(white: Boolean): Int {
        val target = KING or (if (white) WHITE_FLAG else 0)
        for (i in 0..63) if (squares[i] == target) return i
        return -1
    }

    fun isAttacked(sq: Int, byWhite: Boolean): Boolean {
        val f = fileOf(sq)
        val r = rankOf(sq)
        val flag = if (byWhite) WHITE_FLAG else 0
        val pawnRank = if (byWhite) r - 1 else r + 1
        if (pawnRank in 0..7) {
            for (df in intArrayOf(-1, 1)) {
                val pf = f + df
                if (pf in 0..7 && squares[makeSquare(pf, pawnRank)] == (PAWN or flag)) return true
            }
        }
        for ((df, dr) in KNIGHT_DIRS) {
            val nf = f + df
            val nr = r + dr
            if (nf in 0..7 && nr in 0..7 && squares[makeSquare(nf, nr)] == (KNIGHT or flag)) return true
        }
        for ((df, dr) in KING_DIRS) {
            val nf = f + df
            val nr = r + dr
            if (nf in 0..7 && nr in 0..7 && squares[makeSquare(nf, nr)] == (KING or flag)) return true
        }
        for ((df, dr) in ROOK_DIRS) {
            var nf = f + df
            var nr = r + dr
            while (nf in 0..7 && nr in 0..7) {
                val p = squares[makeSquare(nf, nr)]
                if (p != 0) {
                    if (p == (ROOK or flag) || p == (QUEEN or flag)) return true
                    break
                }
                nf += df
                nr += dr
            }
        }
        for ((df, dr) in BISHOP_DIRS) {
            var nf = f + df
            var nr = r + dr
            while (nf in 0..7 && nr in 0..7) {
                val p = squares[makeSquare(nf, nr)]
                if (p != 0) {
                    if (p == (BISHOP or flag) || p == (QUEEN or flag)) return true
                    break
                }
                nf += df
                nr += dr
            }
        }
        return false
    }

    fun inCheck(white: Boolean = whiteTurn): Boolean = isAttacked(kingSquare(white), !white)

    private fun addPawnMove(out: MutableList<Move>, from: Int, to: Int, promo: Boolean, ep: Boolean = false) {
        if (promo) {
            for (t in intArrayOf(QUEEN, ROOK, BISHOP, KNIGHT)) out.add(Move(from, to, t, ep))
        } else {
            out.add(Move(from, to, 0, ep))
        }
    }

    private fun pawnMoves(from: Int, out: MutableList<Move>) {
        val f = fileOf(from)
        val r = rankOf(from)
        val dir = if (whiteTurn) 1 else -1
        val startRank = if (whiteTurn) 1 else 6
        val promoRank = if (whiteTurn) 7 else 0
        val oneRank = r + dir
        if (oneRank !in 0..7) return
        val one = makeSquare(f, oneRank)
        if (squares[one] == 0) {
            addPawnMove(out, from, one, oneRank == promoRank)
            if (r == startRank && squares[makeSquare(f, r + 2 * dir)] == 0) {
                out.add(Move(from, makeSquare(f, r + 2 * dir)))
            }
        }
        for (df in intArrayOf(-1, 1)) {
            val cf = f + df
            if (cf !in 0..7) continue
            val to = makeSquare(cf, oneRank)
            val target = squares[to]
            val enemy = target != 0 && isWhitePiece(target) != whiteTurn
            if (enemy || to == epSquare) {
                addPawnMove(out, from, to, oneRank == promoRank, ep = !enemy && to == epSquare)
            }
        }
    }

    private fun stepMoves(from: Int, dirs: Iterable<Pair<Int, Int>>, out: MutableList<Move>) {
        val f = fileOf(from)
        val r = rankOf(from)
        for ((df, dr) in dirs) {
            val nf = f + df
            val nr = r + dr
            if (nf !in 0..7 || nr !in 0..7) continue
            val to = makeSquare(nf, nr)
            val target = squares[to]
            if (target == 0 || isWhitePiece(target) != whiteTurn) out.add(Move(from, to))
        }
    }

    private fun slideMoves(from: Int, dirs: Iterable<Pair<Int, Int>>, out: MutableList<Move>) {
        val f = fileOf(from)
        val r = rankOf(from)
        for ((df, dr) in dirs) {
            var nf = f + df
            var nr = r + dr
            while (nf in 0..7 && nr in 0..7) {
                val to = makeSquare(nf, nr)
                val target = squares[to]
                if (target == 0) {
                    out.add(Move(from, to))
                } else {
                    if (isWhitePiece(target) != whiteTurn) out.add(Move(from, to))
                    break
                }
                nf += df
                nr += dr
            }
        }
    }

    private fun castlingMoves(from: Int, out: MutableList<Move>) {
        if (whiteTurn && from == 4) {
            if (castling and 1 != 0 && squares[5] == 0 && squares[6] == 0 && squares[7] == (ROOK or WHITE_FLAG)
                && !isAttacked(4, false) && !isAttacked(5, false) && !isAttacked(6, false)
            ) out.add(Move(4, 6, castling = true))
            if (castling and 2 != 0 && squares[3] == 0 && squares[2] == 0 && squares[1] == 0
                && squares[0] == (ROOK or WHITE_FLAG)
                && !isAttacked(4, false) && !isAttacked(3, false) && !isAttacked(2, false)
            ) out.add(Move(4, 2, castling = true))
        } else if (!whiteTurn && from == 60) {
            if (castling and 4 != 0 && squares[61] == 0 && squares[62] == 0 && squares[63] == ROOK
                && !isAttacked(60, true) && !isAttacked(61, true) && !isAttacked(62, true)
            ) out.add(Move(60, 62, castling = true))
            if (castling and 8 != 0 && squares[59] == 0 && squares[58] == 0 && squares[57] == 0
                && squares[56] == ROOK
                && !isAttacked(60, true) && !isAttacked(59, true) && !isAttacked(58, true)
            ) out.add(Move(60, 58, castling = true))
        }
    }

    fun pseudoLegalMoves(): List<Move> {
        val out = ArrayList<Move>(64)
        for (from in 0..63) {
            val p = squares[from]
            if (p == 0 || isWhitePiece(p) != whiteTurn) continue
            when (typeOf(p)) {
                PAWN -> pawnMoves(from, out)
                KNIGHT -> stepMoves(from, KNIGHT_DIRS, out)
                KING -> {
                    stepMoves(from, KING_DIRS, out)
                    castlingMoves(from, out)
                }
                BISHOP -> slideMoves(from, BISHOP_DIRS, out)
                ROOK -> slideMoves(from, ROOK_DIRS, out)
                QUEEN -> slideMoves(from, ROOK_DIRS + BISHOP_DIRS, out)
            }
        }
        return out
    }

    fun legalMoves(): List<Move> {
        val us = whiteTurn
        return pseudoLegalMoves().filter { mv ->
            val b = played(mv)
            !b.isAttacked(b.kingSquare(us), !us)
        }
    }

    fun played(move: Move): Board {
        val p = squares[move.from]
        require(p != 0) { "Ход из пустой клетки: ${move.uci()}" }
        val us = whiteTurn
        val flag = if (us) WHITE_FLAG else 0
        val next = squares.copyOf()
        next[move.from] = 0
        var captureSq = move.to
        if (move.enPassant) captureSq = makeSquare(fileOf(move.to), rankOf(move.from))
        val captured = next[captureSq]
        next[captureSq] = 0
        next[move.to] = if (move.promotion != 0) move.promotion or flag else p
        if (move.castling) {
            val r = rankOf(move.from)
            if (fileOf(move.to) == 6) {
                next[makeSquare(5, r)] = next[makeSquare(7, r)]
                next[makeSquare(7, r)] = 0
            } else {
                next[makeSquare(3, r)] = next[makeSquare(0, r)]
                next[makeSquare(0, r)] = 0
            }
        }
        var rights = castling
        when (typeOf(p)) {
            KING -> rights = rights and (if (us) 0xC else 0x3)
            ROOK -> rights = rights and rookRightMask(move.from).inv()
        }
        if (captured != 0 && typeOf(captured) == ROOK) {
            rights = rights and rookRightMask(captureSq).inv()
        }
        val ep = if (typeOf(p) == PAWN && kotlin.math.abs(rankOf(move.to) - rankOf(move.from)) == 2) {
            makeSquare(fileOf(move.from), (rankOf(move.from) + rankOf(move.to)) / 2)
        } else {
            -1
        }
        val half = if (typeOf(p) == PAWN || captured != 0) 0 else halfmove + 1
        val full = fullmove + if (us) 0 else 1
        return Board(next, !us, rights, ep, half, full)
    }

    fun isCheckmate(): Boolean = inCheck() && legalMoves().isEmpty()

    fun isStalemate(): Boolean = !inCheck() && legalMoves().isEmpty()

    fun isInsufficientMaterial(): Boolean {
        val minors = ArrayList<Int>(2)
        for (i in 0..63) {
            val p = squares[i]
            if (p == 0) continue
            when (typeOf(p)) {
                KING -> Unit
                BISHOP, KNIGHT -> minors.add(p)
                else -> return false
            }
        }
        return when (minors.size) {
            0, 1 -> true
            2 -> {
                val a = minors[0]
                val b = minors[1]
                val sameMinor = typeOf(a) == typeOf(b)
                val oppositeColors = isWhitePiece(a) != isWhitePiece(b)
                val bishopsOnSameColor = typeOf(a) == BISHOP &&
                    (fileOf(a) + rankOf(a)) % 2 == (fileOf(b) + rankOf(b)) % 2
                sameMinor && oppositeColors && (typeOf(a) == KNIGHT || bishopsOnSameColor)
            }
            else -> false
        }
    }

    fun isGameOver(): Boolean =
        isCheckmate() || isStalemate() || isInsufficientMaterial() || halfmove >= 100

    private fun sanSuffix(move: Move): String {
        val b = played(move)
        return when {
            b.isCheckmate() -> "#"
            b.inCheck() -> "+"
            else -> ""
        }
    }

    fun san(move: Move): String {
        if (move.castling) {
            val base = if (fileOf(move.to) == 6) "O-O" else "O-O-O"
            return base + sanSuffix(move)
        }
        val p = squares[move.from]
        val t = typeOf(p)
        val capture = squares[move.to] != 0 || move.enPassant
        val sb = StringBuilder()
        if (t == PAWN) {
            if (capture) sb.append(('a'.code + fileOf(move.from)).toChar()).append('x')
            sb.append(squareName(move.to))
            if (move.promotion != 0) sb.append('=').append(pieceChar(move.promotion, true))
        } else {
            sb.append(pieceChar(t, true).uppercaseChar())
            val others = legalMoves().filter { mv ->
                mv != move && mv.to == move.to && squares[mv.from] != 0 &&
                    typeOf(squares[mv.from]) == t && isWhitePiece(squares[mv.from]) == isWhitePiece(p)
            }
            if (others.isNotEmpty()) {
                val sameFile = others.any { fileOf(it.from) == fileOf(move.from) }
                val sameRank = others.any { rankOf(it.from) == rankOf(move.from) }
                when {
                    !sameFile -> sb.append(('a'.code + fileOf(move.from)).toChar())
                    !sameRank -> sb.append(rankOf(move.from) + 1)
                    else -> sb.append(squareName(move.from))
                }
            }
            if (capture) sb.append('x')
            sb.append(squareName(move.to))
        }
        return sb.toString() + sanSuffix(move)
    }

    private fun normalizeSan(s: String): String =
        s.trim().replace('0', 'O').trimEnd('+', '#').lowercase()

    fun parseMove(text: String): Move? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val lower = t.lowercase()
        val legal = legalMoves()
        for (mv in legal) if (mv.uci() == lower) return mv
        val wanted = normalizeSan(t)
        for (mv in legal) if (normalizeSan(san(mv)) == wanted) return mv
        return null
    }

    fun perft(depth: Int): Long {
        if (depth == 0) return 1
        var n = 0L
        for (mv in legalMoves()) n += played(mv).perft(depth - 1)
        return n
    }

    private val pieceRu = mapOf(
        PAWN to "Пешка", KNIGHT to "Конь", BISHOP to "Слон",
        ROOK to "Ладья", QUEEN to "Ферзь", KING to "Король",
    )

    fun describeMove(move: Move): String {
        if (move.castling) {
            val kind = if (fileOf(move.to) > fileOf(move.from)) "короткая" else "длинная"
            return "Рокировка $kind (${san(move)})"
        }
        val p = squares[move.from]
        val capture = squares[move.to] != 0 || move.enPassant
        var text = pieceRu.getValue(typeOf(p)) + " " + squareName(move.from) +
            (if (capture) "x" else "-") + squareName(move.to)
        if (move.promotion != 0) text += " = ${pieceRu.getValue(move.promotion)}"
        return "$text (${san(move)})"
    }
}
