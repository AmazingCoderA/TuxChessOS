package com.tuxchessos;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * ChessOS-look Android front-end: renders on an internal 1024x768 canvas with the
 * original 8x16 font, exact piece bitmaps, character portraits + LADDER, and the
 * ChessOS palette/positions. Verified ChessEngine underneath.
 */
public final class ChessView extends View {

    // ChessOS canvas
    private static final int CW = 1024, CH = 768, CHAR_W = 8, CHAR_H = 16;
    private static final int COLS = CW / CHAR_W, ROWS = CH / CHAR_H;

    // ChessOS colors (opaque ARGB)
    private static final int C_BLACK = 0xFF000000;
    private static final int C_WHITE = 0xFFFFFFFF;
    private static final int C_LIGHT_GRAY = 0xFFAAAAAA;
    private static final int C_DARK_GRAY = 0xFF555555;
    private static final int C_DIM_GRAY = 0xFF3A3A3A;
    private static final int C_YELLOW = 0xFFFFFF55;
    private static final int C_LIGHT_CYAN = 0xFF55FFFF;
    private static final int C_CYAN = 0xFF00AAAA;
    private static final int C_RED = 0xFFAA0000;
    private static final int C_BROWN = 0xFFAA5500;
    private static final int C_GRID = 0xFF4A4A4A;
    private static final int C_EDGE = 0xFF8A8A8A;
    private static final int C_FRAME = 0xFF5A5A5A;
    private static final int C_LIGHT_DOT = 0xFF333333;

    private final ChessEngine engine = new ChessEngine();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final ChessFont font;
    private final List<CharacterData> characters;
    private Bitmap back;                 // 1024x768 render target
    private Canvas backCanvas;

    // exact ChessOS piece art
    private final String[] PIECE_NAME = { "", "pawn", "knight", "bishop", "rook", "queen", "king" };
    private final Bitmap[] whitePiece = new Bitmap[7];
    private final Bitmap[] blackPiece = new Bitmap[7];

    // state
    private boolean menuVisible = true;
    private int menuFocus = 0;           // 0 MODE, 1 OPPONENT, 2 COLOR, 3 START
    private int opponent = 0;
    public boolean vsComputer = true;
    public int humanColor = ChessEngine.WHITE;
    public int aiDepth = 3;
    public boolean flip = false;

    private int selectedSquare = -1;
    private int cursorSquare = ChessEngine.sq(4, 1);
    private List<ChessEngine.Move> legalTargets = new ArrayList<>();
    private boolean aiThinking = false;
    private int lastFrom = -1, lastTo = -1;
    private float viewScale = 1f, viewOffX = 0, viewOffY = 0;
    private float px = -1, py = -1;      // canvas-space pointer for hover

    public ChessView(Context context) {
        super(context);
        font = new ChessFont(context);
        characters = CharacterData.load(context);
        if (characters.isEmpty()) { /* fallback: no portrait data */ }
        for (int t = 1; t <= 6; t++) {
            try { whitePiece[t] = BitmapFactory.decodeStream(context.getAssets().open("pieces/white_" + PIECE_NAME[t] + "_l_0.bmp")); } catch (Exception ignored) { }
            try { blackPiece[t] = BitmapFactory.decodeStream(context.getAssets().open("pieces/black_" + PIECE_NAME[t] + "_l_0.bmp")); } catch (Exception ignored) { }
        }
    }

    // ---------- layout / scale ----------
    private void ensureBack() {
        if (back == null) {
            back = Bitmap.createBitmap(CW, CH, Bitmap.Config.ARGB_8888);
            backCanvas = new Canvas(back);
        }
        float sx = getWidth() / (float) CW, sy = getHeight() / (float) CH;
        viewScale = Math.min(sx, sy);
        viewOffX = (getWidth() - CW * viewScale) / 2f;
        viewOffY = (getHeight() - CH * viewScale) / 2f;
    }

    @Override protected void onDraw(Canvas screen) {
        ensureBack();
        backCanvas.drawColor(C_BLACK);
        if (menuVisible) drawMenu(); else drawGame();
        screen.drawColor(Color.BLACK);
        Rect dst = new Rect((int) viewOffX, (int) viewOffY,
                (int) (viewOffX + CW * viewScale), (int) (viewOffY + CH * viewScale));
        paint.setFilterBitmap(true);
        screen.drawBitmap(back, null, dst, paint);
    }

    private void text(int col, int row, String s, int color) { font.draw(backCanvas, col * CHAR_W, row * CHAR_H, s, color, 1); }
    private void textPx(int x, int y, String s, int color) { font.draw(backCanvas, x, y, s, color, 1); }

