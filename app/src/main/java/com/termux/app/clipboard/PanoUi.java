package com.termux.app.clipboard;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;

final class PanoUi {
    public static final int TEXT=Color.rgb(236,239,249),MUTED=Color.rgb(166,173,191),ACCENT=Color.rgb(134,168,255);
    public static int dp(Context c,float value){return (int)(c.getResources().getDisplayMetrics().density*value+.5f);}
    public static GradientDrawable background(int color,int stroke) {
        GradientDrawable draw=new GradientDrawable();draw.setColor(color);draw.setCornerRadius(18);
        if(stroke!=0)draw.setStroke(2,stroke);return draw;
    }
    public static TextView text(Context c,String value,int size,int color) {
        TextView view=new TextView(c);view.setText(value);view.setTextSize(size);view.setTextColor(color);return view;
    }
    public static TextView button(Context c,String value,Runnable action) {
        TextView view=text(c,value,15,TEXT);view.setGravity(Gravity.CENTER);
        view.setPadding(dp(c,14),dp(c,10),dp(c,14),dp(c,10));view.setBackground(background(Color.rgb(43,49,66),0));
        view.setOnClickListener(v->action.run());return view;
    }
    public static LinearLayout column(Context c) {LinearLayout view=new LinearLayout(c);view.setOrientation(LinearLayout.VERTICAL);return view;}
    public static LinearLayout row(Context c) {LinearLayout view=new LinearLayout(c);view.setOrientation(LinearLayout.HORIZONTAL);view.setGravity(Gravity.CENTER_VERTICAL);return view;}
    public static void add(LinearLayout parent,View child,int height) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,height<0?height:dp(parent.getContext(),height));
        p.bottomMargin=dp(parent.getContext(),10);parent.addView(child,p);
    }
}
