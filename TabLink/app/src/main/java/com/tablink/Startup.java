package com.tablink;

// One attempt per press. Re-enumeration gives the accessory a second USB identity.
final class Startup {
    static boolean tablet(String model,int smallestDp){
        if(model.startsWith("SM-X"))return true;
        if(model.startsWith("SM-S928"))return false;
        return smallestDp>=600;
    }
    enum Step { WAIT, PERMISSION, ALLOW, SWITCH, READY }
    private String asked;
    private boolean switched;
    Step next(String id,boolean accessoryMode,boolean granted){
        if(id==null)return Step.WAIT;
        if(switched&&!accessoryMode)return Step.WAIT;
        if(!granted){
            if(id.equals(asked))return Step.ALLOW;
            asked=id;
            return Step.PERMISSION;
        }
        if(accessoryMode)return Step.READY;
        switched=true;
        return Step.SWITCH;
    }
}
