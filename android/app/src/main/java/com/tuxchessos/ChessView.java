package com.tuxchessos;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;

/**
 * Fullscreen chess board view. Renders pieces (Unicode, no image assets for
 * small size), shows legal targets + selection + check + last move + status.
 * Touch + keyboard + mouse. Optional computer opponent (async alpha-beta).
 */
public final class ChessView extends View {

    // colors
    private static final int LIGHT_SQUARE = 0xFFEEEED2;
    private static final int DARK_SQUARE = 0xFF769656;
    private static final int SELECT_COLOR = 0xCCEEB000;
    private static final int TARGET_COLOR = 0x66000000;
    private static final int CHECK_COLOR = 0xCCFF0000;
    private static final int LAST_COLOR = 0x66F2F2CC;
    private static final int BG_COLOR = 0xFF202020;
    private static final int TEXT_COLOR = Color.WHITE;
    private static final int PIECE_WHITE = 0xFFFFFFFF;
    private static final int PIECE_BLACK = 0xFF000000;

    private static final String[] PIECE_GLYPH = { "", "\u2659", "\u2658", "\u2657", "\u2656", "\u2655", "\u2654" }; // white
    private static final String[] PIECE_GLYPH_BLACK = { "", "\u265F", "\u265E", "\u265D", "\u265C", "\u265B", "\u265A" };
    // exact ChessOS piece art (bundled, 64x64 BMP, rotation 0, large size)
    private static final String[] PIECE_NAME = { "", "pawn", "knight", "bishop", "rook", "queen", "king" };
    private final Bitmap[] whitePiece = new Bitmap[7];
    private final Bitmap[] blackPiece = new Bitmap[7];

