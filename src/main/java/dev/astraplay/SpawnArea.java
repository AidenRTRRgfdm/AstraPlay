package dev.astraplay;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A large team must not reuse the same few spots around the leader or create
 * dozens of player connections in a single server tick. Only check loaded ground. */
final class SpawnArea {
    private static final List<BlockPos> OFFSETS=rings();
    private static final int[] HEIGHTS={0,1,-1,2,-2,3,-3,4,-4,5,-5,6,-6};
    private final ServerLevel level;
    private final BlockPos center;
    private int cursor;

    SpawnArea(ServerPlayer at){
        level=at.level();
        center=at.blockPosition().immutable();
    }

    private static List<BlockPos> rings(){
        var offsets=new ArrayList<BlockPos>();
        // Alternate sides. Space the early positions two blocks apart, then
        // try unused columns on rough terrain or under a low ceiling.
        for(int step=2;step>=1;step--)
            for(int r=step==2?4:3;r<=22;r+=step)
                for(int i=0;i<2*r;i+=step) {
                    int t=(i/step%2==0?1:-1)*((i/step+1)/2)*step;
                    if(step==1 && ((r|t)&1)==0)continue;
                    offsets.add(new BlockPos(r,0,t));offsets.add(new BlockPos(-r,0,-t));
                    offsets.add(new BlockPos(-t,0,r));offsets.add(new BlockPos(t,0,-r));
                }
        return List.copyOf(offsets);
    }

    boolean exhausted(){return cursor>=OFFSETS.size();}
    ServerLevel level(){return level;}
    private Vec3 safe(BlockPos base) {
        if(!level.isLoaded(base))return null;
        for(int dy:HEIGHTS) {
            BlockPos p=base.above(dy);
            if(!Terrain.stand(level,p) || !level.getFluidState(p.below()).isEmpty() ||
                    !level.getFluidState(p).isEmpty() || !level.getFluidState(p.above()).isEmpty())continue;
            var feet=Vec3.atBottomCenterOf(p);
            AABB box=new AABB(feet.x-.31,feet.y,feet.z-.31,feet.x+.31,feet.y+1.81,feet.z+.31);
            if(!level.noCollision(box))continue;
            if(!level.getEntitiesOfClass(ServerPlayer.class,box.inflate(.65,0,.65),q->q.isAlive()).isEmpty())return null;
            return feet;
        }
        return null;
    }

    void batch(int remaining,Consumer<Vec3> spawn){
        long deadline=System.nanoTime()+2_500_000L;
        int stop=Math.min(cursor+72,OFFSETS.size()),budget=Math.min(remaining,3);
        while(cursor<stop && budget>0) {
            var pos=safe(center.offset(OFFSETS.get(cursor++)));
            if(pos!=null){spawn.accept(pos);budget--;}
            if(System.nanoTime()>=deadline)break;
        }
    }
}