    private void wrapped(int col, int row, int width, int maxRows, String s, int color) {
        int used = 0; int pos = 0;
        while (pos < s.length() && used < maxRows) {
            int len = Math.min(width, s.length() - pos);
            if (pos + len < s.length()) {
                int sp = s.lastIndexOf(' ', pos + len);
                if (sp > pos) len = sp - pos;
            }
            text(col, row + used, s.substring(pos, pos + len), color);
            pos += len;
            while (pos < s.length() && s.charAt(pos) == ' ') pos++;
            used++;
        }
    }

    // ---------- ChessOS menu ----------
    private void drawMenu() {
        int left = 6, valueCol = 30, firstRow = 10, spacing = 2, right = 76, ladderRow = 25, descRow = 38;
        String[] labels = { "MODE", "OPPONENT", "YOUR COLOR", "START" };
        if (!menuVisible) return;
        // options
        for (int i = 0; i < labels.length; i++) {
            int row = firstRow + i * spacing;
            boolean sel = i == menuFocus;
            text(left, row, labels[i], sel ? C_WHITE : C_LIGHT_GRAY);
            String value;
            switch (i) {
                case 0: value = vsComputer ? "VS COMPUTER" : "TWO PLAYERS"; break;
                case 1: value = vsComputer && !characters.isEmpty() ? characters.get(opponent % characters.size()).name : "-"; break;
                case 2: value = humanColor == ChessEngine.WHITE ? "WHITE" : "BLACK"; break;
                default: value = ""; break;
            }
            if (!value.isEmpty()) {
                if (i == 1 && !characters.isEmpty()) text(valueCol, row, "< " + value + " >", sel ? C_YELLOW : C_LIGHT_GRAY);
                else text(valueCol, row, "< " + value + " >", sel ? C_YELLOW : C_LIGHT_GRAY);
            }
            if (i == 3) text(valueCol, row, "[ START ]", sel ? C_YELLOW : C_LIGHT_GRAY);
        }

        // opponent portrait + info on right
        if (!characters.isEmpty()) {
            CharacterData ch = characters.get(opponent % characters.size());
            int portraitX = right * CHAR_W, portraitY = 8 * CHAR_H;
            if (ch.defaultFace != null) {
                paint.setFilterBitmap(false);
                backCanvas.drawBitmap(ch.defaultFace, null, new Rect(portraitX, portraitY, portraitX + 3 * 64, portraitY + 3 * 64), paint);
            }
            text(right + 26, 9, ch.name, C_WHITE);
            text(right + 26, 10, "ELO " + ch.elo + (ch.maxStrength ? "  MAX" : ""), ch.maxStrength ? C_YELLOW : C_LIGHT_GRAY);
            wrapped(right + 26, 11, 24, 3, ch.title, C_DARK_GRAY);
            text(right, 21, "\"", C_DARK_GRAY);
            wrapped(right + 1, 21, 49, 2, ch.firstLine("greet", ""), C_LIGHT_CYAN);
            text(right, 24, "LADDER", C_DARK_GRAY);

            int rows = 22;
            int first = Math.max(0, Math.min(opponent - rows / 2, Math.max(0, characters.size() - rows)));
            for (int i = 0; i < Math.min(rows, characters.size() - first); i++) {
                CharacterData c = characters.get(first + i);
                int rr = ladderRow + i;
                boolean sel = (first + i) == (opponent % characters.size());
                text(right + 2, rr, c.name, sel ? C_YELLOW : C_LIGHT_GRAY);
                text(right + 44, rr, Integer.toString(c.elo), sel ? C_YELLOW : C_DARK_GRAY);
            }
        }

        // description
        String[] desc = {
                "Play against a computer character or against a friend on the same computer.",
                "Who you play against.",
                "Your color. RANDOM is not available here.",
                "Start the game."
        };
        wrapped(left, descRow, 64, 3, desc[Math.min(menuFocus, desc.length - 1)], C_LIGHT_GRAY);
    }

