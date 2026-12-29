package io.github.duxanator.whocalls;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** The card illustration also matches the adaptive launcher icon. */
final class HeadsetArt extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    HeadsetArt(Context c) {
        super(c);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        p.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override protected void onDraw(Canvas c) {
        c.scale(getWidth()/112f, getHeight()/112f);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x10FFFFFF); c.drawCircle(56,56,55,p);
        p.setColor(0x18FFFFFF); c.drawCircle(56,56,44,p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(6); p.setColor(0xFFFFFFFF);
        c.drawArc(29,27,83,81,180,180,false,p);
        p.setStyle(Paint.Style.FILL);
        c.drawRoundRect(26,52,43,80,7,7,p);
        c.drawRoundRect(69,52,86,80,7,7,p);
        p.setColor(0xFFA3FFE4); p.setStrokeWidth(4);
        c.drawLine(49,56,49,65,p);
        c.drawLine(56,48,56,72,p);
        c.drawLine(63,54,63,67,p);
    }
}