    private final ChessEngine engine = new ChessEngine();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());

    // game options
    public boolean vsComputer = true;
    public int humanColor = ChessEngine.WHITE;   // human's color
    public int aiDepth = 3;
    public boolean flip = false;

    // view state
    private int selectedSquare = -1;
    private int cursorSquare = ChessEngine.sq(4, 1);   // e2
    private List<ChessEngine.Move> legalTargets = new java.util.ArrayList<>();
    private boolean aiThinking = false;
    private int lastFrom = -1, lastTo = -1;
    private String flash = "";

    private float boardLeft, boardTop, cell, boardSide;

    public ChessView(Context context) {
        super(context);
        paint.setStyle(Paint.Style.FILL);
        loadPieceArt(context);
    }

    private void loadPieceArt(Context context) {
        for (int t = 1; t <= 6; t++) {
            try { whitePiece[t] = BitmapFactory.decodeStream(context.getAssets().open("pieces/white_" + PIECE_NAME[t] + "_l_0.bmp")); } catch (Exception ignored) { }
            try { blackPiece[t] = BitmapFactory.decodeStream(context.getAssets().open("pieces/black_" + PIECE_NAME[t] + "_l_0.bmp")); } catch (Exception ignored) { }
        }
    }

    // ---------- layout ----------
    @Override protected void onMeasure(int wSpec, int hSpec) {
        int width = MeasureSpec.getSize(wSpec), height = MeasureSpec.getSize(hSpec);
        int side = Math.min(width, height);
        setMeasuredDimension(side, side);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        int margin = 8;
        boardSide = Math.min(w, h) - 2f * margin;
        cell = boardSide / 8f;
        boardLeft = (w - boardSide) / 2f;
        boardTop = (h - boardSide) / 2f;
    }

    // ---------- rendering ----------
    @Override protected void onDraw(Canvas canvas) {
        canvas.drawColor(BG_COLOR);
        int[] board = engine.boardCopy();
        int kingSq = inCheckKingSquare();
        for (int displayRank = 0; displayRank < 8; displayRank++) {
            for (int displayFile = 0; displayFile < 8; displayFile++) {
                int square = displayToSquare(displayFile, displayRank);
                float x = boardLeft + displayFile * cell;
                float y = boardTop + displayRank * cell;
                RectF rect = new RectF(x, y, x + cell, y + cell);
                boolean light = ((ChessEngine.file(square) + ChessEngine.rank(square)) & 1) == 0;
                paint.setColor(light ? LIGHT_SQUARE : DARK_SQUARE);
                canvas.drawRect(rect, paint);

                // last move
                if (square == lastFrom || square == lastTo) overlay(canvas, rect, LAST_COLOR);
                // check king
                if (square == kingSq) overlay(canvas, rect, CHECK_COLOR);
                // selection + cursor
                if (square == selectedSquare) overlay(canvas, rect, SELECT_COLOR);
                if (square == cursorSquare) {
                    paint.setColor(Color.YELLOW);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(Math.max(2f, cell * 0.04f));
                    canvas.drawRect(rect, paint); paint.setStyle(Paint.Style.FILL);
                }
                // legal targets
                for (ChessEngine.Move m : legalTargets) {
                    if (m.to != square) continue;
                    boolean capture = board[square] != 0 || m.enPassant;
                    paint.setColor(TARGET_COLOR);
                    if (capture) {
                        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(cell * 0.08f);
                        canvas.drawCircle(rect.centerX(), rect.centerY(), cell * 0.42f, paint);
                        paint.setStyle(Paint.Style.FILL);
                    } else canvas.drawCircle(rect.centerX(), rect.centerY(), cell * 0.15f, paint);
                }
                // piece: exact ChessOS bitmap when available, Unicode otherwise
                int piece = board[square];
                if (piece != 0) {
                    int type = Math.abs(piece);
                    Bitmap art = piece > 0 ? whitePiece[type] : blackPiece[type];
                    if (art != null) {
                        float pad = cell * 0.06f;
                        RectF dst = new RectF(x + pad, y + pad, x + cell - pad, y + cell - pad);
                        paint.setFilterBitmap(true);
                        canvas.drawBitmap(art, null, dst, paint);
                    } else {
                        String glyph = piece > 0 ? PIECE_GLYPH[type] : PIECE_GLYPH_BLACK[type];
                        paint.setTextSize(cell * 0.78f);
                        paint.setColor(piece > 0 ? PIECE_WHITE : PIECE_BLACK);
                        paint.setShadowLayer(3, 1, 1, piece > 0 ? Color.BLACK : Color.GRAY);
                        float px = rect.centerX() - paint.measureText(glyph) / 2f;
                        float py = rect.centerY() - (paint.descent() + paint.ascent()) / 2f;
                        canvas.drawText(glyph, px, py, paint); paint.clearShadowLayer();
                    }
                }
            }
        }
        // border + coordinates
        paint.setColor(Color.BLACK); paint.setTextSize(cell * 0.22f);
        for (int i = 0; i < 8; i++) {
            int file = flip ? 7 - i : i;
            int rank = flip ? i : 7 - i;
            paint.setColor(TEXT_COLOR);
            canvas.drawText("" + (char)('a' + file), boardLeft + i * cell + cell - cell * 0.18f,
                    boardTop + boardSide + cell * 0.2f - 2, paint);
            canvas.drawText("" + (rank + 1), boardLeft + cell * 0.06f, boardTop + i * cell + cell * 0.22f, paint);
        }
        // status
        paint.setColor(TEXT_COLOR); paint.setTextSize(cell * 0.30f);
        canvas.drawText(statusText(), boardLeft, Math.max(cell * 0.3f, boardTop - cell * 0.15f), paint);
        if (menuVisible) drawMenu(canvas);
    }

    // ---------- ChessOS-style start menu ----------
    private boolean menuVisible = true;
    private int menuFocus = 0;
    private final java.util.List<RectF> menuRects = new java.util.ArrayList<>();

    private String[] menuLabels() {
        return new String[] {
                "MODE: " + (vsComputer ? "VS COMPUTER" : "TWO PLAYERS"),
                "YOUR COLOR: " + (humanColor == ChessEngine.WHITE ? "WHITE" : "BLACK"),
                "DIFFICULTY: " + aiDepth,
                "FLIP BOARD: " + (flip ? "ON" : "OFF"),
                "START GAME"
        };
    }

    private void drawMenu(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        paint.setColor(0xE6101724); canvas.drawRect(0, 0, w, h, paint);
        String[] labels = menuLabels();
        int cardW = Math.min(w - 40, 640);
        int rowH = Math.max(46, Math.min(72, h / 11));
        int cardH = rowH * (labels.length + 2) + 30;
        float left = (w - cardW) / 2f, top = (h - cardH) / 2f;
        paint.setColor(0xFF1e293b); canvas.drawRoundRect(new RectF(left, top, left + cardW, top + cardH), 18, 18, paint);

        paint.setColor(0xFF38bdf8); paint.setTextSize(Math.min(52, cardW / 8f)); paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("CHESSOS", w / 2f, top + rowH * 1.2f, paint);
        paint.setTextAlign(Paint.Align.LEFT);

        menuRects.clear();
        float y = top + rowH * 1.7f;
        for (int i = 0; i < labels.length; i++) {
            RectF r = new RectF(left + 16, y, left + cardW - 16, y + rowH - 8);
            boolean sel = i == menuFocus;
            paint.setColor(sel ? 0xFF3b82f6 : 0xFF0f172a);
            canvas.drawRoundRect(r, 12, 12, paint);
            paint.setColor(sel ? Color.WHITE : 0xFFcbd5e1);
            paint.setTextSize(Math.min(30, rowH * 0.5f));
            canvas.drawText(labels[i], r.left + 18, r.centerY() + paint.getTextSize() * 0.35f, paint);
            menuRects.add(r);
            y += rowH;
        }
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private void menuActivate(int i) {
        switch (i) {
            case 0: vsComputer = !vsComputer; break;
            case 1: humanColor = -humanColor; break;
            case 2: aiDepth = aiDepth >= 5 ? 2 : aiDepth + 1; break;
            case 3: flip = !flip; break;
            case 4: menuVisible = false; engine.reset(); clearSelection(); lastFrom = lastTo = -1; aiThinking = false; flash = ""; break;
        }
        invalidate();
    }

    private boolean menuTap(float x, float y) {
        for (int i = 0; i < menuRects.size(); i++) if (menuRects.get(i).contains(x, y)) { menuFocus = i; menuActivate(i); return true; }
        return true;
    }

    private void overlay(Canvas canvas, RectF rect, int color) { paint.setColor(color); canvas.drawRect(rect, paint); }

    private int inCheckKingSquare() {
        int color = engine.isWhiteToMove() ? ChessEngine.WHITE : ChessEngine.BLACK;
        if (!engine.inCheck(color)) return -1;
        int king = color * ChessEngine.K;
        int[] board = engine.boardCopy();
        for (int s = 0; s < 64; s++) if (board[s] == king) return s;
        return -1;
    }

    private String statusText() {
        if (engine.isCheckmate()) return (engine.isWhiteToMove() ? "Black" : "White") + " wins! Checkmate. (F5 new game)";
        if (engine.isStalemate()) return "Stalemate. (F5 new game)";
        String side = engine.isWhiteToMove() ? "White" : "Black";
        String check = engine.inCheck(engine.isWhiteToMove() ? ChessEngine.WHITE : ChessEngine.BLACK) ? " - CHECK" : "";
        String thinking = aiThinking ? " (thinking...)" : "";
        if (!flash.isEmpty()) return flash + check + thinking;
        return side + " to move" + check + thinking + "   [touch/click/keys: arrows+Enter, Esc, F5, V, F, H]";
    }

    // ---------- coordinates ----------
    private int displayToSquare(int displayFile, int displayRank) {
        int file = flip ? 7 - displayFile : displayFile;
        int actualRank = flip ? displayRank : 7 - displayRank;
        return ChessEngine.sq(file, actualRank);
    }

    private int squareAtScreen(float px, float py) {
        int displayFile = (int)((px - boardLeft) / cell);
        int displayRank = (int)((py - boardTop) / cell);
        if (displayFile < 0 || displayFile > 7 || displayRank < 0 || displayRank > 7) return -1;
        return displayToSquare(displayFile, displayRank);
    }

    // ---------- game logic ----------
    private boolean humanTurn() {
        int sideToMove = engine.isWhiteToMove() ? ChessEngine.WHITE : ChessEngine.BLACK;
        return !vsComputer || sideToMove == humanColor;
    }

    private boolean gameOver() { return engine.isCheckmate() || engine.isStalemate(); }

    private void handleSquareTap(int square) {
        if (square < 0 || aiThinking || !humanTurn() || gameOver()) return;
        int[] board = engine.boardCopy();
        int color = engine.isWhiteToMove() ? ChessEngine.WHITE : ChessEngine.BLACK;
        if (selectedSquare == -1) {
            if (board[square] != 0 && Integer.signum(board[square]) == color) select(square);
        } else if (square == selectedSquare) {
            clearSelection();
        } else {
            // try to move
            for (ChessEngine.Move m : legalTargets) {
                if (m.from == selectedSquare && m.to == square) { applyHumanMove(m); return; }
            }
            // reselect own piece
            if (board[square] != 0 && Integer.signum(board[square]) == color) select(square); else clearSelection();
        }
        invalidate();
    }

    private void select(int square) {
        selectedSquare = square;
        legalTargets = new java.util.ArrayList<>();
        for (ChessEngine.Move m : engine.legalMoves()) if (m.from == square) legalTargets.add(m);
    }

    private void clearSelection() { selectedSquare = -1; legalTargets.clear(); }

    private void applyHumanMove(ChessEngine.Move m) {
        // handle promotion: simplest = always promote to queen if offered
        ChessEngine.Move toPlay = m;
        if (m.promotion != 0) {
            for (ChessEngine.Move p : legalTargets) if (p.from == m.from && p.to == m.to && p.promotion == ChessEngine.Q) toPlay = p;
        }
        lastFrom = toPlay.from; lastTo = toPlay.to;
        engine.apply(toPlay);
        clearSelection(); flash = "";
        invalidate();
        scheduleAi();
    }

    private void scheduleAi() {
        if (!vsComputer || gameOver() || aiThinking) return;
        int sideToMove = engine.isWhiteToMove() ? ChessEngine.WHITE : ChessEngine.BLACK;
        if (sideToMove == humanColor) return;
        aiThinking = true; invalidate();
        final ChessEngine snapshot = engine.copy();
        final int depth = aiDepth;
        new Thread(() -> {
            ChessEngine.Move m = snapshot.chooseMove(depth);
            handler.post(() -> {
                aiThinking = false;
                if (m != null && !gameOver()) {
                    lastFrom = m.from; lastTo = m.to; engine.apply(m); clearSelection(); flash = "";
                }
                invalidate();
            });
        }, "chess-ai").start();
    }

    private void resetGame() { engine.reset(); clearSelection(); lastFrom = lastTo = -1; aiThinking = false; flash = ""; invalidate(); }

    // ---------- keyboard ----------
    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (menuVisible) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_UP: menuFocus = (menuFocus + menuLabels().length - 1) % menuLabels().length; invalidate(); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: menuFocus = (menuFocus + 1) % menuLabels().length; invalidate(); return true;
                case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_SPACE:
                    menuActivate(menuFocus); return true;
                case KeyEvent.KEYCODE_V: vsComputer = !vsComputer; invalidate(); return true;
                case KeyEvent.KEYCODE_F: flip = !flip; invalidate(); return true;
            }
            return true;
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:  moveCursor(-1, 0); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: moveCursor(1, 0); return true;
            case KeyEvent.KEYCODE_DPAD_UP:    moveCursor(0, -1); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:  moveCursor(0, 1); return true;
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_SPACE:
                handleSquareTap(cursorSquare); return true;
            case KeyEvent.KEYCODE_ESCAPE:
            case KeyEvent.KEYCODE_BACK:
                clearSelection(); invalidate(); return true;
            case KeyEvent.KEYCODE_F5:
            case KeyEvent.KEYCODE_R:
                if (event.isCtrlPressed() || keyCode == KeyEvent.KEYCODE_F5) { resetGame(); return true; }
                break;
            case KeyEvent.KEYCODE_N:
                resetGame(); return true;
            case KeyEvent.KEYCODE_V:
                vsComputer = !vsComputer; flash = vsComputer ? "vs computer" : "two players"; invalidate(); return true;
            case KeyEvent.KEYCODE_F:
                flip = !flip; invalidate(); return true;
            case KeyEvent.KEYCODE_H:
                // hints already shown; recompute
                if (selectedSquare != -1) select(selectedSquare); invalidate(); return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void moveCursor(int df, int dr) {
        int f = ChessEngine.file(cursorSquare) + df;
        int r = ChessEngine.rank(cursorSquare) + dr;
        if (f < 0 || f > 7 || r < 0 || r > 7) return;
        cursorSquare = ChessEngine.sq(f, r); invalidate();
    }

    // ---------- touch / mouse ----------
    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_UP) {
            if (menuVisible) { menuTap(event.getX(), event.getY()); }
            else { handleSquareTap(squareAtScreen(event.getX(), event.getY())); }
        }
        else if (action == MotionEvent.ACTION_DOWN) { requestFocus(); }
        return true;
    }

    // generic mouse clicks also route through touch on Android; nothing extra needed
}
