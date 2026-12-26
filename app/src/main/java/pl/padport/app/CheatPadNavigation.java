package pl.padport.app;

/** Converts standard controller presses into menu-only commands, once per press. */
final class CheatPadNavigation {
    private int held;
    void reset(){held=0;}
    String update(float horizontal,float vertical,boolean up,boolean down,boolean left,boolean right,boolean confirm,boolean back){
        int next=(up||vertical<-.55f?1:0)|(down||vertical>.55f?2:0)|(left||horizontal<-.55f?4:0)
            |(right||horizontal>.55f?8:0)|(confirm?16:0)|(back?32:0);
        int pressed=next&~held;held=next;
        if((pressed&32)!=0)return "back";
        if((pressed&16)!=0)return "ok";
        if((pressed&1)!=0)return "up";
        if((pressed&2)!=0)return "down";
        if((pressed&4)!=0)return "left";
        if((pressed&8)!=0)return "right";
        return null;
    }
}
