package dev.astraplay;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;

/** Temporarily supply movement to the local character. Restore the exact prior input on release. */
final class PlayerControls extends ClientInput {
    private final LocalPlayer player;
    private final ClientInput original;
    private static PlayerControls current;
    private static boolean heldUse;

    private PlayerControls(LocalPlayer p) {player=p;original=p.input;}

    static void release(Minecraft mc) {
        afterTick(mc);
        if(current!=null) {
            if(current.player.input==current) {
                current.player.input=current.original;
                current.player.setSprinting(false);
            }
            current=null;
        }
    }
    static void afterTick(Minecraft mc) {
        if(heldUse){mc.options.keyUse.setDown(false);heldUse=false;}
    }
    static void update(Minecraft mc) {
        boolean blocked=mc.screen!=null && !(mc.screen instanceof AstraClient.Panel);
        Drive.inMenu(blocked);
        var p=mc.player;
        var f=Drive.frame();
        if(f==null || p==null || !p.getUUID().equals(f.id()) || !AstraPlay.local(mc.getSingleplayerServer())
                || blocked || !p.isAlive() || p.isPassenger()) {
            release(mc);return;
        }
        var o=mc.options;
        boolean tapped=false;
        for(var k:new net.minecraft.client.KeyMapping[]{o.keyUp,o.keyLeft,o.keyDown,o.keyRight,o.keyJump}) {
            while(k.consumeClick())if(current!=null)tapped=true;
        }
        if(tapped || o.keyUp.isDown() || o.keyLeft.isDown() || o.keyDown.isDown() || o.keyRight.isDown()
                || o.keyAttack.isDown() || o.keyUse.isDown() || o.keyJump.isDown()) {
            Drive.handOff();release(mc);return;
        }
        if(current==null || current.player!=p || p.input!=current) {
            release(mc);
            current=new PlayerControls(p);p.input=current;
        }
        current.aim(f);
        if(p.getInventory().getSelectedSlot()!=f.slot())p.getInventory().setSelectedSlot(f.slot());
        // Vanilla releases an eating, drawing or blocking hand when Use isn't held.
        if(p.isUsingItem() && f.using()){o.keyUse.setDown(true);heldUse=true;}
    }
    private void aim(Drive.Frame f) {
        player.setYRot(f.yaw());player.setXRot(f.pitch());player.setYHeadRot(f.yaw());
    }
    @Override public void tick() {
        var f=Drive.frame();
        if(f==null || !player.getUUID().equals(f.id())) {
            keyPresses=Input.EMPTY;moveVector=Vec2.ZERO;return;
        }
        aim(f);
        float l=f.left(),z=f.forward();
        keyPresses=new Input(z>0.05,z< -0.05,l>0.05,l< -0.05,f.jump(),f.sneak(),f.sprint());
        moveVector=new Vec2(l,z);
        if(!f.sprint())player.setSprinting(false);
    }
}
