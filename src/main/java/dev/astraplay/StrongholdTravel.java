package dev.astraplay;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.level.Level;

/** Follow one long-distance heading in short, stable steps. Only the final
 * destination survives a reload. The next step depends on the local terrain. */
final class StrongholdTravel {
    static final class Search {
        private ServerLevel world;
        private BlockPos origin,found;
        private long expires;

        BlockPos locate(ServerLevel level,BlockPos here,Runnable throwEye) {
            if(level.dimension()!=Level.OVERWORLD)return null;
            if(level==world && level.getGameTime()<expires && here.distSqr(origin)<256*256 &&
                    (found==null || level.getWorldBorder().isWithinBounds(found)))return found;
            throwEye.run();
            world=level;origin=here.immutable();
            found=level.findNearestMapStructure(StructureTags.EYE_OF_ENDER_LOCATED,here,100,false);
            if(found!=null && !level.getWorldBorder().isWithinBounds(found))found=null;
            expires=level.getGameTime()+1200;
            return found;
        }
    }

    private BlockPos origin,step;
    private int changed,exploreUntil,attempt;
    private double best;
    private boolean cutting;
    void clear(){origin=step=null;attempt=exploreUntil=0;cutting=false;}
    void retry(){step=null;attempt++;exploreUntil=0;cutting=false;}

    private BlockPos next(Worker w,BlockPos here,BlockPos goal){
        if(origin==null)origin=here;
        double dx=goal.getX()-origin.getX(),dz=goal.getZ()-origin.getZ();
        double length=Math.max(1,Math.hypot(dx,dz));
        dx/=length;dz/=length;
        // Keep each lane close to the original line, even after hundreds
        // of steps. Heading off at a fixed angle would scatter the team.
        double lateral=(here.getZ()-origin.getZ())*dx-(here.getX()-origin.getX())*dz;
        int lane=w.survey.team==null?0:Math.floorMod(w.bot.getId()*5+attempt*3,11)-5;
        double shift=Math.clamp(lane-lateral,-4.0,4.0);
        int rise=here.getY()<40?Math.min(3,40-here.getY()):0;
        for(int span=12;span>=3;span/=2) {
            var point=here.offset((int)Math.round(span*dx-shift*dz),rise,(int)Math.round(span*dz+shift*dx));
            if(w.bot.level().isLoaded(point) && w.bot.level().getWorldBorder().isWithinBounds(point))return point;
        }
        return null;
    }

    void tick(Worker w,BlockPos goal) {
        var a=w.bot;
        var here=a.blockPosition();
        int now=a.tickCount;
        if(a instanceof Avatar actor && w.survey.team!=null && w.survey.team.crowded(w))actor.crossing();
        if(now<exploreUntil){w.action="Detouring to stronghold";w.explore();return;}
        if(w.bridge.busy() && step!=null && w.bridge.tryStronghold(step))return;
        // Height is a preference for climbing out of caves. On a flat
        // shelf, advance the heading once we reach its X/Z column.
        if(step==null || here.distSqr(step.atY(here.getY()))<=5 || here.distSqr(step)>24*24){
            step=next(w,here,goal);
            if(step==null){w.explore();return;}
            best=here.distSqr(step);changed=now;cutting=false;
            w.nav.reset();
        }
        // Repeated jumps against the same ledge must not restart the timer.
        double distance=here.distSqr(step);
        if((a.onGround() && distance<best) || w.hands.digging!=null){
            best=Math.min(best,distance);changed=now;
        }
        if(!cutting && now-changed<20 && w.nav.go(step,1.8))return;
        if(w.bridge.tryStronghold(step))return;
        // Commit to the cut even after the first block breaks. Replanning
        // every tick used to swing the bot back toward the blocked path.
        if(!a.onGround() && !a.isInWater()){
            if(cutting)w.excavate(step);
            return;
        }
        if(now-changed<56 && w.excavate(step)){
            cutting=true;w.action="Digging toward stronghold";return;
        }
        retry();w.nav.reset();exploreUntil=now+24;
        w.action="Detouring to stronghold";w.explore();
    }
}
