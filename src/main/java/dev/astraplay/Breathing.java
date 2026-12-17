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

    Breathing(Worker worker){w=worker;bot=w.bot;}

    boolean check(){
        if(level!=bot.level()){
            level=bot.level();trail.clear();air=null;surfacing=false;nextScan=0;
        }
        int left=bot.getAirSupply();
        if(!bot.isEyeInFluid(FluidTags.WATER)) {
            if(!bot.isInWater() || left>=255) {
                surfacing=false;air=null;
                if(!trail.isEmpty())trail.clear();
                return false;
            }
            if(!surfacing) {
                trail.clear();trail.add(bot.getEyePosition());return false;
            }
            w.action="Catching breath";Drive.jump(bot,true);return true;
        }
        Vec3 eye=bot.getEyePosition();
        if(!surfacing && left>165) {
            if(trail.isEmpty() || trail.getLast().distanceToSqr(eye)>1) {
                trail.addLast(eye);
                if(trail.size()>30)trail.removeFirst();
            }
            return false;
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
