package com.tuxchessos;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * ChessOS-style chess engine, ported cleanly to pure Java for Android.
 * Full legal move generation: king safety, check / checkmate / stalemate,
 * castling, en-passant, promotion. Includes an alpha-beta AI.
 *
 * No Android dependencies; tested on a plain JVM.
 */
public final class ChessEngine {

    public static final int P = 1, N = 2, B = 3, R = 4, Q = 5, K = 6;
    public static final int WHITE = 1, BLACK = -1;

    public static int sq(int file, int rank) { return rank * 8 + file; }
    public static int file(int square) { return square & 7; }
    public static int rank(int square) { return square >> 3; }

    public static final class Move {
        public int from, to;
        public int promotion;   // 0 none; else N B R Q value
        public boolean enPassant;
        public boolean castle;
        public boolean castleSide;  // true king-side, false queen-side

        public Move() {}
        public Move(int from, int to) { this.from = from; this.to = to; }
        public static Move promotion(int from, int to, int promotion) { Move m = new Move(from, to); m.promotion = promotion; return m; }
        public static Move enPassant(int from, int to) { Move m = new Move(from, to); m.enPassant = true; return m; }
        public static Move castle(int from, int to, boolean kingSide) { Move m = new Move(from, to); m.castle = true; m.castleSide = kingSide; return m; }

        @Override public String toString() {
            return squareName(from) + squareName(to) + (promotion == 0 ? "" : "pnbrqk".charAt(promotion));
        }
    }

    public static String squareName(int s) { return "" + (char)('a' + file(s)) + (char)('1' + rank(s)); }

    private int[] board = new int[64];
    private boolean whiteToMove = true;
    private boolean whiteKingSide, whiteQueenSide, blackKingSide, blackQueenSide;
    private int enPassantSquare = -1;
    private int halfmoveClock = 0;
    private int fullmoveNumber = 1;

    public ChessEngine() { reset(); }

    public void reset() {
        Arrays.fill(board, 0);
        int[] back = { R, N, B, Q, K, B, N, R };
        for (int f = 0; f < 8; f++) {
            board[sq(f, 0)] = back[f];
            board[sq(f, 1)] = P;
            board[sq(f, 6)] = -P;
            board[sq(f, 7)] = -back[f];
        }
        whiteToMove = true;
        whiteKingSide = whiteQueenSide = blackKingSide = blackQueenSide = true;
        enPassantSquare = -1; halfmoveClock = 0; fullmoveNumber = 1;
    }

    public boolean isWhiteToMove() { return whiteToMove; }
    public int pieceAt(int square) { return board[square]; }
    public int[] boardCopy() { return board.clone(); }

    // ---------- FEN ----------
    public void setFen(String fen) {
        Arrays.fill(board, 0);
        whiteKingSide = whiteQueenSide = blackKingSide = blackQueenSide = false;
        enPassantSquare = -1; halfmoveClock = 0; fullmoveNumber = 1;
        // FEN board rows: row 0 = rank 8, row 7 = rank 1. Build one row at a
        // time tracking file separately so '/' boundaries are unambiguous.
        String[] parts = fen.trim().split("\\s+");
        String[] rows = parts[0].split("/");
        for (int r = 0; r < 8 && r < rows.length; r++) {
            int square = sq(0, 7 - r);
            int file = 0;
            for (char c : rows[r].toCharArray()) {
                if (Character.isDigit(c)) { file += c - '0'; continue; }
                int piece;
                switch (Character.toUpperCase(c)) {
                    case 'P': piece = P; break; case 'N': piece = N; break; case 'B': piece = B; break;
                    case 'R': piece = R; break; case 'Q': piece = Q; break; case 'K': piece = K; break;
                    default: continue;
                }
                board[square + file] = Character.isLowerCase(c) ? -piece : piece;
                file++;
            }
        }
        whiteToMove = parts.length < 2 || parts[1].equals("w");
        if (parts.length >= 3 && !parts[2].equals("-")) {
            for (char c : parts[2].toCharArray()) {
                if (c == 'K') whiteKingSide = true; else if (c == 'Q') whiteQueenSide = true;
                else if (c == 'k') blackKingSide = true; else if (c == 'q') blackQueenSide = true;
            }
        }
        if (parts.length >= 4 && !parts[3].equals("-")) {
            int file = parts[3].charAt(0) - 'a';
            int rank = parts[3].charAt(1) - '1';
            enPassantSquare = sq(file, rank);
        }
        if (parts.length >= 5) halfmoveClock = Integer.parseInt(parts[4]);
        if (parts.length >= 6) fullmoveNumber = Integer.parseInt(parts[5]);
    }

