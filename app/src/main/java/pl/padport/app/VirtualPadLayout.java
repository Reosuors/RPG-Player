package pl.padport.app;

/** Responsive hit areas in standard Gamepad button order, with optional per-element offsets and scale. */
final class VirtualPadLayout {
    record Button(String label,int index,float left,float top,float right,float bottom,boolean round){
        boolean contains(float x,float y){return x>=left&&x<=right&&y>=top&&y<=bottom;}
        float centerX(){return (left+right)/2;}
        float centerY(){return (top+bottom)/2;}
    }
    final float unit,dpadX,dpadY,dpadRadius;
    final Button[] buttons;

    VirtualPadLayout(int width,int height,float density){
        this(width,height,density,null);
    }

    VirtualPadLayout(int width,int height,float density,PadLayoutConfig config){
        unit=Math.max(.01f,Math.min(density,Math.min(width/480f,height/320f)));
        PadLayoutConfig.Element dpad=config!=null?config.get("DPAD"):null;
        float dpadScale=dpad!=null?clampScale(dpad.scale):1f;
        float cx=100*unit+(dpad!=null?dpad.ox*unit:0);
        float cy=height-94*unit+(dpad!=null?dpad.oy*unit:0);
        dpadRadius=(dpad==null?74:66)*unit*dpadScale;
        dpadX=clamp(cx,dpadRadius,width-dpadRadius);
        dpadY=clamp(cy,dpadRadius,height-dpadRadius);
        float right=width-100*unit,bcy=height-94*unit,gap=48*unit,r=26*unit;
        // Fresh installs follow the reference art: confirm at the right of the cluster,
        // cancel below it to the left, and the two gems beside them. A saved layout wins.
        float ax=right,ay=bcy+gap,bx=right+gap,by=bcy,xx=right-gap,xy=bcy,yx=right,yy=bcy-gap;
        if(config==null){
            ax=right+.17f*gap;ay=bcy-.34f*gap;
            bx=right-1.43f*gap;by=bcy+.73f*gap;
            xx=right-1.32f*gap;xy=bcy-.53f*gap;
            yx=right+1.5f*gap;yy=bcy+.38f*gap;
        }
        buttons=new Button[]{
            place(config,unit,"A",0,ax,ay,r,r,true,width,height),
            place(config,unit,"B",1,bx,by,r,r,true,width,height),
            place(config,unit,"X",2,xx,xy,r,r,true,width,height),
            place(config,unit,"Y",3,yx,yy,r,r,true,width,height),
            place(config,unit,"L1",4,24*unit+27*unit,height-218*unit+17*unit,27*unit,17*unit,false,width,height),
            place(config,unit,"L2",6,88*unit+27*unit,height-218*unit+17*unit,27*unit,17*unit,false,width,height),
            place(config,unit,"R2",7,width-142*unit+27*unit,height-218*unit+17*unit,27*unit,17*unit,false,width,height),
            place(config,unit,"R1",5,width-78*unit+27*unit,height-218*unit+17*unit,27*unit,17*unit,false,width,height),
            place(config,unit,"SELECT",8,width/2f-64*unit+28*unit,height-42*unit+15*unit,28*unit,15*unit,false,width,height),
            place(config,unit,"START",9,width/2f+8*unit+28*unit,height-42*unit+15*unit,28*unit,15*unit,false,width,height)
        };
    }
    private static Button place(PadLayoutConfig config,float unit,String name,int index,float cx,float cy,float hw,float hh,boolean round,int width,int height){
        if(config!=null){
            PadLayoutConfig.Element e=config.get(name);
            if(e!=null){cx+=e.ox*unit;cy+=e.oy*unit;float s=clampScale(e.scale);hw*=s;hh*=s;}
        }
        cx=clamp(cx,hw,width-hw);cy=clamp(cy,hh,height-hh);
        return new Button(name,index,cx-hw,cy-hh,cx+hw,cy+hh,round);
    }
    private static float clamp(float v,float min,float max){return Math.max(min,Math.min(max,v));}
    private static float clampScale(float s){return clamp(s,.5f,2.5f);}

    boolean inDpad(float x,float y){return Math.hypot(x-dpadX,y-dpadY)<=dpadRadius*1.05f;}
    boolean contains(float x,float y){return inDpad(x,y)||maskAt(x,y)!=0;}
    /** Element name at a point, for the layout editor: a button label, "DPAD", or null. */
    String nameAt(float x,float y){
        for(Button button:buttons)if(button.contains(x,y))return button.label();
        if(inDpad(x,y))return "DPAD";
        return null;
    }
    int maskAt(float x,float y){
        for(Button button:buttons)if(button.contains(x,y))return 1<<button.index();
        if(!inDpad(x,y))return 0;
        return movementAt(x,y);
    }
    boolean inDragRange(float x,float y){return Math.hypot(x-dpadX,y-dpadY)<=dpadRadius*1.72f;}
    /** Wider cardinal lanes than diagonals, with a neutral center. */
    int movementAt(float x,float y){
        float dx=x-dpadX,dy=y-dpadY,ax=Math.abs(dx),ay=Math.abs(dy);
        if(Math.hypot(dx,dy)<dpadRadius*.18f)return 0;
        int mask=0;
        if(ax>ay*.54f)mask|=dx<0?1<<14:1<<15;
        if(ay>ax*.54f)mask|=dy<0?1<<12:1<<13;
        return mask;
    }
}
