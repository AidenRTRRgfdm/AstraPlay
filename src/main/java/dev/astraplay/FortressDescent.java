package dev.astraplay;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** One adjacent stair at a time, with a verified landing before the first swing. */
final class FortressDescent {
    private record Step(BlockPos from,BlockPos feet,BlockPos cut,int cuts) {}
    private Step step;
    private final BlockPos[] recent=new BlockPos[3];
    private int last,started;

    private static int distance(BlockPos a,BlockPos b) {
        return Math.abs(a.getX()-b.getX())+Math.abs(a.getZ()-b.getZ());
    }

    private Step inspect(Worker w,BlockPos from,BlockPos side,int bottom) {
        var bot=w.bot;
        var world=bot.level();
        if(!world.isLoaded(side) || !world.getWorldBorder().isWithinBounds(side) ||
                world.getBlockState(side.above(2)).getBlock() instanceof FallingBlock)return null;

        // A thin roof may open above a corridor or a lava ocean. Only accept
        // short, dry drops and never dig out the landing itself.
        var feet=side.below();
        while(!Terrain.floor(world,feet.below())) {
            if(from.getY()-feet.getY()>=3 || !Terrain.open(world,feet.below()))return null;
            feet=feet.below();
        }
        var floor=world.getBlockState(feet.below());
        if(feet.getY()<bottom || !floor.getFluidState().isEmpty() || floor.hasBlockEntity() ||
                floor.is(Blocks.NETHER_BRICK_FENCE) || floor.getBlock() instanceof FallingBlock)return null;

        BlockPos cut=null;
        int cuts=0;
        for(var p=side.above();p.getY()>=feet.getY();p=p.below()) {
            var s=world.getBlockState(p);
            if(!s.getFluidState().isEmpty() || s.is(Blocks.NETHER_PORTAL) || Terrain.danger(s) || s.hasBlockEntity())return null;
            if(Terrain.open(world,p))continue;
            if(!(s.is(BlockTags.BASE_STONE_NETHER) || s.is(Blocks.SOUL_SOIL) || s.is(Blocks.SOUL_SAND) ||
                    s.is(Blocks.NETHER_BRICKS) || s.is(Blocks.NETHER_QUARTZ_ORE) || s.is(Blocks.NETHER_GOLD_ORE)) ||
                    w.hands.unsafe(p))return null;
            // Leave a continuous route for followers, even directly above a
            // spawner where the next step often turns back toward the start.
            for(var old:recent)if(old!=null && old.below().equals(p))return null;
            if(cut==null)cut=p;
            cuts++;
        }
        if(cut!=null) {
            if(w.survey.team!=null && w.survey.team.taken(bot,cut))return null;
            if(!world.getEntitiesOfClass(ServerPlayer.class,new AABB(cut.above()),
                    p->p!=bot && p.isAlive() && !p.isSpectator() && p.onGround()).isEmpty())return null;
        }
        return new Step(from,feet,cut,cuts);
    }

    private Step choose(Worker w,BlockPos here,BlockPos goal,int bottom) {
        Step best=null;
        double cost=Double.POSITIVE_INFINITY;
        for(var dir:Direction.Plane.HORIZONTAL) {
            Step next=inspect(w,here,here.relative(dir),bottom);
            if(next==null)continue;
            double score=distance(next.feet,goal)+next.cuts*.8+(here.getY()-next.feet.getY()-1)*.3;
            if(score<cost){best=next;cost=score;}
        }
        return best;
    }

    boolean tick(Worker w,BlockPos goal) {
        var bot=w.bot;
        var world=bot.level();
        if(goal==null || world.dimension()!=Level.NETHER || !world.isLoaded(goal) || bot.isUsingItem() ||
                bot.isPassenger() || bot.isInLava() || bot.isInWater() || w.bridge.busy() ||
                bot instanceof Avatar a && a.practice)return false;
        var here=BlockPos.containing(bot.getX(),bot.getY()+.15,bot.getZ());
        int now=bot.tickCount;
        if(now-last>5) {
            step=null;
            java.util.Arrays.fill(recent,null);
        }
        last=now;
        if(step!=null && here.equals(step.feet) && bot.onGround()) {
            recent[2]=recent[1];recent[1]=recent[0];recent[0]=step.from;
            step=null;
            w.nav.reset();
        }
        int bottom=goal.getY()+(world.getBlockState(goal).is(Blocks.NETHER_BRICKS)?1:0);
        if(step==null) {
            int depth=here.getY()-bottom;
            if(!bot.onGround() || depth<=0 || distance(here,goal)>Math.max(12,depth+6) ||
                    !Terrain.stand(world,here))return false;
            step=choose(w,here,goal,bottom);
            if(step==null)return false;
            started=now;
        } else {
            var side=step.feet.atY(step.from.getY());
            var check=inspect(w,step.from,side,bottom);
            if(now-started>100 || check==null || !check.feet.equals(step.feet) ||
                    distance(here,side)>1 || bot.getY()<step.feet.getY()-.3 || bot.getY()>step.from.getY()+.3) {
                step=null;return false;
            }
            step=check;
        }
        if(bot instanceof Avatar a)a.crossing();
        if(step.cut!=null) {
            if(!bot.onGround() || !here.equals(step.from) || !w.hands.mine(step.cut)) {
                step=null;return false;
            }
            w.action="Mining fortress stairs";
            return true;
        }
        w.action="Descending fortress stairs";
        var delta=Vec3.atBottomCenterOf(step.feet).subtract(bot.position());
        Drive.look(bot,Vec3.atCenterOf(step.feet).add(0,.7,0));
        var steer=delta.subtract(bot.getDeltaMovement().scale(2));
        if(steer.horizontalDistance()>.06)Drive.steer(bot,steer,Math.min(.64,steer.horizontalDistance()*1.4),false,false);
        return true;
    }
}