    // ---------- attacks ----------
    private boolean isSquareAttacked(int square, int byColor) {
        int f = file(square), r = rank(square);
        // pawns: a pawn at (nf, pawnRank) attacks 'square' diagonally forward
        int pawnRank = r + (byColor == WHITE ? -1 : 1);   // rank where attacking pawn sits
        if (pawnRank >= 0 && pawnRank < 8) {
            if (f > 0 && board[sq(f - 1, pawnRank)] == byColor * P) return true;
            if (f < 7 && board[sq(f + 1, pawnRank)] == byColor * P) return true;
        }
        // knights
        int[][] knightDirs = { {1,2},{1,-2},{-1,2},{-1,-2},{2,1},{2,-1},{-2,1},{-2,-1} };
        for (int[] d : knightDirs) {
            int nf = f + d[0], nr = r + d[1];
            if (nf < 0 || nf > 7 || nr < 0 || nr > 7) continue;
            if (board[sq(nf, nr)] == byColor * N) return true;
        }
        // king
        for (int df = -1; df <= 1; df++) for (int dr = -1; dr <= 1; dr++) {
            if (df == 0 && dr == 0) continue;
            int nf = f + df, nr = r + dr;
            if (nf < 0 || nf > 7 || nr < 0 || nr > 7) continue;
            if (board[sq(nf, nr)] == byColor * K) return true;
        }
        // sliding pieces
        if (scanRay(f, r, 1, 0, byColor * R, byColor * Q)) return true;
        if (scanRay(f, r, -1, 0, byColor * R, byColor * Q)) return true;
        if (scanRay(f, r, 0, 1, byColor * R, byColor * Q)) return true;
        if (scanRay(f, r, 0, -1, byColor * R, byColor * Q)) return true;
        if (scanRay(f, r, 1, 1, byColor * B, byColor * Q)) return true;
        if (scanRay(f, r, 1, -1, byColor * B, byColor * Q)) return true;
        if (scanRay(f, r, -1, 1, byColor * B, byColor * Q)) return true;
        if (scanRay(f, r, -1, -1, byColor * B, byColor * Q)) return true;
        return false;
    }

    /** Walk one ray from (f,r) in direction (df,dr); true if slider1 or slider2 found before a blocker. */
    private boolean scanRay(int f, int r, int df, int dr, int slider1, int slider2) {
        int nf = f + df, nr = r + dr;
        while (nf >= 0 && nf < 8 && nr >= 0 && nr < 8) {
            int piece = board[sq(nf, nr)];
            if (piece != 0) return piece == slider1 || piece == slider2;
            nf += df; nr += dr;
        }
        return false;
    }

    private int kingSquare(int color) {
        int king = color * K;
        for (int s = 0; s < 64; s++) if (board[s] == king) return s;
        return -1;
    }

    public boolean inCheck(int color) {
        int king = kingSquare(color);
        return king >= 0 && isSquareAttacked(king, -color);
    }

    // ---------- move generation ----------
    public List<Move> legalMoves() {
        List<Move> result = new ArrayList<>();
        List<Move> pseudo = new ArrayList<>();
        int color = whiteToMove ? WHITE : BLACK;
        generatePseudo(color, pseudo);
        for (Move m : pseudo) {
            ChessEngine clone = copy();
            clone.apply(m);
            if (!clone.inCheck(color)) result.add(m);
        }
        return result;
    }

    private void addPromotions(List<Move> moves, int from, int to) {
        moves.add(Move.promotion(from, to, Q));
        moves.add(Move.promotion(from, to, R));
        moves.add(Move.promotion(from, to, B));
        moves.add(Move.promotion(from, to, N));
    }

    /** Sliding piece; dirs are (df,dr) pairs. */
    private void slide(List<Move> moves, int from, int color, int[][] dirs) {
        int f = file(from), r = rank(from);
        for (int[] d : dirs) {
            int nf = f + d[0], nr = r + d[1];
            while (nf >= 0 && nf < 8 && nr >= 0 && nr < 8) {
                int target = sq(nf, nr);
                int occupant = board[target];
                if (occupant == 0) { moves.add(new Move(from, target)); }
                else { if (Integer.signum(occupant) == -color) moves.add(new Move(from, target)); break; }
                nf += d[0]; nr += d[1];
            }
        }
    }

