package dev.astraplay;

import net.minecraft.server.level.ServerPlayer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class Terrain {
    private Terrain() {}

    static boolean danger(BlockState s) {
        return s.getFluidState().is(FluidTags.LAVA) || s.is(Blocks.FIRE) || s.is(Blocks.SOUL_FIRE)
            || s.is(Blocks.CACTUS) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.POWDER_SNOW)
            || s.is(Blocks.CAMPFIRE) || s.is(Blocks.SOUL_CAMPFIRE) || s.is(Blocks.SWEET_BERRY_BUSH)
            || s.is(Blocks.COBWEB) || s.is(Blocks.WITHER_ROSE);
    }

    // Check the fall path of a fresh drop. Stay in the loaded target column.
    // A solid shelf over a lava lake is safe. An air gap over it is not.
    static boolean burnsBelow(ServerLevel w, BlockPos p) {
        var q=p.mutable();
        while(q.getY()>w.getMinY()) {
            q.move(Direction.DOWN);
            var state=w.getBlockState(q);
            if(state.isAir())continue;
            if(state.getFluidState().is(FluidTags.LAVA) || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE))return true;
            if(state.getFluidState().is(FluidTags.WATER) || !state.getCollisionShape(w,q).isEmpty())return false;
        }
        return false;
    }

    static boolean open(ServerLevel w, BlockPos p) {
        if (!w.isInWorldBounds(p) || !w.isLoaded(p)) return false;
        BlockState s = w.getBlockState(p);
        return s.isAir() || (!danger(s) && s.getCollisionShape(w,p).isEmpty());
    }

    static boolean floor(ServerLevel w, BlockPos p) {
        if (!w.isInWorldBounds(p) || !w.isLoaded(p)) return false;
        BlockState s = w.getBlockState(p);
        return !danger(s) && (s.isFaceSturdy(w,p,Direction.UP) || s.is(Blocks.DIRT_PATH)
            || s.is(Blocks.FARMLAND) || s.getFluidState().is(FluidTags.WATER));
    }

    static boolean stand(ServerLevel w, BlockPos p) {
        return stand(w,p,false);
    }

    // A leaf has no sturdy upper face, but the player can walk on its
    // collision box. Never use this exception for spawning or construction.
    static boolean walkable(ServerLevel w,BlockPos p){return stand(w,p,true);}

    private static boolean stand(ServerLevel w,BlockPos p,boolean walking){
        if(!w.getWorldBorder().isWithinBounds(p) || !open(w,p) || !open(w,p.above()))return false;
        var below=p.below();
        if(floor(w,below) || w.getFluidState(p).is(FluidTags.WATER))return true;
        if(!walking || !w.isInWorldBounds(below))return false;
        var surface=w.getBlockState(below);
        return surface.is(BlockTags.LEAVES) && surface.isCollisionShapeFullBlock(w,below) && !danger(surface);
    }

    static BlockPos landing(ServerLevel w, BlockPos p, int maxFall) {
        return landing(w,p,maxFall,false);
    }

    static BlockPos landing(ServerLevel w,BlockPos p,int maxFall,boolean walking){
        if (!open(w,p)) return stand(w,p.above(),walking) ? p.above() : null;
        for (int i=0;i<=maxFall;i++) {
            BlockPos q = p.below(i);
            if (stand(w,q,walking)) return q;
            if (!open(w,q)) break;
        }
        return null;
    }

    static BlockHitResult ray(ServerPlayer bot, Vec3 end) {
        return bot.level().clip(new ClipContext(bot.getEyePosition(),end,ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,bot));
    }

    static BlockHitResult see(ServerPlayer bot, BlockPos p) {
        if (!bot.isWithinBlockInteractionRange(p,0)) return null;
        Vec3 center = Vec3.atCenterOf(p);
        for (int i=0; i<7; i++) {
            Vec3 to = i==0 ? center : center.relative(Direction.from3DDataValue(i-1),0.47);
            BlockHitResult hit = ray(bot,to);
            if (hit.getType()==HitResult.Type.BLOCK && hit.getBlockPos().equals(p)
                    && hit.getLocation().distanceTo(bot.getEyePosition()) <= bot.blockInteractionRange()+0.001) return hit;
        }
        return null;
    }

    static boolean clear(ServerPlayer bot, Vec3 point) {
        BlockHitResult hit = ray(bot, point);
        return hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceToSqr(point) < 0.01;
    }
}
