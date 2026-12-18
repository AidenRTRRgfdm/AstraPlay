package dev.astraplay;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Approach a live End portal from dry ground. The portal itself has no
 * walkable floor, and a filled frame has a nonstandard collision shape. */
final class EndEntry {
    private record Lane(BlockPos edge,Direction out,BlockPos start,List<BlockPos> steps,boolean stairs) {}
    private BlockPos center;
    private Lane lane;
    private int attempt,deadline,retry,next,activeUntil=-1;
    private boolean climbing;
    boolean active(int tick){return tick<=activeUntil;}
    void clear(){center=null;lane=null;activeUntil=-1;retry=attempt=0;}

    private static boolean live(ServerLevel level,BlockPos p){
        return level.isLoaded(p) && level.getBlockState(p).is(Blocks.END_PORTAL);
    }

    // The last position before a dimension change can be above the frame,
    // and old saves may refer to a corner of the portal or the adjacent air.
    static BlockPos find(ServerLevel level,BlockPos hint){
        if(hint==null || level.dimension()!=Level.OVERWORLD)return null;
        BlockPos found=hint;
        if(!live(level,found)){
            found=null;
            for(var p:BlockPos.withinManhattan(hint,3,2,3))
                if(live(level,p)){found=p.immutable();break;}
            if(found==null)return null;
        }
        int x=0,z=0;
        for(var dir:Direction.Plane.HORIZONTAL)
            for(int i=1;i<=2 && live(level,found.relative(dir,i));i++){
                x+=dir.getStepX();z+=dir.getStepZ();
            }
        var mid=found.offset(x/2,0,z/2);
        return live(level,mid)?mid:found;
    }

    static boolean approach(Worker w,BlockPos hint){
        var a=w.bot;
        var world=a.level();
        var e=w.endEntry;
        if(hint==null || world.dimension()!=Level.OVERWORLD)return false;
        if(e.center==null || hint.distSqr(e.center)>20 || !live(world,e.center)){
            e.clear();
            e.center=find(world,hint);
            if(e.center==null)return false;
        }
        w.action="Entering the End";
        if(a.blockPosition().distSqr(e.center)>100){
            e.lane=null;
            if(!w.travel(e.center,5,true))w.nav.reset();
            return true;
        }
        int t=a.tickCount;
        if(a instanceof Avatar actor)actor.crossing();
        if(t>e.activeUntil && w.survey.team!=null)w.survey.team.enterEnd(w,world,e.center);
        e.activeUntil=t+3;
        if(a.isOnPortalCooldown()){w.action="Portal cooldown";return true;}
        var delta=Vec3.atBottomCenterOf(e.center).subtract(a.position());
        double side=Math.max(Math.abs(delta.x),Math.abs(delta.z));
        // Once on the lip, carry on until vanilla actually changes dimension.
        if(side<=2.32 && delta.y<-.65 && Terrain.clear(a,Vec3.atCenterOf(e.center).add(0,1,0))){
            move(w,e.center,false);return true;
        }
        if(e.lane!=null && t>=e.deadline){e.fail(w);}
        if(e.lane==null){
            if(t<e.retry)return true;
            e.lane=e.choose(w);
            if(e.lane==null){
                // A custom flat portal need not have the usual raised frame.
                // Leave its approach to the original movement code.
                e.activeUntil=-1;
                w.action="Looking for End portal steps";
                return false;
            }
            e.climbing=false;e.deadline=t+80;w.nav.reset();
        }
        e.follow(w);
        return true;
    }

    private Lane choose(Worker w){
        var a=w.bot;
        var world=a.level();
        int count=w.bag.count(s->NetherBridge.BLOCKS.contains(s.getItem()));
        int preferred=Math.floorMod(a.getId()+attempt,3)-1;
        double best=Double.MAX_VALUE;
        Lane pick=null;
        for(var out:Direction.Plane.HORIZONTAL)for(int i=-1;i<=1;i++){
            var edge=center.relative(out.getClockWise(),i);
            var frame=edge.relative(out,2);
            if(!live(world,edge.relative(out)) || !world.isLoaded(frame) ||
                    !world.getBlockState(frame).is(Blocks.END_PORTAL_FRAME) ||
                    !Terrain.open(world,frame.above()) || !Terrain.open(world,frame.above(2)))continue;
            Lane path=route(world,edge,out);
            if(path==null || path.steps.size()>count)continue;
            double score=a.position().distanceTo(Vec3.atBottomCenterOf(path.start))+
                    path.steps.size()*2.5+(i==preferred?0:1.7);
            if(score<best){best=score;pick=path;}
        }
        return pick;
    }