    private void generatePseudo(int color, List<Move> moves) {
        boolean white = color == WHITE;
        int[][] diagonals = { {1,1},{1,-1},{-1,1},{-1,-1} };
        int[][] orthogonal = { {1,0},{-1,0},{0,1},{0,-1} };
        int[][] allDirs = { {1,1},{1,-1},{-1,1},{-1,-1},{1,0},{-1,0},{0,1},{0,-1} };
        for (int s = 0; s < 64; s++) {
            int piece = board[s];
            if (piece == 0 || Integer.signum(piece) != color) continue;
            int type = Math.abs(piece);
            int f = file(s), r = rank(s);
            switch (type) {
                case P: {
                    int dir = white ? 8 : -8;          // forward one square delta
                    int forwardRank = r + (white ? 1 : -1);
                    int startRank = white ? 1 : 6;
                    int promoRank = white ? 7 : 0;
                    int one = s + dir;
                    if (forwardRank >= 0 && forwardRank < 8 && board[one] == 0) {
                        if (forwardRank == promoRank) addPromotions(moves, s, one); else moves.add(new Move(s, one));
                        int two = s + 2 * dir;
                        if (r == startRank && board[two] == 0) moves.add(new Move(s, two));
                    }
                    int destRank = forwardRank;
                    if (destRank >= 0 && destRank < 8) {
                        for (int df = -1; df <= 1; df += 2) {
                            int nf = f + df;
                            if (nf < 0 || nf > 7) continue;
                            int target = sq(nf, destRank);
                            int occupant = board[target];
                            if (occupant != 0 && Integer.signum(occupant) == -color) {
                                if (destRank == promoRank) addPromotions(moves, s, target); else moves.add(new Move(s, target));
                            }
                            if (target == enPassantSquare) moves.add(Move.enPassant(s, target));
                        }
                    }
                    break;
                }
                case N: {
                    int[][] knightDirs = { {1,2},{1,-2},{-1,2},{-1,-2},{2,1},{2,-1},{-2,1},{-2,-1} };
                    for (int[] d : knightDirs) {
                        int nf = f + d[0], nr = r + d[1];
                        if (nf < 0 || nf > 7 || nr < 0 || nr > 7) continue;
                        int target = sq(nf, nr);
                        int occupant = board[target];
                        if (occupant == 0 || Integer.signum(occupant) == -color) moves.add(new Move(s, target));
                    }
                    break;
                }
                case B: slide(moves, s, color, diagonals); break;
                case R: slide(moves, s, color, orthogonal); break;
                case Q: slide(moves, s, color, allDirs); break;
                case K: {
                    for (int df = -1; df <= 1; df++) for (int dr = -1; dr <= 1; dr++) {
                        if (df == 0 && dr == 0) continue;
                        int nf = f + df, nr = r + dr;
                        if (nf < 0 || nf > 7 || nr < 0 || nr > 7) continue;
                        int target = sq(nf, nr);
                        int occupant = board[target];
                        if (occupant == 0 || Integer.signum(occupant) == -color) moves.add(new Move(s, target));
                    }
                    if (white) {
                        if (whiteKingSide && s == sq(4, 0) && board[sq(5, 0)] == 0 && board[sq(6, 0)] == 0
                                && board[sq(7, 0)] == R && !isSquareAttacked(sq(4, 0), BLACK)
                                && !isSquareAttacked(sq(5, 0), BLACK) && !isSquareAttacked(sq(6, 0), BLACK))
                            moves.add(Move.castle(s, sq(6, 0), true));
                        if (whiteQueenSide && s == sq(4, 0) && board[sq(3, 0)] == 0 && board[sq(2, 0)] == 0
                                && board[sq(1, 0)] == 0 && board[sq(0, 0)] == R
                                && !isSquareAttacked(sq(4, 0), BLACK) && !isSquareAttacked(sq(3, 0), BLACK)
                                && !isSquareAttacked(sq(2, 0), BLACK))
                            moves.add(Move.castle(s, sq(2, 0), false));
                    } else {
                        if (blackKingSide && s == sq(4, 7) && board[sq(5, 7)] == 0 && board[sq(6, 7)] == 0
                                && board[sq(7, 7)] == -R && !isSquareAttacked(sq(4, 7), WHITE)
                                && !isSquareAttacked(sq(5, 7), WHITE) && !isSquareAttacked(sq(6, 7), WHITE))
                            moves.add(Move.castle(s, sq(6, 7), true));
                        if (blackQueenSide && s == sq(4, 7) && board[sq(3, 7)] == 0 && board[sq(2, 7)] == 0
                                && board[sq(1, 7)] == 0 && board[sq(0, 7)] == -R
                                && !isSquareAttacked(sq(4, 7), WHITE) && !isSquareAttacked(sq(3, 7), WHITE)
                                && !isSquareAttacked(sq(2, 7), WHITE))
                            moves.add(Move.castle(s, sq(2, 7), false));
                    }
                    break;
                }
            }
        }
    }

