package com.tuxchessos;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Shader;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * ChessOS-look Android app.
 * Menu: original 8x16 font + 1024x768 ChessOS layout, portraits + LADDER.
 * Game: large centered board (fills screen), pinch-zoom + drag, tap/keys, AI.
 * Sound is available and OFF by default (toggle in menu).
 */
public final class ChessView extends View implements ScaleGestureDetector.OnScaleGestureListener {

    private static final int CW = 1024, CH = 768, CHAR_W = 8, CHAR_H = 16;
    private static final int COLS = CW / CHAR_W;

    // ChessOS palette (opaque)
    private static final int C_BLACK = 0xFF000000, C_WHITE = 0xFFFFFFFF;
    private static final int C_LIGHT_GRAY = 0xFFAAAAAA, C_DARK_GRAY = 0xFF555555;
    private static final int C_DIM_GRAY = 0xFF3A3A3A, C_YELLOW = 0xFFFFFF55;
    private static final int C_LIGHT_CYAN = 0xFF55FFFF, C_CYAN = 0xFF00AAAA;
    private static final int C_RED = 0xFFAA0000, C_BROWN = 0xFFAA5500;
    private static final int C_GRID = 0xFF4A4A4A, C_EDGE = 0xFF8A8A8A, C_FRAME = 0xFF5A5A5A;

    private final ChessEngine engine = new ChessEngine();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private BitmapShader lightSquareShader;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ChessFont font;
    private final List<CharacterData> characters;
    private Bitmap back;
    private Canvas backCanvas;

    private final String[] PIECE_NAME = { "", "pawn", "knight", "bishop", "rook", "queen", "king" };
    private final Bitmap[] whitePiece = new Bitmap[7];
    private final Bitmap[] blackPiece = new Bitmap[7];

    // menu state
    private boolean menuVisible = true;
    private int menuFocus = 0;               // 0 MODE, 1 OPPONENT, 2 COLOR, 3 SOUND, 4 START
    private int opponent = 0;
    public boolean vsComputer = true;
    public int humanColor = ChessEngine.WHITE;
    public int aiDepth = 3;
    public boolean flip = false;
    public boolean soundOn = false;          // OFF by default (as requested)
    private ToneGenerator tones;

    // game state
    private int selectedSquare = -1;
    private int cursorSquare = ChessEngine.sq(4, 1);
    private List<ChessEngine.Move> legalTargets = new ArrayList<>();
    private boolean aiThinking = false;
    private int lastFrom = -1, lastTo = -1;

    // view transform for board (pinch + pan)
    private float zoom = 1f, panX = 0f, panY = 0f;
    private float baseSide, baseLeft, baseTop;
    private final ScaleGestureDetector scaleDetector;
    private float downX, downY, lastX, lastY;
    private boolean dragging, multiTouch;
    private float pointerViewX = -1, pointerViewY = -1;

    public ChessView(Context context) {
        super(context);
        font = new ChessFont(context);
        characters = CharacterData.load(context);
        for (int t = 1; t <= 6; t++) {
            try { whitePiece[t] = BitmapFactory.decodeStream(context.getAssets().open("pieces/white_" + PIECE_NAME[t] + "_l_0.png")); } catch (Exception ignored) { }
            try { blackPiece[t] = BitmapFactory.decodeStream(context.getAssets().open("pieces/black_" + PIECE_NAME[t] + "_l_0.png")); } catch (Exception ignored) { }
        }
        scaleDetector = new ScaleGestureDetector(context, this);
        // exact ChessOS light-square dot pattern (periodic 4x4, dots 0x333333)
        Bitmap tile = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
        for (int ty = 0; ty < 4; ty++) for (int tx = 0; tx < 4; tx++) {
            boolean dot = (tx % 2 == 0) && (ty % 2 == 0) && (((tx / 2) + (ty / 2)) % 2 == 1);
            tile.setPixel(tx, ty, dot ? 0xFF333333 : 0xFF000000);
        }
        lightSquareShader = new BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        try { tones = new ToneGenerator(AudioManager.STREAM_MUSIC, 55); } catch (Exception ignored) { }
    }

