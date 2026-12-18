package dev.astraplay;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Leave the vanilla End arrival pad along one supported lane. Later arrivals
 * reuse each real block as soon as it exists. Never assume the next tile is safe. */
final class EndLanding {
    private static final BlockPos PAD=ServerLevel.END_SPAWN_POINT.below(2);
    private static final List<Item> FILL=List.of(Items.COBBLESTONE,Items.COBBLED_DEEPSLATE,Items.END_STONE,
        Items.NETHERRACK,Items.NETHER_BRICKS,Items.DIRT,Items.STONE,Items.BLACKSTONE,Items.GRANITE,Items.ANDESITE,Items.DIORITE);
    private BlockPos support;
    private int start,clearAt;
    private BlockPos spread;

    static boolean arriving(Avatar a){
        return !a.practice && a.level().dimension()==Level.END && Math.abs(a.getX()-PAD.getX()-.5)<3.5 &&
            Math.abs(a.getZ()-PAD.getZ()-.5)<3.5 && Math.abs(a.getY()-PAD.getY()-1)<3;
    }
    boolean active(){return support!=null;}
    private static boolean floor(ServerLevel world,BlockPos p){
        return Terrain.floor(world,p) && world.getFluidState(p).isEmpty();
    }
    private static boolean wide(ServerLevel world,BlockPos p){
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)
            if(!floor(world,p.offset(x,0,z)))return false;
        return true;
    }
    boolean tick(Worker w){
        if(!(w.bot instanceof Avatar a) || a.level().dimension()!=Level.END || a.practice || a.isPassenger()){
            support=null;return false;
        }
        var level=a.level();
        if(support==null){
            if(!arriving(a) || !level.getBlockState(PAD).is(Blocks.OBSIDIAN))return false;
            support=PAD;
            start=a.tickCount+(a.helper?Math.floorMod(a.getId(),31)*2:0);
            clearAt=0;spread=null;
            w.nav.reset();w.recovery.clear();w.combat.release();w.hands.stop();
        }
        var at=a.blockPosition();
        if(Math.abs(at.getY()-PAD.getY()-1)>3 || Math.abs(at.getZ()-PAD.getZ())>4 ||
                Math.abs(at.getX()-support.getX())>4 || !floor(level,support)){
            support=null;return false;
        }
        a.leavingPlatform();
        Drive.sneak(a,true);
        if(!a.onGround() || a.tickCount<start){w.action="Waiting on the End platform";return true;}
        if(support.getX()<PAD.getX()-3 && wide(level,support)){
            // Clear an extra few tiles before restoring collision near a drop.
            if(clearAt==0)clearAt=support.getX()-2;
            if(support.getX()<=clearAt){
                // Do not release a hundred identical paths at the bridge exit.
                // Fan out across checked ground, stopping short of any cliff.
                if(spread==null){
                    spread=support;
                    int side=Math.floorMod(a.getId(),9)-4;
                    for(int i=0;i<Math.abs(side);i++){
                        var step=spread.south(Integer.signum(side));
                        if(!wide(level,step) || !Terrain.stand(level,step.above()))break;
                        spread=step;
                    }
                }
                var offset=Vec3.atBottomCenterOf(spread.above()).subtract(a.position());
                if(offset.horizontalDistance()>.27 && Terrain.stand(level,spread.above())){
                    w.action="Spreading out on the island";
                    Drive.look(a,a.getEyePosition().add(offset.x,0,offset.z));
                    Drive.steer(a,offset,Math.min(.94,offset.horizontalDistance()*1.8),false,false);
                    return true;
                }
                support=spread=null;w.nav.reset();w.recovery.clear();Drive.sneak(a,false);
                return false;
            }
        } else clearAt=0;
        BlockPos next=support.west();
        if(!level.isLoaded(next)){w.action="Waiting for End island";return true;}
        // Do not approach an edge diagonally from an outer spawn tile.
        double dz=PAD.getZ()+.5-a.getZ();
        boolean align=Math.abs(dz)>.18 || a.getX()>support.getX()+.85;
        var aim=Vec3.atBottomCenterOf((align?support:next).above()).subtract(a.position());
        if(!align){
            for(int h=1;h<=2;h++){
                var p=next.above(h);
                if(Terrain.open(level,p))continue;
                if(level.getBlockState(p).is(Blocks.END_STONE) && w.hands.mine(p)){
                    w.action="Clearing the End landing";return true;
                }
                w.action="End path blocked";return true;
            }
            if(!floor(level,next)){
                if(!level.getBlockState(next).isAir()){w.action="End path blocked";return true;}
                Item item=null;
                for(var block:FILL)if(w.bag.has(block)){item=block;break;}
                if(item==null){w.action="Need blocks for End bridge";return true;}
                w.action="Bridging to the End island";
                Drive.look(a,Vec3.atCenterOf(support).add(-.5,0,0));
                boolean placed=w.hands.place(item,next);
                Drive.sneak(a,true);
                if(!placed && aim.horizontalDistance()>.39)Drive.steer(a,aim,.22,false,false);
                return true;
            }
            if(aim.horizontalDistance()<.27)support=next;
        }
        w.action="Leaving the End platform";
        Drive.look(a,a.getEyePosition().add(aim.x,0,aim.z));
        Drive.steer(a,aim,Math.min(.9,aim.horizontalDistance()*1.9),false,false);
        return true;
    }
}
