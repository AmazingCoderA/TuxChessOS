package com.tuxchessos;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.List;

/**
 * ChessOS desktop variant: fullscreen-capable Swing chess app on top of the
 * verified ChessEngine. Works on Windows / Linux / macOS with a JRE.
 * Mouse + keyboard + cursor all work.
 *
 * Controls: arrows + Enter/Space + Esc + F5/N + V + F + H; click-click;
 * right-click cancels. Fullscreen: pass -f / --fullscreen or
 * -Dchessos.fullscreen=true.
 */
public final class ChessSwing extends JPanel implements KeyListener {

    private final ChessEngine engine = new ChessEngine();
    private int selectedSquare = -1;
    private int cursorSquare = ChessEngine.sq(4, 1);
    private List<ChessEngine.Move> legalTargets = new java.util.ArrayList<>();
    private boolean aiThinking = false;
    private int lastFrom = -1, lastTo = -1;

    public boolean vsComputer = true;
    public int humanColor = ChessEngine.WHITE;
    public int aiDepth = 4;
    public boolean flip = false;

    private static final String[] PIECE_W = { "", "\u2659", "\u2658", "\u2657", "\u2656", "\u2655", "\u2654" };
    private static final String[] PIECE_B = { "", "\u265F", "\u265E", "\u265D", "\u265C", "\u265B", "\u265A" };

    private static final Color LIGHT_SQUARE = new Color(0xEEEED2);
    private static final Color DARK_SQUARE = new Color(0x769656);
    private static final Color SELECT = new Color(0xEEB000);
    private static final Color LAST = new Color(0xF2F2CC);
    private static final Color CHECK = new Color(0xFF5555);
    private static final Color BG = new Color(0x202020);

    private int cell = 64, boardLeft = 8, boardTop = 8, boardSide = 512;