    // ---------- menu ----------
    private void ensureBack() {
        if (back == null) { back = Bitmap.createBitmap(CW, CH, Bitmap.Config.ARGB_8888); backCanvas = new Canvas(back); }
    }

    @Override protected void onDraw(Canvas screen) {
        if (menuVisible) {
            ensureBack();
            backCanvas.drawColor(C_BLACK);
            drawMenu();
            float sx = getWidth() / (float) CW, sy = getHeight() / (float) CH, s = Math.min(sx, sy);
            float ox = (getWidth() - CW * s) / 2f, oy = (getHeight() - CH * s) / 2f;
            screen.drawColor(Color.BLACK);
            paint.setFilterBitmap(true);
            screen.drawBitmap(back, null, new Rect((int) ox, (int) oy, (int) (ox + CW * s), (int) (oy + CH * s)), paint);
        } else {
            drawGame(screen);
            if (vsComputer && !gameOver() && !aiThinking && !humanTurn()) scheduleAi(); // safety: bot always replies
        }
    }

    private void text(int col, int row, String s, int color) { font.draw(backCanvas, col * CHAR_W, row * CHAR_H, s, color, 1); }
    private void wrapped(int col, int row, int width, int maxRows, String s, int color) {
        int used = 0, pos = 0;
        while (pos < s.length() && used < maxRows) {
            int len = Math.min(width, s.length() - pos);
            if (pos + len < s.length()) { int sp = s.lastIndexOf(' ', pos + len); if (sp > pos) len = sp - pos; }
            backCanvasFont(col, row + used, s.substring(pos, pos + len), color);
            pos += len; while (pos < s.length() && s.charAt(pos) == ' ') pos++; used++;
        }
    }
    private void backCanvasFont(int col, int row, String s, int color) { font.draw(backCanvas, col * CHAR_W, row * CHAR_H, s, color, 1); }

    private String[] menuLabels = { "MODE", "OPPONENT", "YOUR COLOR", "SOUND", "START" };

    private void drawMenu() {
        int left = 6, valueCol = 30, firstRow = 10, spacing = 2, right = 76, ladderRow = 25, descRow = 38;
        for (int i = 0; i < menuLabels.length; i++) {
            int row = firstRow + i * spacing;
            boolean sel = i == menuFocus;
            backCanvasFont(left, row, menuLabels[i], sel ? C_WHITE : C_LIGHT_GRAY);
            String value = "";
            switch (i) {
                case 0: value = vsComputer ? "VS COMPUTER" : "TWO PLAYERS"; break;
                case 1: value = characters.isEmpty() ? "-" : characters.get(opponent % characters.size()).name; break;
                case 2: value = humanColor == ChessEngine.WHITE ? "WHITE" : "BLACK"; break;
                case 3: value = soundOn ? "ON" : "OFF"; break;
                case 4: value = "[ START GAME ]"; break;
            }
            if (i == 4) backCanvasFont(valueCol, row, value, sel ? C_YELLOW : C_LIGHT_GRAY);
            else backCanvasFont(valueCol, row, "< " + value + " >", sel ? C_YELLOW : C_LIGHT_GRAY);
        }
        if (!characters.isEmpty()) {
            CharacterData ch = characters.get(opponent % characters.size());
            int portraitX = right * CHAR_W, portraitY = 8 * CHAR_H;
            if (ch.defaultFace != null) backCanvas.drawBitmap(ch.defaultFace, null, new Rect(portraitX, portraitY, portraitX + 192, portraitY + 192), paint);
            backCanvasFont(right + 26, 9, ch.name, C_WHITE);
            backCanvasFont(right + 26, 10, "ELO " + ch.elo + (ch.maxStrength ? "  MAX" : ""), ch.maxStrength ? C_YELLOW : C_LIGHT_GRAY);
            wrapped(right + 26, 11, 24, 3, ch.title, C_DARK_GRAY);
            backCanvasFont(right, 21, "\"", C_DARK_GRAY);
            wrapped(right + 1, 21, 49, 2, ch.firstLine("greet", ""), C_LIGHT_CYAN);
            backCanvasFont(right, 24, "LADDER", C_DARK_GRAY);
            int rows = 22;
            int first = Math.max(0, Math.min(opponent - rows / 2, Math.max(0, characters.size() - rows)));
            for (int i = 0; i < Math.min(rows, characters.size() - first); i++) {
                CharacterData c = characters.get(first + i);
                boolean sel = (first + i) == (opponent % characters.size());
                int rr = ladderRow + i;
                backCanvasFont(right + 2, rr, c.name, sel ? C_YELLOW : C_LIGHT_GRAY);
                backCanvasFont(right + 44, rr, Integer.toString(c.elo), sel ? C_YELLOW : C_DARK_GRAY);
            }
        }
        String[] desc = {
                "Play against a computer character or a friend on this device.",
                "Who you play against.",
                "Your color.",
                "Sound effects (off by default).",
                "Start the game."
        };
        wrapped(left, descRow, 64, 3, desc[Math.min(menuFocus, desc.length - 1)], C_LIGHT_GRAY);
    }