    // ---------- board (ChessOS palette) ----------
    private void drawGame() {
        // board area similar to ChessOS: big, centered-left
        int bx = 4 * CHAR_W, by = 13 * CHAR_H, bw = 80 * CHAR_W, bh = 34 * CHAR_H;
        int cell = Math.min(bw, bh) / 8;
        int ox = bx + (bw - cell * 8) / 2, oy = by + (bh - cell * 8) / 2;
        int[] board = engine.boardCopy();
        int checkKing = inCheckKing();
        for (int dr = 0; dr < 8; dr++) for (int df = 0; df < 8; df++) {
            int square = displayToSquare(df, dr);
            int x = ox + df * cell, y = oy + dr * cell;
            boolean light = ((ChessEngine.file(square) + ChessEngine.rank(square)) & 1) == 0;
            paint.setColor(light ? C_LIGHT_DOT : C_BLACK);
            backCanvas.drawRect(x, y, x + cell, y + cell, paint);
            // grid
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1); paint.setColor(C_GRID);
            backCanvas.drawRect(x, y, x + cell, y + cell, paint); paint.setStyle(Paint.Style.FILL);
            if (square == selectedSquare) { paint.setColor(C_CYAN); backCanvas.drawRect(x, y, x + cell, y + cell, paint); }
            if (square == lastFrom || square == lastTo) { paint.setColor(C_BROWN); backCanvas.drawRect(x, y, x + cell, y + cell, paint); }
            if (square == checkKing) { paint.setColor(C_RED); backCanvas.drawRect(x, y, x + cell, y + cell, paint); }
            if (square == cursorSquare) { paint.setStyle(Paint.Style.STROKE); paint.setColor(C_WHITE); backCanvas.drawRect(x + 1, y + 1, x + cell - 1, y + cell - 1, paint); paint.setStyle(Paint.Style.FILL); }
            for (ChessEngine.Move m : legalTargets) if (m.to == square) {
                paint.setColor(C_LIGHT_CYAN);
                backCanvas.drawCircle(x + cell / 2f, y + cell / 2f, cell * 0.12f, paint);
            }
            int piece = board[square];
            if (piece != 0) {
                int type = Math.abs(piece);
                Bitmap art = piece > 0 ? whitePiece[type] : blackPiece[type];
                if (art != null) {
                    paint.setFilterBitmap(true);
                    backCanvas.drawBitmap(art, null, new RectF(x, y, x + cell, y + cell), paint);
                }
            }
        }
        // edge/frame
        paint.setColor(C_EDGE); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2);
        backCanvas.drawRect(ox, oy, ox + cell * 8, oy + cell * 8, paint); paint.setStyle(Paint.Style.FILL);

        // status line
        text(4, 2, statusText(), C_LIGHT_GRAY);
    }

    private int inCheckKing() {
        int color = engine.isWhiteToMove() ? ChessEngine.WHITE : ChessEngine.BLACK;
        if (!engine.inCheck(color)) return -1;
        int king = color * ChessEngine.K; int[] b = engine.boardCopy();
        for (int s = 0; s < 64; s++) if (b[s] == king) return s;
        return -1;
    }

    private String statusText() {
        if (engine.isCheckmate()) return (engine.isWhiteToMove() ? "Black" : "White") + " wins! Checkmate. F5/N new game";
        if (engine.isStalemate()) return "Stalemate. F5/N new game";
        String side = engine.isWhiteToMove() ? "White" : "Black";
        String check = engine.inCheck(engine.isWhiteToMove() ? ChessEngine.WHITE : ChessEngine.BLACK) ? " - CHECK" : "";
        return side + " to move" + check + (aiThinking ? " (thinking...)" : "") + "   arrows+Enter, Esc, F5, V, F, H";
    }

    // ---------- coordinates ----------
    private int displayToSquare(int df, int dr) {
        int file = flip ? 7 - df : df;
        int rank = flip ? dr : 7 - dr;
        return ChessEngine.sq(file, rank);
    }

    private int squareFromView(float x, float y) {
        int bx = 4 * CHAR_W, by = 13 * CHAR_H, bw = 80 * CHAR_W, bh = 34 * CHAR_H;
        int cell = Math.min(bw, bh) / 8;
        int ox = bx + (bw - cell * 8) / 2, oy = by + (bh - cell * 8) / 2;
        float cx = (x - viewOffX) / viewScale, cy = (y - viewOffY) / viewScale;
        int df = (int) ((cx - ox) / cell), dr = (int) ((cy - oy) / cell);
        if (df < 0 || df > 7 || dr < 0 || dr > 7) return -1;
        return displayToSquare(df, dr);
    }

    // ---------- game logic ----------
    private boolean humanTurn() { int side = engine.isWhiteToMove() ? 1 : -1; return !vsComputer || side == humanColor; }
    private boolean gameOver() { return engine.isCheckmate() || engine.isStalemate(); }

    private void handleSquareTap(int square) {
        if (square < 0 || aiThinking || !humanTurn() || gameOver()) return;
        int[] b = engine.boardCopy(); int color = engine.isWhiteToMove() ? ChessEngine.WHITE : ChessEngine.BLACK;
        if (selectedSquare == -1) { if (b[square] != 0 && Integer.signum(b[square]) == color) select(square); }
        else if (square == selectedSquare) clearSelection();
        else {
            for (ChessEngine.Move m : legalTargets) if (m.from == selectedSquare && m.to == square) { applyHumanMove(m); return; }
            if (b[square] != 0 && Integer.signum(b[square]) == color) select(square); else clearSelection();
        }
        invalidate();
    }

    private void select(int s) {
        selectedSquare = s; legalTargets = new ArrayList<>();
        for (ChessEngine.Move m : engine.legalMoves()) if (m.from == s) legalTargets.add(m);
    }
    private void clearSelection() { selectedSquare = -1; legalTargets.clear(); }

    private void applyHumanMove(ChessEngine.Move m) {
        ChessEngine.Move play = m;
        if (m.promotion != 0) for (ChessEngine.Move p : legalTargets)
            if (p.from == m.from && p.to == m.to && p.promotion == ChessEngine.Q) play = p;
        lastFrom = play.from; lastTo = play.to; engine.apply(play); clearSelection(); invalidate(); scheduleAi();
    }

    private void scheduleAi() {
        if (!vsComputer || gameOver() || aiThinking) return;
        int side = engine.isWhiteToMove() ? ChessEngine.WHITE : ChessEngine.BLACK;
        if (side == humanColor) return;
        aiThinking = true; invalidate();
        final ChessEngine snap = engine.copy(); final int depth = aiDepth;
        new Thread(() -> {
            ChessEngine.Move m = snap.chooseMove(depth);
            handler.post(() -> { aiThinking = false; if (m != null && !gameOver()) { lastFrom = m.from; lastTo = m.to; engine.apply(m); clearSelection(); } invalidate(); });
        }, "chess-ai").start();
    }

    private void resetGame() { engine.reset(); clearSelection(); lastFrom = lastTo = -1; aiThinking = false; invalidate(); }

    private void menuActivate() {
        switch (menuFocus) {
            case 0: vsComputer = !vsComputer; break;
            case 1: if (!characters.isEmpty()) opponent = (opponent + 1) % characters.size(); break;
            case 2: humanColor = -humanColor; break;
            case 3: menuVisible = false; engine.reset(); clearSelection(); lastFrom = lastTo = -1; aiThinking = false; break;
        }
        invalidate();
    }

    // ---------- input ----------
    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (menuVisible) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) { menuFocus = (menuFocus + 1) % 4; invalidate(); return true; }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) { menuFocus = (menuFocus + 3) % 4; invalidate(); return true; }
            if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_SPACE || keyCode == KeyEvent.KEYCODE_DPAD_CENTER) { menuActivate(); return true; }
            if (keyCode == KeyEvent.KEYCODE_ESCAPE) { return true; }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { moveCursor(-1, 0); return true; }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) { moveCursor(1, 0); return true; }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) { moveCursor(0, -1); return true; }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) { moveCursor(0, 1); return true; }
        if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_SPACE || keyCode == KeyEvent.KEYCODE_DPAD_CENTER) { handleSquareTap(cursorSquare); return true; }
        if (keyCode == KeyEvent.KEYCODE_ESCAPE) { clearSelection(); invalidate(); return true; }
        if (keyCode == KeyEvent.KEYCODE_F5 || keyCode == KeyEvent.KEYCODE_N) { resetGame(); return true; }
        if (keyCode == KeyEvent.KEYCODE_V) { vsComputer = !vsComputer; invalidate(); return true; }
        if (keyCode == KeyEvent.KEYCODE_F) { flip = !flip; invalidate(); return true; }
        if (keyCode == KeyEvent.KEYCODE_H) { if (selectedSquare != -1) select(selectedSquare); invalidate(); return true; }
        if (keyCode == KeyEvent.KEYCODE_BACK) { menuVisible = true; invalidate(); return true; }
        return super.onKeyDown(keyCode, event);
    }

    private void moveCursor(int df, int dr) {
        int f = ChessEngine.file(cursorSquare) + df, r = ChessEngine.rank(cursorSquare) + dr;
        if (f < 0 || f > 7 || r < 0 || r > 7) return;
        cursorSquare = ChessEngine.sq(f, r); invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) requestFocus();
        if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            float x = e.getX(), y = e.getY();
            if (menuVisible) menuTap(x, y);
            else handleSquareTap(squareFromView(x, y));
        }
        return true;
    }

    private void menuTap(float x, float y) {
        float cx = (x - viewOffX) / viewScale, cy = (y - viewOffY) / viewScale;
        // left option rows
        for (int i = 0; i < 4; i++) {
            int rowY = (10 + i * 2) * CHAR_H;
            if (cy >= rowY - CHAR_H && cy < rowY + 2 * CHAR_H) { menuFocus = i; menuActivate(); return; }
        }
        // ladder rows (right column)
        if (!characters.isEmpty()) {
            int first = Math.max(0, Math.min(opponent - 11, Math.max(0, characters.size() - 22)));
            for (int i = 0; i < Math.min(22, characters.size() - first); i++) {
                int rowY = (25 + i) * CHAR_H;
                if (cy >= rowY - CHAR_H && cy < rowY + 2 * CHAR_H && cx >= 76 * CHAR_W) {
                    opponent = first + i; menuFocus = 1; invalidate(); return;
                }
            }
        }
    }
}
