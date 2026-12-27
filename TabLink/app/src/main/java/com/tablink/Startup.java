package com.tablink;

// One attempt per press. Re-enumeration gives the accessory a second USB identity.
final class Startup {
    static boolean tablet(String model,int smallestDp){
        if(model.startsWith("SM-X"))return true;
        if(model.startsWith("SM-S928"))return false;
        return smallestDp>=600;
    }
    // Manager work is unique with REPLACE semantics. Joining an existing
    // start must not reset its deadline, including after activity recreation.
    static final class ManagerStart {
        static final long WAIT_MS=60000;
        private long deadline;
        boolean pending(long now){return now<deadline;}
        void sent(long now){if(!pending(now))deadline=now+WAIT_MS;}
        void ready(){deadline=0;}
        static boolean onOpen(boolean tablet,boolean extend,boolean enabled,boolean configured){
            return !tablet && extend && enabled && configured;
        }
    }
    static String token(String raw) {
        String v=raw.trim().replaceFirst("(?i)^auth\\s*[:=]\\s*","").trim();
        return v.matches("[A-Za-z0-9]{24}")?v:"";
    }
    static boolean galaxyMobile(int vendor,int product){
        return vendor==0x04e8&&(product==0x6860||product==0x6862||product==0x6865||product==0x6866);
    }
    // UsbPortStatus uses 1 for source / host, 2 for sink / device and 0 for detached.
    static boolean shouldSwap(boolean phoneIsHost,int power,int data,boolean supported){
        return supported && (power==1||power==2) && data==(phoneIsHost?1:2) && (power!=2||data!=2);
    }
    private boolean roleTried;
    private long roleUntil;
    boolean tryRoleOnce(){
        if(roleTried)return false;
        roleTried=true;
        return true;
    }
    void roleRequested(long now,boolean wasHost){
        roleUntil=now+(wasHost?5500:1500);
        status="Requesting USB power from the tablet…";
    }
    boolean settling(long now){return now<roleUntil;}
    enum Step { WAIT, PERMISSION, ALLOW, SWITCH, READY }
    static final int LIMIT=3;
    static final long SWITCH_MS=6000;
    private String asked;
    private int switches;
    private long retryAt, missingSince=-1;
    private String problem;
    private String status="Checking USB…";

    String status(){return status;}
    void switchResult(long now,String error){
        // A negative control result may also mean the device disconnected to change modes.
        retryAt=now+SWITCH_MS;
        problem=error;
        status=switchStatus();
    }
    private String switchStatus(){
        String cause=problem==null?"Waiting for accessory mode":problem;
        return cause+" • attempt "+switches+" of "+LIMIT;
    }
    Step next(String id,boolean accessoryMode,boolean granted,long now){
        if(id==null){
            if(missingSince<0)missingSince=now;
            if(now-missingSince>=2500){
                asked=null;
                switches=0;
                retryAt=0;
            }
            status=switches>0 ? switchStatus() : now-missingSince<5000
                    ? "Looking for the other device. Tap Connect on both."
                    : "No USB data device or TabLink accessory. Unlock both screens. Check USB data mode on the other device.";
            return Step.WAIT;
        }
        missingSince=-1;
        if(!accessoryMode && switches>0 && now<retryAt){
            status=switchStatus();
            return Step.WAIT;
        }
        if(!granted){
            status=accessoryMode?"Allow TabLink access to the USB accessory.":"Allow TabLink to use the connected device.";
            if(id.equals(asked))return Step.ALLOW;
            asked=id;
            return Step.PERMISSION;
        }
        if(accessoryMode){
            status="USB accessory detected";
            return Step.READY;
        }
        if(switches>=LIMIT){
            status=(problem==null?"Device stayed in normal USB mode":problem)
                    +". Unplug for 3 seconds and reconnect. Keep TabLink open on both devices.";
            return Step.WAIT;
        }
        switches++;
        retryAt=now+SWITCH_MS;
        problem=null;
        status="Switching to USB accessory mode • attempt "+switches+" of "+LIMIT;
        return Step.SWITCH;
    }
}
