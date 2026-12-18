package dev.astraplay;

import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;

/** Save durable goals, never world contents, session entity IDs, paths or absolute tick counts. */
final class TaskState {
    private TaskState() {}

    static int number(CompoundTag tag,String key,int max){
        return Math.clamp(tag.getIntOr(key,0),0,max);
    }
    static void deadline(CompoundTag tag,String key,int now,int end){
        if(end>now)tag.putInt(key,end-now);
    }
    static int until(CompoundTag tag,String key,int now,int max){
        int remaining=number(tag,key,max);
        return remaining>0?now+remaining:0;
    }
    static <E extends Enum<E>> E choice(CompoundTag tag,String key,Class<E> type,E fallback){
        String name=tag.getStringOr(key,"");
        for(E value:type.getEnumConstants())if(value.name().equals(name))return value;
        return fallback;
    }
    static Direction facing(CompoundTag tag){
        Direction d=choice(tag,"Front",Direction.class,null);
        return d!=null && d.getAxis().isHorizontal()?d:null;
    }
    static void put(CompoundTag tag,String key,BlockPos pos){
        if(pos!=null)tag.putLong(key,pos.asLong());
    }
    static BlockPos pos(CompoundTag tag,String key,ServerPlayer bot,int radius){
        BlockPos p=tag.getLong(key).map(BlockPos::of).orElse(null);
        if(p==null || !bot.level().isInWorldBounds(p) || !bot.level().getWorldBorder().isWithinBounds(p))return null;
        return radius>0 && p.distSqr(bot.blockPosition())>(double)radius*radius?null:p;
    }
    // During login the chunk may not be ready. Let the normal job checks verify it later.
    static BlockPos target(CompoundTag tag,String key,ServerPlayer bot,int radius,Predicate<BlockState> check){
        BlockPos p=pos(tag,key,bot,radius);
        return p!=null && bot.level().isLoaded(p) && !check.test(bot.level().getBlockState(p))?null:p;
    }
}