    // Scan out from the frame. Prefer the existing landing and stairs, then
    // allow a short staircase on solid ground in a low side aisle. A central
    // silverfish spawner blocks that lane. Never break it or fill the portal.
    private static Lane route(ServerLevel world,BlockPos edge,Direction out){
        var steps=new ArrayList<BlockPos>(3);
        var lip=edge.relative(out,3);
        if(Terrain.floor(world,lip) && world.getFluidState(lip).isEmpty()){
            if(!Terrain.stand(world,lip.above()))return null;
            for(int d=4;d<=6;d++){
                var stair=edge.relative(out,d).above(4-d);
                if(!world.isLoaded(stair) || !world.getBlockState(stair).is(BlockTags.STAIRS) ||
                        !Terrain.open(world,stair.above()) || !Terrain.open(world,stair.above(2)))return null;
            }
            var base=edge.relative(out,7).below(2);
            return Terrain.stand(world,base)?new Lane(edge,out,base,steps,true):null;
        }
        for(int d=3;d<=5;d++){
            var tile=edge.relative(out,d);
            if(!world.isLoaded(tile) || !world.getWorldBorder().isWithinBounds(tile))return null;
            int low=Math.max(-2,3-d);
            for(int y=1;y>=low-1;y--){
                var p=tile.above(y);
                if(Terrain.open(world,p) && world.getFluidState(p).isEmpty())continue;
                if(y>=low || !Terrain.floor(world,p) || !world.getFluidState(p).isEmpty() ||
                        !Terrain.open(world,p.above(3)))return null;
                return new Lane(edge,out,p.above(),steps,false);
            }
            int floor=low-2;
            while(floor>=-2 && world.getBlockState(tile.above(floor)).isAir())floor--;
            var base=tile.above(floor);
            if(!Terrain.floor(world,base) || !world.getFluidState(base).isEmpty())return null;
            for(int y=floor+1;y<low;y++)steps.add(tile.above(y));
        }
        return null;
    }

    private void fail(Worker w){
        lane=null;attempt++;retry=w.bot.tickCount+2;w.nav.reset();
    }

    private void follow(Worker w){
        var a=w.bot;
        var world=a.level();
        if(!climbing){
            var offset=Vec3.atBottomCenterOf(lane.start).subtract(a.position());
            if(offset.horizontalDistance()>.39 || Math.abs(offset.y)>.53){
                w.action="Approaching End portal steps";
                if(!w.nav.go(lane.start,.27))fail(w);
                return;
            }
            if(!a.onGround())return;
            for(var step:lane.steps){
                if(Terrain.floor(world,step) && world.getFluidState(step).isEmpty())continue;
                var item=NetherBridge.material(w.bag);
                if(item==null || !world.getBlockState(step).isAir()){fail(w);return;}
                w.action="Building End portal steps";
                if(!w.hands.place(item,step))fail(w);
                return;
            }
            climbing=true;
            next=lane.start.distManhattan(lane.edge.atY(lane.start.getY()))-1;
        }
        while(next>2 && a.position().subtract(Vec3.atBottomCenterOf(lane.edge.relative(lane.out,next))).horizontalDistance()<.42)
            next--;
        var goal=lane.edge.relative(lane.out,next);
        if(!live(world,lane.edge.relative(lane.out)) || !world.getBlockState(lane.edge.relative(lane.out,2)).is(Blocks.END_PORTAL_FRAME)){
            fail(w);return;
        }
        int top=lane.stairs?Math.min(1,5-next):3-next;
        var feet=goal.above(top);
        if(!Terrain.open(world,feet) || !Terrain.open(world,feet.above()) ||
                next>2 && !Terrain.floor(world,feet.below()) && !world.getBlockState(feet.below()).is(BlockTags.STAIRS)){
            fail(w);return;
        }
        move(w,feet,a.onGround() && feet.getY()-a.getY()>.52);
    }

    private static void move(Worker w,BlockPos p,boolean jump){
        var a=w.bot;
        var goal=Vec3.atBottomCenterOf(p);
        var delta=goal.subtract(a.position());
        Drive.look(a,goal.add(0,1,0));
        Drive.step(a,delta,Math.min(.92,delta.horizontalDistance()*1.8),jump);
    }
}