    // ---------- game render (big centered board, zoom+pan) ----------
    private void computeBoardBase() {
        float w = getWidth(), h = getHeight();
        baseSide = Math.min(w, h) * 0.94f;     // fill the screen
        baseLeft = (w - baseSide) / 2f;
        baseTop = (h - baseSide) / 2f;
    }

    private float boardLeft() { return baseLeft - (baseSide * (zoom - 1)) / 2f + panX; }
    private float boardTop() { return baseTop - (baseSide * (zoom - 1)) / 2f + panY; }
    private float cell() { return baseSide * zoom / 8f; }

    private void drawGame(Canvas c) {
        computeBoardBase();
        c.drawColor(C_BLACK);
        int[] board = engine.boardCopy();
        int checkKing = inCheckKing();
        float ox = boardLeft(), oy = boardTop(), cs = cell();
        for (int dr = 0; dr < 8; dr++) for (int df = 0; df < 8; df++) {
            int square = displayToSquare(df, dr);
            float x = ox + df * cs, y = oy + dr * cs;
            boolean light = ((ChessEngine.file(square) + ChessEngine.rank(square)) & 1) == 0;
            if (light) {
                // ChessOS light squares: black with periodic 0x333333 dots
                paint.setShader(lightSquareShader);
                c.drawRect(x, y, x + cs, y + cs, paint);
                paint.setShader(null);
            } else {
                paint.setColor(C_BLACK);
                c.drawRect(x, y, x + cs, y + cs, paint);
            }
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1); paint.setColor(C_GRID);
            c.drawRect(x, y, x + cs, y + cs, paint); paint.setStyle(Paint.Style.FILL);
            if (square == selectedSquare) { paint.setColor(C_CYAN); c.drawRect(x, y, x + cs, y + cs, paint); }
            if (square == lastFrom || square == lastTo) { paint.setColor(C_BROWN); c.drawRect(x, y, x + cs, y + cs, paint); }
            if (square == checkKing) { paint.setColor(C_RED); c.drawRect(x, y, x + cs, y + cs, paint); }
            if (square == cursorSquare) { paint.setStyle(Paint.Style.STROKE); paint.setColor(C_WHITE); c.drawRect(x + 1, y + 1, x + cs - 1, y + cs - 1, paint); paint.setStyle(Paint.Style.FILL); }
            for (ChessEngine.Move m : legalTargets) if (m.to == square) { paint.setColor(C_LIGHT_CYAN); c.drawCircle(x + cs / 2f, y + cs / 2f, cs * 0.12f, paint); }
        }
        // second pass: pieces (they can overflow a cell, like in ChessOS)
        for (int dr = 0; dr < 8; dr++) for (int df = 0; df < 8; df++) {
            int square = displayToSquare(df, dr);
            int piece = board[square];
            if (piece == 0) continue;
            int type = Math.abs(piece);
            Bitmap art = piece > 0 ? whitePiece[type] : blackPiece[type];
            if (art == null) continue;
            float x = ox + df * cs, y = oy + dr * cs;
            float ps = cs * 1.9f;
            float pxl = x + cs / 2f - ps / 2f;
            float pyt = y + cs - ps * 0.97f;
            paint.setFilterBitmap(true);
            c.drawBitmap(art, null, new RectF(pxl, pyt, pxl + ps, pyt + ps), paint);
        }
        paint.setColor(C_EDGE); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2);
        c.drawRect(ox, oy, ox + cs * 8, oy + cs * 8, paint); paint.setStyle(Paint.Style.FILL);

        // top status: scaled to fit the screen width (never overflow)
        String st = statusText();
        int fitSize = Math.max(1, (getWidth() - 16) / Math.max(1, 8 * st.length()));
        int size = Math.min(3, fitSize);
        font.draw(c, 8, 6, st, C_LIGHT_GRAY, size);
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
        return side + " to move" + check + (aiThinking ? " (thinking...)" : "") + "  pinch=zoom drag=pan";
    }

    // ---------- coordinates ----------
    private int displayToSquare(int df, int dr) {
        int file = flip ? 7 - df : df;
        int rank = flip ? dr : 7 - dr;
        return ChessEngine.sq(file, rank);
    }

    private int squareFromView(float x, float y) {
        float cs = cell(), ox = boardLeft(), oy = boardTop();
        int df = (int) ((x - ox) / cs), dr = (int) ((y - oy) / cs);
        if (df < 0 || df > 7 || dr < 0 || dr > 7) return -1;
        return displayToSquare(df, dr);
    }

    // ---------- game logic ----------
    private boolean humanTurn() { int side = engine.isWhiteToMove() ? 1 : -1; return !vsComputer || side == humanColor; }
    private boolean gameOver() { return engine.isCheckmate() || engine.isStalemate(); }

    private void beep(int ms) { if (soundOn && tones != null) try { tones.startTone(ToneGenerator.TONE_PROP_BEEP, ms); } catch (Exception ignored) { } }

    private void handleSquareTap(int square) {
        if (square < 0 || aiThinking || !humanTurn() || gameOver()) return;
        int[] b = engine.boardCopy(); int color = engine.isWhiteToMove() ? ChessEngine.WHITE : ChessEngine.BLACK;
        if (selectedSquare == -1) { if (b[square] != 0 && Integer.signum(b[square]) == color) { select(square); beep(30); } }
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
        if (m.promotion != 0) for (ChessEngine.Move p : legalTargets) if (p.from == m.from && p.to == m.to && p.promotion == ChessEngine.Q) play = p;
        lastFrom = play.from; lastTo = play.to; engine.apply(play); clearSelection(); beep(40); invalidate(); scheduleAi();
    }

    private void scheduleAi() {
        if (!vsComputer || gameOver() || aiThinking) return;
        int side = engine.isWhiteToMove() ? ChessEngine.WHITE : ChessEngine.BLACK;
        if (side == humanColor) return;
        aiThinking = true; invalidate();
        final ChessEngine snap = engine.copy(); final int depth = aiDepth;
        new Thread(() -> {
            ChessEngine.Move m = null;
            try { m = snap.chooseMove(depth); } catch (Exception ignored) { }
            final ChessEngine.Move mv = m;
            handler.post(() -> {
                aiThinking = false;
                if (mv != null && !gameOver()) { lastFrom = mv.from; lastTo = mv.to; engine.apply(mv); clearSelection(); beep(40); }
                invalidate();
            });
        }, "chess-ai").start();
    }

    private void resetGame() { engine.reset(); clearSelection(); lastFrom = lastTo = -1; aiThinking = false; invalidate(); }

    private void menuActivate() {
        switch (menuFocus) {
            case 0: vsComputer = !vsComputer; break;
            case 1: if (!characters.isEmpty()) opponent = (opponent + 1) % characters.size(); break;
            case 2: humanColor = -humanColor; break;
            case 3: soundOn = !soundOn; beep(40); break;
            case 4: startGame(); break;
        }
        invalidate();
    }

    private void startGame() {
        menuVisible = false;
        engine.reset(); clearSelection(); lastFrom = lastTo = -1; aiThinking = false;
        zoom = 1f; panX = 0f; panY = 0f;
        invalidate();
        // if computer plays white, it must move first
        if (vsComputer && humanColor == ChessEngine.BLACK) scheduleAi();
    }

    // ---------- input ----------
    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (menuVisible) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) { menuFocus = (menuFocus + 1) % menuLabels.length; invalidate(); return true; }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) { menuFocus = (menuFocus + menuLabels.length - 1) % menuLabels.length; invalidate(); return true; }
            if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_SPACE || keyCode == KeyEvent.KEYCODE_DPAD_CENTER) { menuActivate(); return true; }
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
        if (keyCode == KeyEvent.KEYCODE_S) { soundOn = !soundOn; beep(40); invalidate(); return true; }
        if (keyCode == KeyEvent.KEYCODE_BACK) { menuVisible = true; invalidate(); return true; }
        return super.onKeyDown(keyCode, event);
    }

    private void moveCursor(int df, int dr) {
        int f = ChessEngine.file(cursorSquare) + df, r = ChessEngine.rank(cursorSquare) + dr;
        if (f < 0 || f > 7 || r < 0 || r > 7) return;
        cursorSquare = ChessEngine.sq(f, r); invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (menuVisible) { menuTouch(e); return true; }
        scaleDetector.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                requestFocus(); downX = lastX = e.getX(); downY = lastY = e.getY(); dragging = false; multiTouch = false;
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                multiTouch = true; break;
            case MotionEvent.ACTION_MOVE:
                if (e.getPointerCount() > 1) { multiTouch = true; break; }
                if (Math.abs(e.getX() - downX) > 8 || Math.abs(e.getY() - downY) > 8) {
                    dragging = true;
                    panX += e.getX() - lastX; panY += e.getY() - lastY;
                }
                lastX = e.getX(); lastY = e.getY();
                invalidate();
                break;
            case MotionEvent.ACTION_UP:
                if (!dragging && !multiTouch) handleSquareTap(squareFromView(e.getX(), e.getY()));
                break;
        }
        return true;
    }

    // ---------- pinch zoom ----------
    @Override public boolean onScale(ScaleGestureDetector detector) {
        zoom = Math.max(1f, Math.min(4f, zoom * detector.getScaleFactor()));
        invalidate();
        return true;
    }
    @Override public boolean onScaleBegin(ScaleGestureDetector detector) { multiTouch = true; return true; }
    @Override public void onScaleEnd(ScaleGestureDetector detector) { }

    private void menuTouch(MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_UP) return;
        float s = Math.min(getWidth() / (float) CW, getHeight() / (float) CH);
        float ox = (getWidth() - CW * s) / 2f, oy = (getHeight() - CH * s) / 2f;
        float cx = (e.getX() - ox) / s, cy = (e.getY() - oy) / s;
        for (int i = 0; i < menuLabels.length; i++) {
            int rowY = (10 + i * 2) * CHAR_H;
            if (cy >= rowY - CHAR_H && cy < rowY + 2 * CHAR_H) { menuFocus = i; menuActivate(); return; }
        }
        if (!characters.isEmpty()) {
            int first = Math.max(0, Math.min(opponent - 11, Math.max(0, characters.size() - 22)));
            for (int i = 0; i < Math.min(22, characters.size() - first); i++) {
                int rowY = (25 + i) * CHAR_H;
                if (cy >= rowY - CHAR_H && cy < rowY + 2 * CHAR_H && cx >= 76 * CHAR_W) { opponent = first + i; menuFocus = 1; invalidate(); return; }
            }
        }
    }
}
