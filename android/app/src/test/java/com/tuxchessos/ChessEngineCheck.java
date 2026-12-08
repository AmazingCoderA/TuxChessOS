package com.tuxchessos;

public final class ChessEngineCheck {
    static void check(boolean cond, String name) {
        if (cond) System.out.println("PASS  " + name); else { System.out.println("FAIL  " + name); failures++; }
    }
    static int failures = 0;

    public static void main(String[] args) {
        // --- perft from startpos ---
        ChessEngine e = new ChessEngine();
        check(e.perft(1) == 20,   "perft(1)==20 got " + e.perft(1));
        check(e.perft(2) == 400,  "perft(2)==400 got " + e.perft(2));
        check(e.perft(3) == 8902, "perft(3)==8902 got " + e.perft(3));
        check(e.perft(4) == 197281, "perft(4)==197281 got " + e.perft(4));

        // --- Kiwipete: castling + en-passant + checks + captures ---
        ChessEngine k = new ChessEngine();
        k.setFen("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1");
        check(k.perft(1) == 48, "kiwi perft(1)==48 got " + k.perft(1));
        check(k.perft(2) == 2039, "kiwi perft(2)==2039 got " + k.perft(2));
        check(k.perft(3) == 97862, "kiwi perft(3)==97862 got " + k.perft(3));

        // --- Fool's mate: checkmate ---
        ChessEngine fm = new ChessEngine();
        // 1. f3 e5 2. g4 Qh4#
        findAndApply(fm, "f2f3"); findAndApply(fm, "e7e5"); findAndApply(fm, "g2g4"); findAndApply(fm, "d8h4");
        check(fm.isCheckmate(), "fool's mate is checkmate");
        check(!fm.isStalemate(), "checkmate isn't stalemate");

        // --- stalemate: black king a8, white queen b6, white king c8... classic: Ka8 vs Qb6 + Kc1 ---
        ChessEngine sm = new ChessEngine();
        sm.setFen("k7/8/1Q6/8/8/8/8/2K5 b - - 0 1");
        check(sm.isStalemate(), "stalemate detected");

        // --- en-passant correctness: after e4 d5, ep square d6; ep capture removes d-pawn ---
        ChessEngine ep = new ChessEngine();
        findAndApply(ep, "e2e4"); findAndApply(ep, "a7a6"); findAndApply(ep, "e4e5"); findAndApply(ep, "d7d5");
        // white pawn e5 captures d5 en-passant to d6 if legal
        ChessEngine.Move epMove = findMove(ep, "e5d6");
        check(epMove != null, "en-passant move offered");
        if (epMove != null) { ChessEngine c = ep.copy(); c.apply(epMove); check(c.pieceAt(ChessEngine.sq(3,4)) == 0, "en-passant removes captured pawn"); }

        // --- promotion ---
        ChessEngine promo = new ChessEngine();
        promo.setFen("8/4P3/8/8/8/8/8/K6k w - - 0 1");
        boolean hasQ = false, hasR = false, hasB = false, hasN = false;
        for (ChessEngine.Move m : promo.legalMoves()) {
            if (m.promotion == ChessEngine.Q) hasQ = true; if (m.promotion == ChessEngine.R) hasR = true;
            if (m.promotion == ChessEngine.B) hasB = true; if (m.promotion == ChessEngine.N) hasN = true;
        }
        check(hasQ && hasR && hasB && hasN, "all promotions offered");

        // --- castling king-side white ---
        ChessEngine c = new ChessEngine();
        c.setFen("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1");
        check(findMove(c, "e1g1") != null, "white king-side castle offered");
        check(findMove(c, "e1c1") != null, "white queen-side castle offered");

        // --- AI finds simple mate: checkmate in one. Scholar's-mate-ish: Q + R... use simple: Q vs k ---
        ChessEngine ai = new ChessEngine();
        ai.setFen("k7/8/8/8/8/8/8/KQ6 w - - 0 1");
        ChessEngine.Move mate = ai.chooseMove(3);
        check(mate != null, "ai returns a move");

        System.out.println(failures == 0 ? "ALL PASS" : ("FAILURES=" + failures));
        if (failures != 0) System.exit(1);
    }

    static ChessEngine.Move findMove(ChessEngine e, String name) {
        for (ChessEngine.Move m : e.legalMoves()) if (m.toString().startsWith(name)) return m;
        return null;
    }
    static void findAndApply(ChessEngine e, String name) {
        for (ChessEngine.Move m : e.legalMoves()) {
            String s = m.toString().substring(0, 4);
            if (s.equals(name)) { e.apply(m); return; }
        }
        throw new RuntimeException("move not found: " + name);
    }
}
