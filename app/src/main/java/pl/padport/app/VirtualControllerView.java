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
        paint.setStyle(Paint.Style.FILL);paint.setColor(0xd2221c34);
        canvas.drawCircle(cx,cy,r,paint);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.5f*u);paint.setColor(0xafaf99f5);
        canvas.drawCircle(cx,cy,r,paint);
        paint.setStyle(Paint.Style.FILL);paint.setColor(0xb4af99f5);canvas.drawCircle(cx,cy,5*a,paint);
        drawButton(canvas,new VirtualPadLayout.Button("↑",12,cx-21*a,cy-64*a,cx+21*a,cy-22*a,true),u);
        drawButton(canvas,new VirtualPadLayout.Button("↓",13,cx-21*a,cy+22*a,cx+21*a,cy+64*a,true),u);
        drawButton(canvas,new VirtualPadLayout.Button("←",14,cx-64*a,cy-21*a,cx-22*a,cy+21*a,true),u);
        drawButton(canvas,new VirtualPadLayout.Button("→",15,cx+22*a,cy-21*a,cx+64*a,cy+21*a,true),u);
        for(VirtualPadLayout.Button button:layout.buttons)drawButton(canvas,button,u);
    }
    private void drawButton(Canvas canvas,VirtualPadLayout.Button button,float unit){
        boolean down=state.button(button.index())>.5f;
        float radius=button.round()?Math.min(button.right()-button.left(),button.bottom()-button.top())/2:9*unit;
        paint.setStyle(Paint.Style.FILL);paint.setColor(down?0xf4ae98f8:0xd5221c34);
        canvas.drawRoundRect(button.left(),button.top(),button.right(),button.bottom(),radius,radius,paint);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.5f*unit);paint.setColor(down?0xffdacbff:0xb9af99f5);
        canvas.drawRoundRect(button.left(),button.top(),button.right(),button.bottom(),radius,radius,paint);
        paint.setStyle(Paint.Style.FILL);paint.setColor(down?0xff221c34:0xfffaf5ff);
        paint.setTypeface(Typeface.DEFAULT_BOLD);paint.setTextSize((button.label().length()>2?11:18)*unit);paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(button.label(),button.centerX(),button.centerY()-(paint.ascent()+paint.descent())/2,paint);
    }
}
