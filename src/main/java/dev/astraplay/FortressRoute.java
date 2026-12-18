package dev.astraplay;

import java.util.ArrayDeque;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;

/** One native structure search per party and region. Only the destination is shared. */
final class FortressRoute {
    private record Search(BlockPos origin,BlockPos target,long expires) {}
    private final ArrayDeque<Search> recent=new ArrayDeque<>();
    private ServerLevel world;
    private long nextSearch;
    private int lookups;

    // Manhunt runners have a common supply link but no Crew.
    static FortressRoute forRunner(Worker w){
        if(w.survey.team!=null)return w.survey.team.fortresses;
        return w.bag.link!=null?w.bag.link.fortresses:new FortressRoute();
    }

    int lookups(){return lookups;}
    private static long horizontal(BlockPos a,BlockPos b){
        long dx=a.getX()-b.getX(),dz=a.getZ()-b.getZ();
        return dx*dx+dz*dz;
    }

    BlockPos locate(ServerLevel level,BlockPos origin){
        if(!level.structureManager().shouldGenerateStructures())return null;
        return locateGenerated(level,origin);
    }

    // Also exercised with an explicitly generated fortress in the GameTest Nether.
    BlockPos locateGenerated(ServerLevel level,BlockPos origin){
        if(level.dimension()!=Level.NETHER || !level.getWorldBorder().isWithinBounds(origin))return null;
        long now=level.getGameTime();
        if(world!=level){world=level;recent.clear();nextSearch=now;}
        while(!recent.isEmpty() && recent.getFirst().expires()<=now)recent.removeFirst();
        for(var search:recent)if(horizontal(origin,search.origin())<=256L*256){
            var hit=search.target();
            if(hit==null || level.getWorldBorder().isWithinBounds(hit))return hit;
        }
        // Distant teams may enter through different portals on the same tick.
        if(now<nextSearch)return null;
        nextSearch=now+20;
        var holder=level.registryAccess().lookupOrThrow(Registries.STRUCTURE).get(BuiltinStructures.FORTRESS);
        BlockPos target=null;
        if(holder.isPresent()){
            lookups++;
            // Random-spread placements search in rings of structure regions.
            // A small radius bounds generation work even on a world with no starts.
            var hit=level.getChunkSource().getGenerator().findNearestMapStructure(
                    level,HolderSet.direct(holder.get()),origin,3,false);
            if(hit!=null && level.getWorldBorder().isWithinBounds(hit.getFirst()))
                target=height(level,hit.getFirst(),holder.get().value());
        }
        if(recent.size()>=8)recent.removeFirst();
        recent.addLast(new Search(origin.immutable(),target,now+2400));
        return target;
    }

    private static BlockPos height(ServerLevel level,BlockPos position,Structure fortress){
        // /locate supplies a column, often at y=0. Never load distant terrain
        // to inspect it. Use a loaded bridge crossing if one is available.
        int y=64;
        var chunk=level.getChunkSource().getChunkNow(position.getX()>>4,position.getZ()>>4);
        if(chunk!=null){
            var start=chunk.getStartForStructure(fortress);
            if(start!=null && start.isValid()){
                var bounds=start.getPieces().isEmpty()?start.getBoundingBox():start.getPieces().getFirst().getBoundingBox();
                y=bounds.getCenter().getY();
            }
        }
        return position.atY(Math.clamp(y,40,100));
    }

    BlockPos waypoint(ServerPlayer bot,BlockPos target){
        var level=bot.level();
        if(level.dimension()!=Level.NETHER || !level.getWorldBorder().isWithinBounds(target))return null;
        var here=bot.blockPosition();
        // Follow the current walkable layer on long crossings. Actual fort
        // blocks and spawners override the estimate as the chunks come into view.
        int y=Math.clamp(here.getY(),40,110);
        if(horizontal(here,target)<80L*80){
            var holder=level.registryAccess().lookupOrThrow(Registries.STRUCTURE).get(BuiltinStructures.FORTRESS);
            y=holder.isPresent()?height(level,target,holder.get().value()).getY():Math.clamp(target.getY(),40,100);
        }
        // Permute consecutive entity IDs around the search column, spreading
        // large groups across a 21-block square instead of one destination.
        int lane=Math.floorMod(bot.getId()*37,121);
        var center=target.atY(y);
        var point=center.offset(2*(lane%11-5),0,2*(lane/11-5));
        return level.getWorldBorder().isWithinBounds(point)?point:center;
    }
}
