package dev.astraplay;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** When the same task stalls, first try a new approach, then pick another target.
 * Normal slow breaks, smelting, eating and waiting for the start never time out. */
final class Recovery {
    private final Worker w;
    private final ServerPlayer bot;
    private int lastCheck=-10000,anchorAt,progressAt,blocks,stock,lastHit,attempts,until;
    private Vec3 anchor;
    private BlockPos waypoint,dig;
    private float crack;
    int reroutes;
    Recovery(Worker worker){w=worker;bot=w.bot;}
    void clear(){lastCheck=-10000;waypoint=null;until=0;}
    private int localProgress() {
        // Teammates can change all 36 slots while this miner is blocked.
        if(bot instanceof Avatar actor && actor.shared!=null)return actor.pickups;
        int value=0;
        for(ItemStack item:w.bag.inv.getNonEquipmentItems())if(!item.isEmpty())
            value+=item.getCount()*(1+item.getItem().hashCode());
        return value;
    }
    boolean check(Runner runner,boolean digAllowed){
        int t=bot.tickCount;
        if(w.boat.riding() || w.bridge.busy()){clear();return false;}
        if(until>t && waypoint!=null){
            if(Vec3.atBottomCenterOf(waypoint).distanceToSqr(bot.position())>.25){
                w.action="Unsticking • new approach";
                if(w.nav.go(waypoint,.5))return true;
            }
            waypoint=null;w.nav.reset();
        }
        if(t-lastCheck<10)return false;
        boolean fresh=t-lastCheck>50 || anchor==null;
        lastCheck=t;
        int bag=localProgress();
        float progress=w.hands.progress();
        boolean breaking=w.hands.digging!=null && w.hands.digging.equals(dig) && progress>crack;
        dig=w.hands.digging;crack=progress;
        boolean normal=bot.isUsingItem() || breaking || runner!=null && runner.fire.busy() ||
            w.action.startsWith("Waiting for blazes") ||
            w.action.startsWith("Cooling lava") || w.action.equals("Standing by") || w.action.equals("Guarding");
        if(fresh || normal || blocks!=w.hands.mined || lastHit!=w.combat.hits || stock!=bag) {
            anchor=bot.position();anchorAt=progressAt=t;stock=bag;blocks=w.hands.mined;
            lastHit=w.combat.hits;attempts=0;return false;
        }
        // A jump into a wall is not a step up. Wait for a real landing.
        var displacement=bot.position().subtract(anchor);
        if(displacement.horizontalDistanceSqr()>3.3 ||
                (bot.onGround() || bot.isInWater()) && Math.abs(displacement.y)>1.8){
            anchor=bot.position();anchorAt=t;
        }
        // Extended circling without obtaining anything should also invalidate a route.
        if(t-anchorAt<(digAllowed?60:100) && (t-progressAt<620 || !digAllowed))return false;
        boolean persistent=t-progressAt>185 || attempts>0;
        attempts++;reroutes++;
        anchorAt=t;anchor=bot.position();
        if(t-progressAt>=620)progressAt=t;
        w.replan(persistent);
        if(runner!=null)runner.replan(persistent);
        var at=bot.blockPosition();
        int phase=bot.getId()+attempts*3;
        waypoint=null;
        for(int d=3;d>0 && waypoint==null;d--)for(int j=0;j<8;j++){
            double a=(phase+j)*Math.PI/4;
            var q=at.offset((int)Math.round(Math.sin(a)*d),0,(int)Math.round(Math.cos(a)*d));
            var safe=Terrain.landing(bot.level(),q,1);
            if(safe==null || safe.equals(at) || !bot.level().noCollision(bot,bot.getBoundingBox().move(
                Vec3.atBottomCenterOf(safe).subtract(bot.position()))))continue;
            if(!Terrain.clear(bot,Vec3.atBottomCenterOf(safe).add(0,1,0)))continue;
            waypoint=safe;break;
        }
        if(waypoint!=null)until=t+24;
        w.action=persistent?"Stuck • changing target":"Stuck • rerouting";
        AstraPlay.note((bot instanceof Avatar?bot.getPlainTextName():"You")+" • "+w.action);
        if(waypoint!=null){w.nav.go(waypoint,.5);return true;}
        if(digAllowed && persistent){
            var dir=net.minecraft.core.Direction.from2DDataValue(phase&3);
            if(w.excavate(at.relative(dir,3).above()))return true;
        }
        return false;
    }
}
