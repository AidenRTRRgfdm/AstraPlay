package dev.astraplay;

import java.util.ArrayDeque;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.phys.Vec3;

/** Find air before committing to another underwater break. */
final class Breathing {
    private final Worker w;
    private final ServerPlayer bot;
    private final ArrayDeque<Vec3> trail=new ArrayDeque<>();
    private ServerLevel level;
    private Vec3 air;
    private int nextScan;
    private boolean surfacing;

    private final SwimRoute route;
    private int submerged;
    private BlockPos course;

    Breathing(Worker worker){w=worker;bot=w.bot;route=new SwimRoute(w);}

    boolean check(BlockPos goal){
        if(level!=bot.level()){
            level=bot.level();trail.clear();air=null;surfacing=false;nextScan=submerged=0;route.reset();
        }
        int left=bot.getAirSupply();
        if(!bot.isInWater() || bot.isPassenger() || bot.isInLava()){
            course=null;surfacing=false;air=null;submerged=0;
            if(!trail.isEmpty())trail.clear();
            return route.swim(null,false);
        }
        if(goal!=null)course=goal;
        if(!bot.isEyeInFluid(FluidTags.WATER)){
            submerged=0;
            if(surfacing && left<255){
                w.action="Catching breath";Drive.jump(bot,true);return true;
            }
            boolean pocket=air!=null && !Terrain.open(level,BlockPos.containing(bot.getEyePosition()).above());
            surfacing=false;air=null;
            if(!trail.isEmpty())trail.clear();
            if(pocket){route.reset();return false;}
            return route.swim(course,false);
        }
        Vec3 eye=bot.getEyePosition();
        if(submerged==0)submerged=bot.tickCount;
        // Water Breathing keeps the air gauge full even in a deep lake.
        // Don't let a stale tunnel or pickup hold the swimmer on the bottom.
        if(!route.active() && !surfacing && left>195 && bot.tickCount-submerged<5) {
            if(trail.isEmpty() || trail.getLast().distanceToSqr(eye)>1) {
                trail.addLast(eye);
                if(trail.size()>30)trail.removeFirst();
            }
            return false;
        }
        var columnTop=BlockPos.containing(eye);
        boolean clearAbove=true;
        for(int i=1;i<=8;i++){
            var p=columnTop.above(i);
            if(!Terrain.open(level,p)){clearAbove=false;break;}
            if(!level.getFluidState(p).is(FluidTags.WATER))break;
        }
        if(clearAbove && air==null) {
            surfacing=true;
            return route.swim(course,true);
        }
        if(!surfacing) {
            surfacing=true;w.hands.stop();w.nav.reset();w.recovery.clear();
            nextScan=0;air=null;
        }
        w.action="Swimming to air";
        if(bot.tickCount>=nextScan){
            nextScan=bot.tickCount+10;
            air=null;
            double low=Double.POSITIVE_INFINITY;
            for(BlockPos p:BlockPos.withinManhattan(BlockPos.containing(eye),5,6,5)){
                if(p.getY()<eye.y-1.4 || !Terrain.open(level,p) || !level.getFluidState(p).isEmpty() ||
                    !Terrain.open(level,p.below()))continue;
                var center=Vec3.atCenterOf(p);
                double cost=eye.distanceToSqr(center);
                if(cost>=low)continue;
                if(!Terrain.clear(bot,center)) {
                    // Under a ceiling the surface can be hidden behind a lip.
                    // Swim horizontally to the clear column before rising.
                    var across=new Vec3(center.x,eye.y,center.z);
                    var column=BlockPos.containing(across);
                    if(column.getY()>p.getY() || !Terrain.clear(bot,across))continue;
                    boolean open=true;
                    for(int i=0;i<p.getY()-column.getY();i++){
                        if(!Terrain.open(level,column.above(i))){open=false;break;}
                    }
                    if(!open)continue;
                }
                air=center;low=cost;
                if(low<2)break;
            }
        }
        Vec3 aim=air;
        if(aim==null){
            while(!trail.isEmpty() && trail.getLast().distanceToSqr(eye)<.95)trail.removeLast();
            aim=trail.peekLast();
        }
        if(aim!=null){
            var d=aim.subtract(eye);
            Drive.look(bot,aim);Drive.steer(bot,d,Math.min(1,d.horizontalDistance()*2),false,true);
            if(d.y<-.8 && air==null && left>70){Drive.jump(bot,false);Drive.sneak(bot,true);}
        } else Drive.jump(bot,true);
        return true;
    }
}