    // ---------- apply ----------
    public void apply(Move m) {
        int color = whiteToMove ? WHITE : BLACK;
        int piece = board[m.from];
        int type = Math.abs(piece);
        boolean capture = board[m.to] != 0;
        boolean pawnMove = type == P;

        enPassantSquare = -1;

        board[m.from] = 0;
        if (m.enPassant) { board[m.to + (color == WHITE ? -8 : 8)] = 0; capture = true; }

        int placed = piece;
        if (m.promotion != 0) placed = color * m.promotion;
        board[m.to] = placed;

        if (m.castle) {
            int rookFrom, rookTo;
            if (m.castleSide) { rookFrom = m.from + 3; rookTo = m.from + 1; }
            else { rookFrom = m.from - 4; rookTo = m.from - 1; }
            board[rookTo] = board[rookFrom]; board[rookFrom] = 0;
        }

        if (pawnMove && Math.abs(m.to - m.from) == 16) enPassantSquare = (m.to + m.from) / 2;

        if (type == K) { if (color == WHITE) { whiteKingSide = false; whiteQueenSide = false; }
                         else { blackKingSide = false; blackQueenSide = false; } }
        if (type == R) {
            if (color == WHITE) { if (m.from == sq(0,0)) whiteQueenSide = false; if (m.from == sq(7,0)) whiteKingSide = false; }
            else { if (m.from == sq(0,7)) blackQueenSide = false; if (m.from == sq(7,7)) blackKingSide = false; }
        }
        if (m.to == sq(0, 0)) whiteQueenSide = false;
        if (m.to == sq(7, 0)) whiteKingSide = false;
        if (m.to == sq(0, 7)) blackQueenSide = false;
        if (m.to == sq(7, 7)) blackKingSide = false;

        halfmoveClock = (capture || pawnMove) ? 0 : halfmoveClock + 1;
        if (color == BLACK) fullmoveNumber++;
        whiteToMove = !whiteToMove;
    }

    public ChessEngine copy() {
        ChessEngine c = new ChessEngine();
        c.board = board.clone(); c.whiteToMove = whiteToMove;
        c.whiteKingSide = whiteKingSide; c.whiteQueenSide = whiteQueenSide;
        c.blackKingSide = blackKingSide; c.blackQueenSide = blackQueenSide;
        c.enPassantSquare = enPassantSquare; c.halfmoveClock = halfmoveClock; c.fullmoveNumber = fullmoveNumber;
        return c;
    }

    public boolean isCheckmate() { return inCheck(whiteToMove ? WHITE : BLACK) && legalMoves().isEmpty(); }
    public boolean isStalemate() { return !inCheck(whiteToMove ? WHITE : BLACK) && legalMoves().isEmpty(); }

    // ---------- perft (testing) ----------
    public long perft(int depth) {
        if (depth == 0) return 1;
        long nodes = 0;
        for (Move m : legalMoves()) { ChessEngine clone = copy(); clone.apply(m); nodes += clone.perft(depth - 1); }
        return nodes;
    }

    // ---------- AI ----------
    private static final int[] PIECE_VALUE = { 0, 100, 320, 330, 500, 900, 20000 };
    private static final int MATE = 100000;
    private static final int INF = 1_000_000;

