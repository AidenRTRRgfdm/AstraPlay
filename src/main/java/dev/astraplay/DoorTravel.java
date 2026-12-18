package dev.astraplay;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Open only a doorway on the current path. Never press unrelated switches. */
final class DoorTravel {
    private final ServerPlayer bot;
    private int nextUse;
    DoorTravel(ServerPlayer bot){this.bot=bot;}

    static boolean doorway(BlockState state) {
        return state.getBlock() instanceof DoorBlock && state.getValue(DoorBlock.HALF)==DoubleBlockHalf.LOWER ||
                state.getBlock() instanceof FenceGateBlock;
    }

    static boolean walkable(ServerLevel w,BlockPos p) {
        if(!w.isLoaded(p))return false;
        var s=w.getBlockState(p);
        return doorway(s) && Terrain.floor(w,p.below()) &&
                (s.getBlock() instanceof DoorBlock?w.getBlockState(p.above()).is(s.getBlock()):Terrain.open(w,p.above()));
    }

    private boolean use(BlockPos p,BlockState state) {
        if(!bot.isWithinBlockInteractionRange(p,0))return false;
        var w=bot.level();
        var shape=state.getShape(w,p);
        if(shape.isEmpty())return false;
        var aim=shape.bounds().getCenter().add(p.getX(),p.getY(),p.getZ());
        if(aim.distanceTo(bot.getEyePosition())>bot.blockInteractionRange())return false;
        var hit=w.clip(new ClipContext(bot.getEyePosition(),aim,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,bot));
        if(hit.getType()!=HitResult.Type.BLOCK || !hit.getBlockPos().equals(p))return false;
        Drive.look(bot,aim);
        Drive.sneak(bot,false);
        var result=bot.gameMode.useItemOn(bot,w,bot.getMainHandItem(),InteractionHand.MAIN_HAND,hit);
        if(result.consumesAction())bot.swing(InteractionHand.MAIN_HAND,!(bot instanceof Avatar));
        return result.consumesAction();
    }

    private boolean control(BlockPos door,boolean lever) {
        var w=bot.level();
        for(var p:BlockPos.betweenClosed(door.offset(-2,-1,-2),door.offset(2,2,2))) {
            if(!w.isLoaded(p))continue;
            var s=w.getBlockState(p);
            if(!(lever?s.getBlock() instanceof LeverBlock:s.getBlock() instanceof ButtonBlock) ||
                    s.getValue(BlockStateProperties.POWERED))continue;
            // The button/lever must power a door half or its direct neighbour.
            var mount=switch(s.getValue(BlockStateProperties.ATTACH_FACE)) {
                case FLOOR -> Direction.DOWN;
                case CEILING -> Direction.UP;
                case WALL -> s.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite();
            };
            var support=p.relative(mount);
            if(p.distManhattan(door)>1 && p.distManhattan(door.above())>1 &&
                    support.distManhattan(door)>1 && support.distManhattan(door.above())>1)continue;
            if(use(p,s))return true;
        }
        return false;
    }

    void open(BlockPos p) {
        if(bot.tickCount<nextUse || bot.isUsingItem() || !(bot instanceof Avatar a) || a.practice ||
                bot.position().distanceToSqr(Vec3.atBottomCenterOf(p))>7)return;
        var s=bot.level().getBlockState(p);
        if(!doorway(s) || s.getValue(BlockStateProperties.OPEN))return;
        nextUse=bot.tickCount+5;
        if(s.getBlock() instanceof DoorBlock door && !door.type().canOpenByHand()){
            if(!control(p,false))control(p,true);
        } else if(!use(p,s) && s.getBlock() instanceof DoorBlock)use(p.above(),bot.level().getBlockState(p.above()));
    }
}
