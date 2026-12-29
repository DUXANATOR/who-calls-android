package io.github.duxanator.whocalls;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.util.function.Consumer;
import static android.view.ViewGroup.LayoutParams.*;
import static io.github.duxanator.whocalls.Glyph.Shape;

/** Small, single-purpose UI toolkit built out of platform controls. No web view or network assets. */
abstract class Ui extends Activity {
    boolean night;
    int bg, card, ink, muted, accent, tint, line, good, white = Color.WHITE;
    ScrollView scroll;
    LinearLayout body;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        bg = night ? 0xFF10131C : 0xFFF3F5FA;
        card = night ? 0xFF1C2130 : white;
        ink = night ? 0xFFF3F5FC : 0xFF131D34;
        muted = night ? 0xFFAFBACF : 0xFF56627A;
        accent = night ? 0xFFA8BDFF : 0xFF214EE1;
        tint = night ? 0xFF2D385F : 0xFFEDF2FF;
        line = night ? 0xFF32394A : 0xFFE7EBF3;
        good = night ? 0xFF7DE8CC : 0xFF00755C;
        getWindow().setDecorFitsSystemWindows(false);
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()
                    | WindowInsets.Type.ime());
            view.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });
        body = vertical();
        int width = getResources().getConfiguration().screenWidthDp;
        int pad = Math.max(width < 360 ? 14 : 20, (width - 570) / 2);
        body.setPadding(dp(pad),dp(12),dp(pad),dp(28));
        scroll.addView(body, new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        setContentView(scroll);
    }

    int dp(int d) { return Math.round(d * getResources().getDisplayMetrics().density); }
    LinearLayout vertical() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    LinearLayout horizontal() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    TextView text(String value, int sp, int color, int weight) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), weight, false));
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0, 1.09f);
        return t;
    }

    LinearLayout.LayoutParams box(int w, int h) {
        return new LinearLayout.LayoutParams(w < 0 ? w : dp(w), h < 0 ? h : dp(h));
    }
    LinearLayout.LayoutParams grow() { return new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1); }
    <V extends View> V add(LinearLayout host, V v, int top) {
        LinearLayout.LayoutParams lp = box(MATCH_PARENT, WRAP_CONTENT);
        lp.topMargin = dp(top);
        host.addView(v, lp);
        return v;
    }
    void gap(LinearLayout l, int width) { l.addView(new View(this), box(width,1)); }
    GradientDrawable round(int fill, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radius));
        return g;
    }
    void action(View v, Runnable onClick) {
        v.setFocusable(true);
        v.setClickable(true);
        v.setForeground(new RippleDrawable(ColorStateList.valueOf(0x302B67ED),null,round(white,15)));
        v.setOnClickListener(clicked -> onClick.run());
    }
    Glyph icon(Shape shape, int color, int dp) { return new Glyph(this, shape, color, dp(dp)); }

    View tool(Shape shape, String desc, Runnable onClick) {
        Glyph glyph = icon(shape, ink, 23);
        glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        glyph.setContentDescription(desc);
        glyph.setBackground(round(card, 24));
        action(glyph, onClick);
        return glyph;
    }
    void heading(String title, Runnable back, Runnable diagnostic) {
        LinearLayout l = add(body, horizontal(), 0);
        if (back != null) {
            l.addView(tool(Shape.BACK,"Назад",back),box(48,48));
            gap(l, 13);
        }
        TextView label = text(title, back == null ? 30 : 24, ink, 750);
        label.setLetterSpacing(-0.027f);
        label.setAccessibilityHeading(true);
        l.addView(label, grow());
        if (diagnostic != null) l.addView(tool(Shape.PULSE, "Диагностика", diagnostic), box(48,48));
    }
    TextView note(String value, int top) {
        TextView label = add(body, text(value, 14, muted, 430), top);
        label.setPadding(dp(4),0,dp(4),0);
        label.setLineSpacing(dp(2),1.1f);
        return label;
    }
    void section(String value) {
        TextView label = add(body, text(value, 18, ink, 670), 22);
        label.setPadding(dp(3),0,0,0);
        label.setAccessibilityHeading(true);
    }
    LinearLayout group(int top) {
        LinearLayout l = add(body, vertical(), top);
        l.setBackground(round(card, 22));
        l.setClipToOutline(true);
        return l;
    }
    void divider(LinearLayout l, int left) {
        View divider = new View(this);
        divider.setBackgroundColor(line);
        LinearLayout.LayoutParams lp = box(MATCH_PARENT,1);
        lp.leftMargin = dp(left);
        lp.rightMargin = dp(16);
        l.addView(divider, lp);
    }
    LinearLayout row(LinearLayout host, Shape shape, String title, String detail,
                     Runnable onClick, View end) {
        if (host.getChildCount() != 0) divider(host,shape == null ? 16 : 66);
        LinearLayout row = add(host,horizontal(),0);
        row.setMinimumHeight(dp(70));
        row.setPadding(dp(16),dp(13),dp(14),dp(13));
        if (shape != null) {
            Glyph leading = icon(shape, accent, 22);
            leading.setBackground(round(tint,13));
            row.addView(leading,box(38,38));
            gap(row,12);
        }
        LinearLayout labels = vertical();
        row.addView(labels,grow());
        add(labels,text(title,16,ink,590),0);
        if (detail != null) add(labels,text(detail,14,muted,420),4);
        if (end != null) {
            gap(row,8);
            row.addView(end,end instanceof Glyph ? box(24,24) : box(WRAP_CONTENT,WRAP_CONTENT));
        } else if (onClick != null) {
            gap(row,6);
            row.addView(icon(Shape.NEXT, muted, 17),box(20,24));
        }
        if (onClick != null) action(row,onClick);
        return row;
    }
    void row(LinearLayout group, Shape shape, String title, String detail, Runnable onClick) {
        row(group,shape,title,detail,onClick,null);
    }

    Switch toggle(String label, boolean initial, boolean onBlue, Consumer<Boolean> change) {
        Switch sw = new Switch(this);
        sw.setShowText(false);
        sw.setSwitchMinWidth(dp(46));
        sw.setMinHeight(dp(48));
        sw.setMinWidth(dp(48));
        sw.setContentDescription(label);
        sw.setChecked(initial);
        int[][] states = {{android.R.attr.state_checked},{}};
        sw.setTrackTintList(new ColorStateList(states,new int[]{onBlue ? 0xFF9BFFE3 : 0xFF416BED,
                onBlue ? 0x779CB2E5 : 0xFF98A3B9}));
        sw.setThumbTintList(new ColorStateList(states,new int[]{onBlue ? white : 0xFF244DDD,white}));
        sw.setOnCheckedChangeListener((btn,v) -> change.accept(v));
        return sw;
    }
    LinearLayout button(String title, Shape shape, boolean inverse, Runnable onClick) {
        LinearLayout b = horizontal();
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(12),dp(13),dp(12),dp(13));
        b.setMinimumHeight(dp(52));
        b.setBackground(round(inverse ? white : 0xFF214EE1,16));
        int color = inverse ? 0xFF214ED2 : white;
        if (shape != null) { b.addView(icon(shape,color,21),box(23,23)); gap(b,8); }
        TextView label = text(title,16,color,620);
        label.setGravity(Gravity.CENTER);
        b.addView(label,box(WRAP_CONTENT,WRAP_CONTENT));
        action(b,onClick);
        return b;
    }
    View choice(boolean selected) {
        Glyph g = icon(Shape.CHECK,selected ? white : Color.TRANSPARENT,16);
        g.setMinimumWidth(dp(24)); g.setMinimumHeight(dp(24));
        GradientDrawable disk = round(selected ? 0xFF214EE1 : card, 12);
        if (!selected) disk.setStroke(dp(2),night ? muted : 0xFFC6CDDC);
        g.setBackground(disk);
        g.setContentDescription(selected ? "Выбрано" : "Выбрать");
        g.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        g.setSelected(selected);
        return g;
    }
}
