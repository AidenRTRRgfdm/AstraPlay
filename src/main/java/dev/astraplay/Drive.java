package dev.astraplay;

import java.util.UUID;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * The integrated server and its own client share a VM. A short-lived, immutable input
 * sample can only address the player who opted in on this machine. Nothing is sent to
 * other computers and the bot never touches OS input or the clipboard.
 */
public final class Drive {
    public record Frame(UUID id,float yaw,float pitch,float left,float forward,boolean jump,
                        boolean sneak,boolean sprint,boolean using,int slot,long stamped) {}
    private static volatile Frame latest;
    private static volatile boolean screen, stop, release;
    private static ServerPlayer pilot;
    private static float left, forward, yaw, pitch;
    private static boolean jumping, sneaking, sprinting;
    private static int selected;

    private Drive() {}
    public static Frame frame() {
        Frame f=latest;
        return f==null || screen || release || stop || System.nanoTime()-f.stamped()>650_000_000L ? null : f;
    }
    public static void inMenu(boolean open) {screen=open;}
    public static void takeBack() {stop=true;latest=null;}
    static boolean stopped(){return stop;}
    static void handOff(){release=true;latest=null;}
    static boolean released(){return release;}
    static boolean suspended(){return screen;}
    static void connect(ServerPlayer player) {
        stop=release=false; latest=null; pilot=player;
        if(player==null)return;
        selected=player.getInventory().getSelectedSlot();
        yaw=player.getYRot();pitch=player.getXRot();
        idle(player);
    }
    static void disconnect() {
        latest=null;pilot=null;stop=release=false;
    }
    static void publish(boolean enabled) {
        if(pilot==null || !enabled || stop || screen) {latest=null;return;}
        int slot=pilot.getInventory().getSelectedSlot();
        if(slot!=selected) {
            pilot.connection.send(new ClientboundSetHeldSlotPacket(slot));
            selected=slot;
        }
        latest=new Frame(pilot.getUUID(),yaw,pitch,left,forward,jumping,sneaking,sprinting,
                pilot.isUsingItem(),slot,System.nanoTime());
    }
    static void idle(ServerPlayer p) {
        if(p instanceof Avatar bot) {bot.idle();return;}
        if(p!=pilot)return;
        left=forward=0;
        jumping=p.isInWater() || p.isInLava();sneaking=sprinting=false;
    }
    static void jump(ServerPlayer p,boolean value) {
        if(p==pilot)jumping=value;
        else if(p instanceof Avatar)p.setJumping(value);
    }
    static void sneak(ServerPlayer p,boolean value) {
        if(p==pilot)sneaking=value;
        if(p==pilot || p instanceof Avatar)p.setShiftKeyDown(value);
    }
    static void submerge(ServerPlayer p) {
        if(!p.isInWater() || p.getAirSupply()<110)return;
        jump(p,false);sneak(p,true);
    }
    static void look(ServerPlayer p,Vec3 target) {
        if(p instanceof Avatar bot) {bot.look(target);return;}
        if(p!=pilot)return;
        Vec3 d=target.subtract(p.getEyePosition());
        if(d.horizontalDistanceSqr()>1.0e-6)yaw=(float)Math.toDegrees(Math.atan2(-d.x,d.z));
        pitch=(float)-Math.toDegrees(Math.atan2(d.y,d.horizontalDistance()));
        p.setYRot(yaw);p.setXRot(pitch);p.setYHeadRot(yaw);
    }
    // Short steps must remain controllable at high Speed levels. Reduce
    // movement input only, leaving attributes and combat movement alone.
    static void step(ServerPlayer p,Vec3 direction,double power,boolean jump) {
        if(!p.isInWater() && !p.isInLava()) {
            double speed=p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
            if(speed>.12)power*=.12/speed;
        }
        steer(p,direction,power,false,jump);
    }

    static void steer(ServerPlayer p,Vec3 direction,double power,boolean sprint,boolean jump) {
        if(p instanceof Avatar bot){bot.steer(direction,power,sprint,jump);return;}
        if(p!=pilot)return;
        double length=direction.horizontalDistance();
        if(length<0.0001)return;
        double rad=Math.toRadians(yaw),scale=Math.clamp(power,0.0,1.0)/length;
        left=(float)((direction.x*Math.cos(rad)+direction.z*Math.sin(rad))*scale);
        forward=(float)((direction.z*Math.cos(rad)-direction.x*Math.sin(rad))*scale);
        sprinting=sprint && forward>0.72 && p.getFoodData().getFoodLevel()>6 && !p.isUsingItem();
        jumping=jump || p.isInWater() || p.isInLava();
    }
}
