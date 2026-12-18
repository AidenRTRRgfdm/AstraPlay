package dev.astraplay;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.phys.Vec3;

/** The bottom row of a lit frame. Each teammate walks in and uses the normal portal timer. */
record PortalTransit(ServerLevel world,BlockPos first,Direction across,int width) {
    CompoundTag saveGate() {
        var tag=new CompoundTag();
        tag.store("world",Level.RESOURCE_KEY_CODEC,world.dimension());
        tag.putLong("first",first.asLong());
        tag.putString("across",across.name());
        tag.putInt("width",width);
        return tag;
    }
    static PortalTransit loadGate(MinecraftServer server,CompoundTag tag) {
        if(tag.isEmpty())return null;
        var level=tag.read("world",Level.RESOURCE_KEY_CODEC).map(server::getLevel).orElse(null);
        var pos=tag.getLong("first").map(BlockPos::of).orElse(null);
        var along=TaskState.choice(tag,"across",Direction.class,null);
        int width=tag.getIntOr("width",0);
        if(level==null || pos==null || !level.isInWorldBounds(pos) ||
                (along!=Direction.EAST && along!=Direction.SOUTH) || width<1 || width>21)return null;
        // Chunks can still be loading when the team rejoins. Check the blocks on approach.
        return new PortalTransit(level,pos,along,width);
    }

    static boolean lit(ServerLevel w,BlockPos p) {
        return w.isLoaded(p) && w.getBlockState(p).is(Blocks.NETHER_PORTAL);
    }

    static PortalTransit at(ServerLevel w,BlockPos p) {
        if(!lit(w,p))return null;
        var axis=w.getBlockState(p).getValue(NetherPortalBlock.AXIS);
        Direction along=axis==Direction.Axis.X?Direction.EAST:Direction.SOUTH;
        for(int i=1;i<21 && lit(w,p.below());i++)p=p.below();
        for(int i=1;i<21 && lit(w,p.relative(along.getOpposite()));i++)p=p.relative(along.getOpposite());
        int width=1;
        while(width<21 && lit(w,p.relative(along,width)))width++;
        return new PortalTransit(w,p.immutable(),along,width);
    }
    static PortalTransit near(ServerLevel w,BlockPos pos) {
        for(var p:BlockPos.withinManhattan(pos,2,2,2)) {
            var route=at(w,p);
            if(route!=null)return route;
        }
        return null;
    }
    BlockPos entry(int slot) {return first.relative(across,Math.floorMod(slot,width));}

    static void approach(Worker w,BlockPos door,boolean mayDig) {
        var actor=w.bot;
        var feet=Vec3.atBottomCenterOf(door);
        var delta=feet.subtract(actor.position());
        w.action="Entering Nether portal";
        if(delta.lengthSqr()<9 && actor instanceof Avatar a)a.crossing();
        if(lit(actor.level(),actor.blockPosition())) {
            // Stop walking before momentum takes us out the other side.
            Drive.idle(actor);
            w.action="Inside Nether portal";
            return;
        }
        if(delta.horizontalDistance()<1.8 && Math.abs(delta.y)<1.6 &&
                Terrain.clear(actor,feet.add(0,1,0))) {
            Drive.look(actor,feet.add(0,1,0));
            Drive.steer(actor,delta,Math.clamp(delta.horizontalDistance()*1.4,.2,.78),
                    false,delta.y>.48 || actor.horizontalCollision);
        } else if(!w.travel(door,.22,mayDig))w.nav.reset();
    }
    // Fan out on whichever side has a safe landing. Check each step of
    // the short path so an open square across a pit cannot lure a bot off.
    static BlockPos exit(Avatar bot,int slot) {
        ServerLevel w=bot.level();
        var door=near(w,bot.blockPosition());
        if(door==null)return null;
        var side=door.across.getClockWise();
        if((slot&1)!=0)side=side.getOpposite();
        for(int i=0;i<2;i++,side=side.getOpposite()) {
            var p=bot.blockPosition();
            BlockPos best=null;
            int distance=2+(slot/2)%4;
            for(int j=0;j<distance;j++) {
                p=Terrain.landing(w,p.relative(side),1);
                if(p==null || !w.getFluidState(p).isEmpty() || !w.getFluidState(p.below()).isEmpty()
                        || lit(w,p))break;
                best=p;
            }
            if(best!=null)return best;
        }
        return null;
    }
}
