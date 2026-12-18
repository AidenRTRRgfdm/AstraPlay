package dev.astraplay;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** A surface crossing. Use normal movement input, with a different initial bearing for each swimmer. */
final class SwimRoute {
    private final Worker w;
    private final ServerPlayer bot;
    private final double bearing;
    private Vec3 course,mark;
    private BlockPos bank,avoid;
    private int planAt,progressAt,turns,entry,lastWet;
    boolean active(){return active;}
    private boolean active;

    SwimRoute(Worker w){
        this.w=w;bot=w.bot;
        bearing=bot.getId()*2.399963229728653;
    }

    void reset(){
        active=false;bank=avoid=null;course=mark=null;turns=entry=planAt=0;
    }

    private static boolean dry(ServerLevel level,BlockPos feet){
        return Terrain.stand(level,feet) && level.getFluidState(feet).isEmpty() &&
                level.getFluidState(feet.above()).isEmpty() && level.getFluidState(feet.below()).isEmpty() &&
                !level.getBlockState(feet.below()).is(net.minecraft.tags.BlockTags.FENCES) &&
                !level.getBlockState(feet.below()).is(net.minecraft.tags.BlockTags.WALLS) &&
                !level.getBlockState(feet).is(Blocks.NETHER_PORTAL);
    }

    // Check the water line, not the bottom of the lake. The first shore on
    // each ray must have a dry floor, space for the body and a clear approach.
    private void plan(ServerLevel level,BlockPos surface,Vec3 desired) {
        bank=null;
        double best=Double.POSITIVE_INFINITY;
        double open=-1;
        double angle=desired==null?bearing+turns*1.9:Math.atan2(desired.z,desired.x);
        for(int i=0;i<16;i++){
            double a=angle+i*Math.PI/8;
            double x=Math.cos(a),z=Math.sin(a);
            double deviation=1-Math.cos(i*Math.PI/8);
            int distance=0;
            for(int d=1;d<=28;d++){
                var p=surface.offset((int)Math.round(x*d),0,(int)Math.round(z*d));
                if(!level.getWorldBorder().isWithinBounds(p) || !Terrain.open(level,p) ||
                        !Terrain.open(level,p.above()))break;
                if(level.getFluidState(p.below()).is(FluidTags.WATER)){
                    distance=d;
                    continue;
                }
                if(!dry(level,p) || avoid!=null && avoid.distSqr(p)<6)break;
                double score=d+deviation*(desired==null?6:22);
                if(score<best){best=score;bank=p;}
                break;
            }
            // Far from shore, keep a steady heading along the clearest stretch.
            double score=distance-deviation*6;
            if(score>open){open=score;course=new Vec3(x,0,z);}
        }
        planAt=bot.tickCount+(bank==null?32:100);
    }

    // Return true only while controlling movement. Leave brief wading,
    // mounted travel and in-reach water interactions to the current job.
    boolean swim(BlockPos goal,boolean mustRise){
        var level=bot.level();
        int now=bot.tickCount;
        // A surface jump can put both feet above water for a few ticks.
        // Keep steering to the bank until we land, even on a bobbing crossing.
        if(bot.isInWater())lastWet=now;
        if(!bot.isInWater() && (!active || bot.onGround() || now-lastWet>12) ||
                bot.isPassenger() || bot.isInLava()){
            if(active && bot.onGround())w.landed();
            reset();return false;
        }
        if(entry==0)entry=now;
        if(!active && !mustRise && now-entry<16)return false;
        if(!active){
            active=true;
            mark=bot.position();progressAt=now;
            planAt=now+Math.floorMod(bot.getId(),7);
            w.hands.stop();w.nav.reset();w.recovery.clear();
        }
        Vec3 desired=null;
        if(goal!=null){
            var diff=Vec3.atBottomCenterOf(goal).subtract(bot.position()).multiply(1,0,1);
            if(diff.lengthSqr()>2.25)desired=diff.normalize();
        }
        if(bot.position().subtract(mark).horizontalDistanceSqr()>1.15 || mustRise && bot.getY()>mark.y+1.0){
            progressAt=now;mark=bot.position();
        }else if(now-progressAt>28){
            // The apparent landing may be fenced off, crowded or behind a current.
            avoid=bank;bank=null;turns++;planAt=now;progressAt=now;
        }
        if(turns>0 && now-progressAt<12)desired=null;
        if(course==null)course=desired==null?new Vec3(Math.cos(bearing),0,Math.sin(bearing)):desired;
        var feet=bot.blockPosition();
        if(!mustRise && now>=planAt){
            var top=feet;
            if(!level.getFluidState(top).is(FluidTags.WATER))top=top.below();
            if(level.getFluidState(top.above()).is(FluidTags.WATER))top=top.above();
            if(level.getFluidState(top).is(FluidTags.WATER))plan(level,top.above(),desired);
        }
        Vec3 move=course;
        if(bank!=null){
            var toward=Vec3.atBottomCenterOf(bank).subtract(bot.position());
            if(toward.horizontalDistanceSqr()>.01)move=toward;
        }
        w.action=mustRise?"Swimming up":bank==null?"Looking for shore":"Swimming to shore";
        Drive.sneak(bot,false);
        Drive.look(bot,bot.getEyePosition().add(move.x,mustRise?move.horizontalDistance()*.85:0,move.z));
        Drive.steer(bot,move,1,true,true);
        Drive.jump(bot,true);
        return true;
    }
}
