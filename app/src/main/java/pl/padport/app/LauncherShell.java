package pl.padport.app;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.Random;
import java.util.function.IntConsumer;

/** Violet window bar, left rail, Continue/artwork pair and separate settings panel. */
final class LauncherShell {
    static final int HOME=0,LIBRARY=1,SETTINGS=2,ABOUT=3;
    static final int[] LABELS={R.string.launcher_home,R.string.library_heading,R.string.app_settings_title,R.string.launcher_about};
    private static final int[] ICONS={R.drawable.ic_home,R.drawable.ic_gamepad,R.drawable.ic_settings,R.drawable.ic_about};
    final LinearLayout content,horizon;final int available;private final Activity a;
    LauncherShell(Activity a,int tab,IntConsumer select){
        this.a=a;int width=a.getResources().getConfiguration().screenWidthDp;boolean compact=width<520;
        available=width-37;
        FrameLayout background=new FrameLayout(a);background.addView(new Night(a,true),new FrameLayout.LayoutParams(-1,-1));
        LinearLayout outer=Ui.column(a);outer.setPadding(dp(7),dp(7),dp(7),dp(7));background.addView(outer,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout window=Ui.column(a);window.setBackground(panel(a,0x59140E2B,16,0x88A87BE8));window.setClipToOutline(true);outer.addView(window,new LinearLayout.LayoutParams(-1,-1));
        outer.setOnApplyWindowInsetsListener((v,in)->{v.setPadding(dp(7)+in.getSystemWindowInsetLeft(),dp(7)+in.getSystemWindowInsetTop(),dp(7)+in.getSystemWindowInsetRight(),dp(7)+in.getSystemWindowInsetBottom());return in;});
        LinearLayout bar=Ui.row(a);bar.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);bar.setPadding(dp(11),0,dp(11),0);bar.setBackgroundColor(0xFF100E26);
        TextView brand=text(a,"\u2726  "+a.getString(R.string.app_name),16,Ui.TEXT);brand.setTypeface(Ui.medium());bar.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
        window.addView(bar,new LinearLayout.LayoutParams(-1,dp(44)));
        View divider=new View(a);divider.setBackgroundColor(Ui.LINE);window.addView(divider,new LinearLayout.LayoutParams(-1,dp(1)));
        horizon=Ui.row(a);horizon.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);horizon.setGravity(Gravity.TOP);horizon.setBaselineAligned(false);window.addView(horizon,new LinearLayout.LayoutParams(-1,0,1));
        ScrollView scroll=new ScrollView(a);scroll.setFillViewport(true);content=Ui.column(a);content.setLayoutDirection(View.LAYOUT_DIRECTION_LOCALE);content.setPadding(dp(11),dp(10),dp(11),dp(15));scroll.addView(content,new ScrollView.LayoutParams(-1,-2));horizon.addView(scroll,new LinearLayout.LayoutParams(0,-1,1));
        View footRule=new View(a);footRule.setBackgroundColor(Ui.LINE);window.addView(footRule,new LinearLayout.LayoutParams(-1,dp(1)));
        LinearLayout nav=Ui.row(a);nav.setLayoutDirection(View.LAYOUT_DIRECTION_LOCALE);nav.setGravity(Gravity.CENTER);nav.setPadding(dp(8),dp(6),dp(8),dp(6));
        nav.setBackground(gradient(a,0xE6241746,0xE6160F2E,22));
        nav.setClipToOutline(true);
        for(int i=0;i<LABELS.length;i++){
            int index=i;boolean current=tab==i;
            LinearLayout item=Ui.column(a);item.setGravity(Gravity.CENTER);item.setLayoutDirection(View.LAYOUT_DIRECTION_LOCALE);
            item.setMinimumHeight(dp(52));item.setPadding(dp(4),dp(4),dp(4),dp(4));
            if(current)item.setBackground(gradient(a,0xFF8A50D2,0xFF5A2FA8,16));else item.setBackground(Ui.surface(a,0,dp(16),false));
            ImageView icon=new ImageView(a);icon.setImageResource(ICONS[i]);icon.setImageTintList(ColorStateList.valueOf(current?Ui.TEXT:0xFFB9A6DE));
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);item.addView(icon,new LinearLayout.LayoutParams(dp(21),dp(21)));
            TextView label=text(a,a.getString(LABELS[i]),11,current?Ui.TEXT:Ui.MUTED);label.setGravity(Gravity.CENTER);label.setMaxLines(1);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);item.addView(label,new LinearLayout.LayoutParams(-2,-2));
            item.setContentDescription(a.getString(LABELS[i]));item.setSelected(current);item.setFocusable(true);item.setClickable(true);
            if(current)item.setForeground(Ui.focusRing(a,dp(16)));
            item.setOnClickListener(v->select.accept(index));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(56),1f);if(i>0)lp.setMarginStart(dp(6));nav.addView(item,lp);
        }
        LinearLayout.LayoutParams navLp=new LinearLayout.LayoutParams(-1,-2);
        navLp.setMargins(dp(7),dp(6),dp(7),dp(7));window.addView(nav,navLp);
        a.setContentView(background);background.requestApplyInsets();
    }
    void aside(View side){
        View line=new View(a);line.setBackgroundColor(Ui.LINE);horizon.addView(line,new LinearLayout.LayoutParams(dp(1),-1));ScrollView pane=new ScrollView(a);pane.setBackgroundColor(0xFF1D1638);pane.addView(side,new ScrollView.LayoutParams(-1,-2));horizon.addView(pane,new LinearLayout.LayoutParams(dp(258),-1));
    }
    private int dp(int n){return Ui.dp(a,n);}
    static TextView text(Activity a,String value,int size,int color){TextView t=Ui.text(a,value,size,color);t.setPadding(0,0,0,0);return t;}
    static GradientDrawable panel(Activity a,int fill,int radius,int stroke){GradientDrawable d=Ui.background(fill,Ui.dp(a,radius));d.setStroke(Math.max(1,Ui.dp(a,1)),stroke);return d;}
    static GradientDrawable gradient(Activity a,int one,int two,int radius){GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{one,two});d.setCornerRadius(Ui.dp(a,radius));return d;}
    static FrameLayout banner(Activity a){
        FrameLayout box=new FrameLayout(a);box.setBackground(panel(a,Ui.RAISED,8,Ui.LINE));box.setClipToOutline(true);box.addView(new Night(a,false),new FrameLayout.LayoutParams(-1,-1));
        TextView line=text(a,a.getString(R.string.launcher_adventure),20,0xFFF3DFFF);line.setTypeface(Typeface.create("serif",Typeface.ITALIC));line.setGravity(Gravity.CENTER);line.setPadding(Ui.dp(a,55),Ui.dp(a,5),Ui.dp(a,9),Ui.dp(a,5));line.setShadowLayer(5,1,2,0xFF150A35);box.addView(line,new FrameLayout.LayoutParams(-1,-1));return box;
    }
    /** Decorative violet skyline. No game's artwork or reference branding is used. */
    static final class Night extends View {
        private final boolean ambient;private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);private final Path shape=new Path();private final float[] stars=new float[146];
        Night(Activity a,boolean ambient){super(a);this.ambient=ambient;Random r=new Random(31);for(int i=0;i<stars.length;i++)stars[i]=r.nextFloat();}
        @Override protected void onDraw(Canvas c){
            float w=getWidth(),h=getHeight();if(w<1||h<1)return;
            paint.setShader(new LinearGradient(0,0,w,h,new int[]{0xff150C36,0xff31205E,0xff5E3C96},null,Shader.TileMode.CLAMP));c.drawRect(0,0,w,h,paint);
            paint.setShader(new RadialGradient(w*.58f,h*.49f,Math.max(w,h)*.53f,
                ambient?new int[]{0x2E8F63D8,0x008F63D8}:new int[]{0xA8B679E1,0x00B679E1},null,Shader.TileMode.CLAMP));
            c.drawRect(0,0,w,h,paint);paint.setShader(null);
            paint.setColor(0xB4EFD8FF);for(int i=0;i<stars.length;i+=2){float x=stars[i]*w,y=stars[i+1]*h*.72f;c.drawCircle(x,y,(i%10==0?1.9f:.85f)*getResources().getDisplayMetrics().density,paint);}
            if(ambient){
                // Deep purple night with flowing light, as in his pictures: dark at the top and bottom,
                // soft violet ribbons drifting across the middle.
                paint.setShader(new LinearGradient(0,0,0,h,new int[]{0xff0E0819,0xff1A0F33,0xff241046,0xff120A22},new float[]{0f,.35f,.68f,1f},Shader.TileMode.CLAMP));
                c.drawRect(0,0,w,h,paint);paint.setShader(null);
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeCap(Paint.Cap.ROUND);
                for(int i=0;i<4;i++){
                    float base=h*(.26f+.19f*i),amp=h*(.07f+.025f*i);
                    shape.reset();shape.moveTo(-w*.12f,base);
                    shape.cubicTo(w*.18f,base-amp,w*.34f,base+amp,w*.56f,base-amp*.4f);
                    shape.cubicTo(w*.74f,base-amp*.9f,w*.9f,base+amp*.5f,w*1.12f,base-amp*.2f);
                    paint.setStrokeWidth(Math.max(3f,h*(.016f+.008f*i)));
                    paint.setShader(new LinearGradient(0,0,w,0,new int[]{0x00000000,i==1?0x66764BC0:0x4A8F63D8,0x00000000},new float[]{0f,.45f,1f},Shader.TileMode.CLAMP));
                    paint.setAlpha(i==1?130:95);c.drawPath(shape,paint);
                }
                paint.setShader(null);paint.setStyle(Paint.Style.FILL);paint.setAlpha(255);
                paint.setColor(0x9AE4D2FF);
                for(int i=0;i<stars.length;i+=2){float x=stars[i]*w,y=stars[i+1]*h;c.drawCircle(x,y,(i%8==0?1.9f:.8f)*getResources().getDisplayMetrics().density,paint);}
                return;
            }
            int[] colors={0xFF6950A1,0xFF504080,0xFF30254F,0xFF231935};
            for(int layer=0;layer<colors.length;layer++){
                paint.setColor(colors[layer]);shape.reset();shape.moveTo(0,h);
                for(int i=0;i<=22;i++){float x=i*w/22f,y=h*(.57f+layer*.105f)+(float)(Math.sin(i*1.4+layer)+Math.cos(i*.59-layer))*.062f*h;shape.lineTo(x,y);}
                shape.lineTo(w,h);shape.close();c.drawPath(shape,paint);
            }
            if(!ambient){
                paint.setColor(0xFF1A1235);float x=w*.23f,y=h*.32f;c.drawOval(x-h*.112f,y-h*.105f,x+h*.083f,y+h*.14f,paint);
                shape.reset();shape.moveTo(x-h*.08f,y+h*.05f);shape.cubicTo(x-h*.08f,y+h*.28f,x-h*.22f,y+h*.28f,x-h*.25f,y+h*.68f);shape.lineTo(x+h*.27f,y+h*.68f);shape.cubicTo(x+h*.18f,y+h*.29f,x+h*.07f,y+h*.28f,x+h*.03f,y+h*.10f);shape.close();c.drawPath(shape,paint);
                paint.setColor(0xFF20183D);shape.reset();shape.moveTo(x-h*.02f,y-h*.1f);shape.cubicTo(x+h*.17f,y-h*.15f,x+h*.2f,y+h*.10f,x+h*.08f,y+h*.2f);shape.cubicTo(x+h*.22f,y+h*.25f,x+h*.13f,y+h*.43f,x+h*.03f,y+h*.45f);shape.lineTo(x-h*.12f,y+h*.13f);shape.close();c.drawPath(shape,paint);
            }
        }
    }
}
