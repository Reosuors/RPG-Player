package pl.padport.app;

/** A one-way, user-triggered event for canvas inputs that do not summon the Android keyboard. */
final class RenPyApkTextInput {
    private RenPyApkTextInput(){}
    static String command(String text){
        if(text==null||text.isEmpty()||text.length()>64)return null;
        StringBuilder codes=new StringBuilder();
        for(int i=0;i<text.length();){
            int cp=text.codePointAt(i);i+=Character.charCount(cp);
            int kind=Character.getType(cp);
            if(Character.isISOControl(cp)||kind==Character.SURROGATE||kind==Character.FORMAT||kind==Character.LINE_SEPARATOR||kind==Character.PARAGRAPH_SEPARATOR)return null;
            if(codes.length()>0)codes.append(',');codes.append(cp);
        }
        // Only numeric code points can enter the fixed command, not game or user-authored Python.
        return "import pygame_sdl2 as _pp_input; _pp_input.event.post(_pp_input.event.Event(_pp_input.TEXTINPUT, text=''.join(map(chr,["+
            codes+" ])))); result=True";
    }
}