    private static final int[] PST_PAWN = {
        0,0,0,0,0,0,0,0, 5,10,10,-20,-20,10,10,5, 5,-5,-10,0,0,-10,-5,5, 0,0,0,20,20,0,0,0,
        5,5,10,25,25,10,5,5, 10,10,20,30,30,20,10,10, 50,50,50,50,50,50,50,50, 0,0,0,0,0,0,0,0 };
    private static final int[] PST_KNIGHT = {
        -50,-40,-30,-30,-30,-30,-40,-50, -40,-20,0,0,0,0,-20,-40, -30,0,10,15,15,10,0,-30,
        -30,5,15,20,20,15,5,-30, -30,0,15,20,20,15,0,-30, -30,5,10,15,15,10,5,-30,
        -40,-20,0,5,5,0,-20,-40, -50,-40,-30,-30,-30,-30,-40,-50 };
    private static final int[] PST_BISHOP = {
        -20,-10,-10,-10,-10,-10,-10,-20, -10,0,0,0,0,0,0,-10, -10,0,5,10,10,5,0,-10,
        -10,5,5,10,10,5,5,-10, -10,0,10,10,10,10,0,-10, -10,10,10,10,10,10,10,-10,
        -10,5,0,0,0,0,5,-10, -20,-10,-10,-10,-10,-10,-10,-20 };
    private static final int[] PST_ROOK = {
        0,0,0,0,0,0,0,0, 5,10,10,10,10,10,10,5, -5,0,0,0,0,0,0,-5, -5,0,0,0,0,0,0,-5,
        -5,0,0,0,0,0,0,-5, -5,0,0,0,0,0,0,-5, -5,0,0,0,0,0,0,-5, 0,0,0,5,5,0,0,0 };
    private static final int[] PST_QUEEN = {
        -20,-10,-10,-5,-5,-10,-10,-20, -10,0,0,0,0,0,0,-10, -10,0,5,5,5,5,0,-10,
        -5,0,5,5,5,5,0,-5, 0,0,5,5,5,5,0,-5, -10,5,5,5,5,5,0,-10, -10,0,5,0,0,0,0,-10,
        -20,-10,-10,-5,-5,-10,-10,-20 };
    private static final int[] PST_KING = {
        -30,-40,-40,-50,-50,-40,-40,-30, -30,-40,-40,-50,-50,-40,-40,-30, -30,-40,-40,-50,-50,-40,-40,-30,
        -30,-40,-40,-50,-50,-40,-40,-30, -20,-30,-30,-40,-40,-30,-30,-20, -10,-20,-20,-20,-20,-20,-20,-10,
        20,20,0,0,0,0,20,20, 20,30,10,0,0,10,30,20 };

    private static int[] pstFor(int type) {
        switch (type) {
            case P: return PST_PAWN; case N: return PST_KNIGHT; case B: return PST_BISHOP;
            case R: return PST_ROOK; case Q: return PST_QUEEN; case K: return PST_KING; default: return PST_PAWN;
        }
    }

    public int evaluate() {
        int score = 0;
        for (int s = 0; s < 64; s++) {
            int piece = board[s]; if (piece == 0) continue;
            int color = Integer.signum(piece); int type = Math.abs(piece);
            int[] pst = pstFor(type); int tableSquare = color == WHITE ? s : (s ^ 56);
            score += color * (PIECE_VALUE[type] + pst[tableSquare]);
        }
        return whiteToMove ? score : -score;
    }

    private int moveScore(Move m) {
        int victim = Math.abs(board[m.to]); int attacker = Math.abs(board[m.from]);
        int capture = victim == 0 ? (m.enPassant ? P : 0) : victim;
        int s = capture * 10 - attacker;
        if (m.promotion != 0) s += m.promotion * 10;
        if (m.castle) s += 5;
        return s;
    }

    public int search(int depth, int alpha, int beta) {
        if (depth == 0) return evaluate();
        List<Move> moves = legalMoves();
        if (moves.isEmpty()) return inCheck(whiteToMove ? WHITE : BLACK) ? -MATE : 0;
        moves.sort((a, b) -> Integer.compare(moveScore(b), moveScore(a)));
        int best = -INF;
        for (Move m : moves) {
            ChessEngine clone = copy(); clone.apply(m);
            int score = -clone.search(depth - 1, -beta, -alpha);
            if (score > best) best = score;
            if (score > alpha) alpha = score;
            if (alpha >= beta) break;
        }
        return best;
    }

    public Move chooseMove(int depth) {
        List<Move> moves = legalMoves(); if (moves.isEmpty()) return null;
        moves.sort((a, b) -> Integer.compare(moveScore(b), moveScore(a)));
        Move bestMove = moves.get(0); int best = -INF, alpha = -INF, beta = INF;
        for (Move m : moves) {
            ChessEngine clone = copy(); clone.apply(m);
            int score = -clone.search(depth - 1, -beta, -alpha);
            if (score > best) { best = score; bestMove = m; }
            if (score > alpha) alpha = score;
            if (alpha >= beta) break;
        }
        return bestMove;
    }
}