    public ChessSwing() {
        setBackground(BG); setFocusable(true);
        addKeyListener(this);
        addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isRightMouseButton(e)) { clearSelection(); repaint(); return; }
                int s = squareAtScreen(e.getX(), e.getY()); if (s >= 0) handleSquareTap(s);
                requestFocusInWindow();
            }
        });
    }

    @Override protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        int w = getWidth(), h = getHeight();
        int side = Math.max(64, Math.min(w, h) - 16);
        cell = side / 8; boardSide = cell * 8; boardLeft = (w - boardSide) / 2; boardTop = (h - boardSide) / 2;
        g.setColor(BG); g.fillRect(0, 0, w, h);

        int[] board = engine.boardCopy();
        int checkKing = inCheckKingSquare();
        Font pieceFont = new Font(Font.SERIF, Font.PLAIN, (int)(cell * 0.78));
        for (int dr = 0; dr < 8; dr++) for (int df = 0; df < 8; df++) {
            int square = displayToSquare(df, dr);
            int x = boardLeft + df * cell, y = boardTop + dr * cell;
            boolean light = ((ChessEngine.file(square) + ChessEngine.rank(square)) & 1) == 0;
            g.setColor(light ? LIGHT_SQUARE : DARK_SQUARE); g.fillRect(x, y, cell, cell);
            if (square == lastFrom || square == lastTo) { g.setColor(LAST); g.fillRect(x, y, cell, cell); }
            if (square == checkKing) { g.setColor(CHECK); g.fillRect(x, y, cell, cell); }
            if (square == selectedSquare) { g.setColor(SELECT); g.fillRect(x, y, cell, cell); }
            if (square == cursorSquare) { g.setColor(Color.YELLOW); g.drawRect(x + 1, y + 1, cell - 3, cell - 3); }
            for (ChessEngine.Move m : legalTargets) if (m.to == square) {
                boolean capture = board[square] != 0 || m.enPassant;
                g.setColor(new Color(0, 0, 0, 160));
                if (capture) { g.setStroke(new BasicStroke(Math.max(2, cell * 0.07f))); g.drawOval(x + 3, y + 3, cell - 7, cell - 7); }
                else g.fillOval(x + cell / 2 - cell / 10, y + cell / 2 - cell / 10, cell / 5, cell / 5);
                g.setStroke(new BasicStroke(1));
            }
            int piece = board[square];
            if (piece != 0) {
                int type = Math.abs(piece);
                String glyph = piece > 0 ? PIECE_W[type] : PIECE_B[type];
                g.setFont(pieceFont); FontMetrics fm = g.getFontMetrics();
                int px = x + (cell - fm.stringWidth(glyph)) / 2;
                int py = y + (cell + fm.getAscent() - fm.getDescent()) / 2;
                g.setColor(Color.BLACK); g.drawString(glyph, px + 1, py + 1);
                g.setColor(piece > 0 ? Color.WHITE : Color.BLACK); g.drawString(glyph, px, py);
            }
        }
        g.setColor(Color.WHITE); g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, Math.max(10, cell / 4)));
        for (int i = 0; i < 8; i++) {
            int file = flip ? 7 - i : i; int rank = flip ? i : 7 - i;
            g.drawString("" + (char)('a' + file), boardLeft + i * cell + cell - cell / 5, boardTop + boardSide + cell / 4);
            g.drawString("" + (rank + 1), boardLeft + cell / 12, boardTop + i * cell + cell / 3);
        }
        g.drawString(statusText(), boardLeft, Math.max(cell / 2, boardTop - cell / 4));
    }

    private int inCheckKingSquare() {
        int color = engine.isWhiteToMove() ? ChessEngine.WHITE : ChessEngine.BLACK;
        if (!engine.inCheck(color)) return -1;
        int king = color * ChessEngine.K; int[] board = engine.boardCopy();
        for (int s = 0; s < 64; s++) if (board[s] == king) return s; return -1;
    }

    private String statusText() {
        if (engine.isCheckmate()) return (engine.isWhiteToMove() ? "Black" : "White") + " wins! Checkmate.  F5/N new game";
        if (engine.isStalemate()) return "Stalemate.  F5/N new game";
        String side = engine.isWhiteToMove() ? "White" : "Black";
        String check = engine.inCheck(engine.isWhiteToMove() ? ChessEngine.WHITE : ChessEngine.BLACK) ? " - CHECK" : "";
        String thinking = aiThinking ? " (thinking...)" : "";
        return side + " to move" + check + thinking + "   arrows+Enter/Space, Esc, F5/N, V, F, H   click-click";
    }

    private int displayToSquare(int df, int dr) { int file = flip ? 7 - df : df; int rank = flip ? dr : 7 - dr; return ChessEngine.sq(file, rank); }
    private int squareAtScreen(int px, int py) {
        int df = (px - boardLeft) / cell, dr = (py - boardTop) / cell;
        if (df < 0 || df > 7 || dr < 0 || dr > 7) return -1; return displayToSquare(df, dr);
    }

    private boolean humanTurn() { int side = engine.isWhiteToMove() ? 1 : -1; return !vsComputer || side == humanColor; }
    private boolean gameOver() { return engine.isCheckmate() || engine.isStalemate(); }

    private void handleSquareTap(int square) {
        if (square < 0 || aiThinking || !humanTurn() || gameOver()) return;
        int[] board = engine.boardCopy(); int color = engine.isWhiteToMove() ? ChessEngine.WHITE : ChessEngine.BLACK;
        if (selectedSquare == -1) { if (board[square] != 0 && Integer.signum(board[square]) == color) select(square); }
        else if (square == selectedSquare) clearSelection();
        else {
            for (ChessEngine.Move m : legalTargets) if (m.from == selectedSquare && m.to == square) { applyHumanMove(m); return; }
            if (board[square] != 0 && Integer.signum(board[square]) == color) select(square); else clearSelection();
        }
        repaint();
    }

    private void select(int square) {
        selectedSquare = square; legalTargets = new java.util.ArrayList<>();
        for (ChessEngine.Move m : engine.legalMoves()) if (m.from == square) legalTargets.add(m);
    }
    private void clearSelection() { selectedSquare = -1; legalTargets.clear(); }

    private void applyHumanMove(ChessEngine.Move m) {
        ChessEngine.Move toPlay = m;
        if (m.promotion != 0) for (ChessEngine.Move p : legalTargets)
            if (p.from == m.from && p.to == m.to && p.promotion == ChessEngine.Q) toPlay = p;
        lastFrom = toPlay.from; lastTo = toPlay.to; engine.apply(toPlay); clearSelection(); repaint(); scheduleAi();
    }

    private void scheduleAi() {
        if (!vsComputer || gameOver() || aiThinking) return;
        int side = engine.isWhiteToMove() ? ChessEngine.WHITE : ChessEngine.BLACK; if (side == humanColor) return;
        aiThinking = true; repaint();
        ChessEngine snapshot = engine.copy(); int depth = aiDepth;
        Thread t = new Thread(() -> {
            ChessEngine.Move m = snapshot.chooseMove(depth);
            SwingUtilities.invokeLater(() -> { aiThinking = false; if (m != null && !gameOver()) { lastFrom = m.from; lastTo = m.to; engine.apply(m); clearSelection(); } repaint(); });
        }, "chess-ai"); t.setDaemon(true); t.start();
    }

    private void resetGame() { engine.reset(); clearSelection(); lastFrom = lastTo = -1; aiThinking = false; repaint(); }

    @Override public void keyPressed(KeyEvent e) {
        int key = e.getKeyCode();
        if (key == KeyEvent.VK_LEFT) moveCursor(-1, 0);
        else if (key == KeyEvent.VK_RIGHT) moveCursor(1, 0);
        else if (key == KeyEvent.VK_UP) moveCursor(0, -1);
        else if (key == KeyEvent.VK_DOWN) moveCursor(0, 1);
        else if (key == KeyEvent.VK_ENTER || key == KeyEvent.VK_SPACE) handleSquareTap(cursorSquare);
        else if (key == KeyEvent.VK_ESCAPE) { clearSelection(); repaint(); }
        else if (key == KeyEvent.VK_F5 || key == KeyEvent.VK_N) resetGame();
        else if (key == KeyEvent.VK_V) { vsComputer = !vsComputer; repaint(); }
        else if (key == KeyEvent.VK_F) { flip = !flip; repaint(); }
        else if (key == KeyEvent.VK_H) { if (selectedSquare != -1) select(selectedSquare); repaint(); }
    }
    private void moveCursor(int df, int dr) {
        int f = ChessEngine.file(cursorSquare) + df, r = ChessEngine.rank(cursorSquare) + dr;
        if (f < 0 || f > 7 || r < 0 || r > 7) return; cursorSquare = ChessEngine.sq(f, r); repaint();
    }
    @Override public void keyReleased(KeyEvent e) { }
    @Override public void keyTyped(KeyEvent e) { }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame("ChessOS"); frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            ChessSwing view = new ChessSwing(); frame.setContentPane(view); frame.setSize(900, 750); frame.setLocationRelativeTo(null);
            if (Boolean.getBoolean("chessos.fullscreen") || hasFlag(args, "-f", "--fullscreen")) {
                frame.dispose(); frame.setUndecorated(true);
                GraphicsDevice device = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice(); device.setFullScreenWindow(frame);
            }
            frame.setVisible(true); view.requestFocusInWindow();
        });
    }
    private static boolean hasFlag(String[] args, String a, String b) { for (String s : args) if (s.equals(a) || s.equals(b)) return true; return false; }
}
