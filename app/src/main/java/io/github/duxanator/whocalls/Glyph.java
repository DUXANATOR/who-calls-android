package io.github.duxanator.whocalls;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Small line icons drawn in a 24-unit view box. */
@android.annotation.SuppressLint("ViewConstructor")
final class Glyph extends View {
    private static final int[] WAVE = {3,6,10,5,2};
    private final Path path = new Path();
    enum Shape { BACK, NEXT, PLAY, STOP, PULSE, HEADSET, USER, REPEAT, VOICE, TIME,
        BT, PHONE, CONTACTS, CHECK, BOOK, DOT, SETTINGS, SHIELD, SLIDERS, CACHE, INFO }
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Shape shape;
    private final int size;

    Glyph(Context c, Shape shape, int color, int size) {
        super(c);
        this.shape = shape;
        this.size = size;
        p.setColor(color);
        p.setStrokeWidth(1.9f);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private void line(Canvas canvas, float... xy) {
        path.reset();
        path.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) path.lineTo(xy[i], xy[i + 1]);
        canvas.drawPath(path, p);
    }

    @Override protected void onDraw(Canvas c) {
        c.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
        c.scale(size / 24f, size / 24f);
        p.setStyle(Paint.Style.STROKE);
        switch (shape) {
            case BACK -> { line(c, 11, 5, 4, 12, 11, 19); line(c, 4, 12, 20, 12); }
            case NEXT -> line(c, 10, 6, 16, 12, 10, 18);
            case CHECK -> line(c, 4, 12, 9.5f, 17.5f, 20, 6.5f);
            case PLAY -> { p.setStyle(Paint.Style.FILL_AND_STROKE); line(c, 7, 5, 19, 12, 7, 19, 7, 5); }
            case STOP -> { p.setStyle(Paint.Style.FILL); c.drawRoundRect(5, 5, 19, 19, 2, 2, p); }
            case DOT -> { p.setStyle(Paint.Style.FILL); c.drawCircle(12, 12, 6, p); }
            case PULSE -> line(c, 2, 12, 6, 12, 9, 4, 14, 20, 17, 12, 22, 12);
            case HEADSET -> {
                c.drawArc(3, 3, 21, 21, 180, 180, false, p);
                c.drawRoundRect(3, 11, 8.5f, 20, 2, 2, p);
                c.drawRoundRect(15.5f, 11, 21, 20, 2, 2, p);
            }
            case USER -> {
                c.drawCircle(9, 7.5f, 3.5f, p);
                c.drawArc(2, 14, 16, 26, 183, 166, false, p);
                c.drawArc(17, 7, 22, 12, 190, 246, false, p);
                line(c, 20, 12, 19.5f, 13);
                c.drawPoint(19.5f, 16.3f, p);
            }
            case REPEAT -> {
                line(c, 16, 2, 20, 6, 16, 10);
                line(c, 8, 22, 4, 18, 8, 14);
                Path a = path; a.reset(); a.moveTo(20, 6); a.lineTo(9, 6); a.quadTo(4, 6, 4, 11);
                a.moveTo(4, 18); a.lineTo(15, 18); a.quadTo(20, 18, 20, 13); c.drawPath(a, p);
            }
            case VOICE -> {
                for (int i = 0; i < 5; i++) {
                    int h = WAVE[i];
                    c.drawLine(4 + i * 4, 12 - h, 4 + i * 4, 12 + h, p);
                }
            }
            case TIME -> { c.drawCircle(12, 12, 9, p); line(c, 12, 7, 12, 12, 16, 14); }
            case BT -> line(c, 6, 6, 18, 17, 12, 22, 12, 2, 18, 7, 6, 18);
            case PHONE -> {
                c.drawRoundRect(6, 2, 18, 22, 3, 3, p);
                line(c, 11, 18, 13, 18);
            }
            case CONTACTS -> {
                c.drawRoundRect(4, 3, 20, 21, 3, 3, p);
                c.drawCircle(12, 9, 2.5f, p);
                c.drawArc(8, 14, 16, 20, 180, 180, false, p);
                line(c, 2, 8, 5, 8); line(c, 2, 16, 5, 16);
            }
            case BOOK -> {
                c.drawRoundRect(4, 3, 20, 21, 3, 3, p);
                for (int i = 8; i <= 16; i += 4) line(c, 8, i, 16, i);
            }
            case SLIDERS, SETTINGS -> {
                for (int i = 0; i < 3; i++) {
                    int x = i == 1 ? 15 : 9, y = 5 + i * 7;
                    line(c, 3, y, x-2, y); line(c, x+2, y, 21, y); c.drawCircle(x,y,2,p);
                }
            }
            case SHIELD -> {
                line(c, 12, 2, 20, 5, 20, 11, 18, 17, 12, 22, 6, 17, 4, 11, 4, 5, 12, 2);
                line(c, 8, 11, 11, 14, 16, 9);
            }
            case CACHE -> {
                c.drawOval(4, 3, 20, 9, p);
                line(c, 4, 6, 4, 18); line(c, 20, 6, 20, 18);
                c.drawArc(4, 9, 20, 15, 0, 180, false, p);
                c.drawArc(4, 15, 20, 21, 0, 180, false, p);
            }
            case INFO -> {
                c.drawCircle(12,12,9,p); c.drawPoint(12,8,p); line(c, 12, 12, 12, 16);
            }
        }
    }
}
