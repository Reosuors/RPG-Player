package pl.padport.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/** Transparent multitouch overlay; gestures starting outside its controls pass to the game. */
final class VirtualControllerView extends View {
    /** When set, all touches go to the delegate instead of driving the pad (layout editor). */
    interface TouchDelegate{boolean onTouch(MotionEvent event);}
    private final ControllerHub hub;
    private final VirtualPadState state;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private VirtualPadLayout layout;
    private String gameId;
    private PadLayoutConfig override;
    private TouchDelegate delegate;
    private final java.util.Set<Integer> directional=new java.util.HashSet<>();

    VirtualControllerView(Context context,ControllerHub hub){
        super(context);this.hub=hub;state=hub.virtualPad;
        setAlpha(VirtualControllerSettings.alpha(context));
        setFocusable(false);setContentDescription(context.getString(R.string.virtual_controller_name));
        setVisibility(GONE);
    }
    void setGameId(String id){gameId=id;}
    /** Live config used instead of the stored one, for the layout editor. */
    void setConfigOverride(PadLayoutConfig config){override=config;reloadLayout();}
    void setTouchDelegate(TouchDelegate value){delegate=value;}
    VirtualPadLayout layout(){return layout;}
    void reloadLayout(){
        if(getWidth()>0&&getHeight()>0){
            layout=new VirtualPadLayout(getWidth(),getHeight(),getResources().getDisplayMetrics().density,
                override!=null?override:PadLayoutConfig.load(getContext(),gameId));
            invalidate();
        }
    }
    void configure(boolean enabled,boolean interactive){
        setAlpha(VirtualControllerSettings.alpha(getContext()));
        directional.clear();state.enabled(enabled);state.paused(!interactive);
        setVisibility(enabled?VISIBLE:GONE);hub.virtualChanged();invalidate();
    }
    void suspend(){directional.clear();state.paused(true);hub.virtualChanged();invalidate();}
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
        super.onSizeChanged(w,h,oldw,oldh);
        directional.clear();state.clear();layout=new VirtualPadLayout(w,h,getResources().getDisplayMetrics().density,
            override!=null?override:PadLayoutConfig.load(getContext(),gameId));
        hub.virtualChanged();
    }
    @Override protected void onDetachedFromWindow(){state.clear();hub.virtualChanged();super.onDetachedFromWindow();}

    @Override public boolean onTouchEvent(MotionEvent event){
        if(delegate!=null)return delegate.onTouch(event);
        if(layout==null||!state.enabled())return false;
        int action=event.getActionMasked(),at=event.getActionIndex();
        int before=state.buttons();
        if(action==MotionEvent.ACTION_DOWN){
            if(!layout.contains(event.getX(),event.getY()))return false;
            directional.clear();state.clear();
        }
        if(!state.interactive())return layout.contains(event.getX(at),event.getY(at));
        if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_POINTER_DOWN){
            int finger=event.getPointerId(at);float x=event.getX(at),y=event.getY(at);
            if(layout.contains(x,y)){
                if("DPAD".equals(layout.nameAt(x,y)))directional.add(finger);
                state.touch(finger,layout.maskAt(x,y));
            }
        }else if(action==MotionEvent.ACTION_MOVE){
            for(int i=0;i<event.getPointerCount();i++){
                int finger=event.getPointerId(i);if(!state.tracks(finger))continue;
                float x=event.getX(i),y=event.getY(i);
                state.touch(finger,directional.contains(finger)?(layout.inDragRange(x,y)?layout.movementAt(x,y):0):layout.maskAt(x,y));
            }
        }else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_POINTER_UP){
            int finger=event.getPointerId(at);directional.remove(finger);state.release(finger);
        }else if(action==MotionEvent.ACTION_CANCEL){directional.clear();state.clear();}
        if(before!=state.buttons()){hub.virtualChanged();invalidate();}
        if(action==MotionEvent.ACTION_UP)performClick();
        return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}

    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);if(layout==null)return;
        float u=layout.unit,cx=layout.dpadX,cy=layout.dpadY,r=layout.dpadRadius;
        float a=r/66f; // arrow geometry follows the dpad scale
        // The pad: a deep violet disc with a lit rim, like the reference's crystal ring.
        paint.setShader(new android.graphics.RadialGradient(cx,cy,r,new int[]{0xFF3A2468,0xFF241344,0xFF150B28},null,android.graphics.Shader.TileMode.CLAMP));
        paint.setStyle(Paint.Style.FILL);canvas.drawCircle(cx,cy,r,paint);paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2.4f*u);paint.setColor(0xE6B98CF0);canvas.drawCircle(cx,cy,r,paint);
        paint.setStrokeWidth(1.1f*u);paint.setColor(0x77E3CBFF);canvas.drawCircle(cx,cy,r-4.5f*u,paint);
        // Moon at the centre instead of a dot.
        paint.setStyle(Paint.Style.FILL);paint.setColor(0xFFF4E9FF);
        canvas.drawCircle(cx-1.2f*a,cy,7.2f*a,paint);
        paint.setColor(0xFF2A1850);canvas.drawCircle(cx+3.2f*a,cy-1.4f*a,6.4f*a,paint);
        drawButton(canvas,new VirtualPadLayout.Button("↑",12,cx-21*a,cy-64*a,cx+21*a,cy-22*a,true),u);
        drawButton(canvas,new VirtualPadLayout.Button("↓",13,cx-21*a,cy+22*a,cx+21*a,cy+64*a,true),u);
        drawButton(canvas,new VirtualPadLayout.Button("←",14,cx-64*a,cy-21*a,cx-22*a,cy+21*a,true),u);
        drawButton(canvas,new VirtualPadLayout.Button("→",15,cx+22*a,cy-21*a,cx+64*a,cy+21*a,true),u);
        for(VirtualPadLayout.Button button:layout.buttons)drawButton(canvas,button,u);
    }
    private void drawButton(Canvas canvas,VirtualPadLayout.Button button,float unit){
        boolean down=state.button(button.index())>.5f;
        float radius=button.round()?Math.min(button.right()-button.left(),button.bottom()-button.top())/2:9*unit;
        float cx=button.centerX(),cy=button.centerY();
        // Soft bloom under the button.
        glowPaint.setColor(down?0x88C9A6FF:0x4CA675FF);
        glowPaint.setMaskFilter(new android.graphics.BlurMaskFilter(7*unit,android.graphics.BlurMaskFilter.Blur.NORMAL));
        canvas.drawRoundRect(button.left(),button.top(),button.right(),button.bottom(),radius,radius,glowPaint);
        glowPaint.setMaskFilter(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new android.graphics.RadialGradient(cx,cy,Math.max(radius,1f),
            down?new int[]{0xFFF0E2FF,0xFF9A5CE0,0xFF3E2170}:new int[]{0xFFC9A6FF,0xFF6A38B8,0xFF241343},
            null,android.graphics.Shader.TileMode.CLAMP));
        canvas.drawRoundRect(button.left(),button.top(),button.right(),button.bottom(),radius,radius,paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.8f*unit);paint.setColor(down?0xFFFFFFFF:0xD2D3B4FF);
        canvas.drawRoundRect(button.left(),button.top(),button.right(),button.bottom(),radius,radius,paint);
        paint.setStyle(Paint.Style.FILL);paint.setColor(down?0xFF2A1850:0xFFFBF6FF);
        paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        paint.setTextSize((button.label().length()>2?11:17)*unit);paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(button.label(),cx,cy-(paint.ascent()+paint.descent())/2,paint);
    }
}
