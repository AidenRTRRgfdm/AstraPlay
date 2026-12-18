package dev.astraplay;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Useful, interruptible work between attacks. Mine only a shallow exposed
 * layer with intact End stone beneath it, away from the exit and other players. */
final class PerchWork {
    private final Worker w;
    private final ServerPlayer bot;
    private BlockPos cut,post;
    private int chooseAt,moveAt,turn,dug;
    private final double bearing;
    PerchWork(Worker w){
        this.w=w;bot=w.bot;bearing=bot.getId()*2.399963229728653;
    }

    private boolean safe(BlockPos p,Vec3 origin){
        var level=bot.level();
        if(!level.isLoaded(p) || !level.getBlockState(p).is(Blocks.END_STONE) ||
                !level.getBlockState(p.below()).is(Blocks.END_STONE) ||
                !level.getBlockState(p.below(2)).is(Blocks.END_STONE) ||
                !Terrain.open(level,p.above()) || !level.canSeeSky(p.above()) ||
                Vec3.atCenterOf(p).subtract(origin).horizontalDistanceSqr()<49 ||
                !level.getEntitiesOfClass(ServerPlayer.class,new AABB(p.above()).inflate(.3,.1,.3),
                    a->a.isAlive() && !a.isSpectator()).isEmpty())return false;
        if(w.survey.team!=null && w.survey.team.taken(bot,p))return false;
        return !w.hands.unsafe(p) && Terrain.see(bot,p)!=null;
    }

    private boolean gather(Vec3 origin,int t){
        if(!bot.onGround() || !w.bag.has(ItemTags.PICKAXES) || w.bag.count(Items.END_STONE)>=24)return false;
        if(w.collect(s->s.is(Items.END_STONE),5))return true;
        if(dug>=8 || t<chooseAt || bot.position().subtract(origin).horizontalDistanceSqr()<36)return false;
        if(cut==null){
            chooseAt=t+14;
            var at=bot.blockPosition();
            // Prefer trimming a raised ledge to making a shallow recess.
            for(int y=0;y>=-1 && cut==null;y--)for(int i=0;i<8;i++){
                double angle=bearing+i*Math.PI/4;
                var p=at.offset((int)Math.round(Math.cos(angle)*1.9),y,(int)Math.round(Math.sin(angle)*1.9));
                if(safe(p,origin)){cut=p;break;}
            }
            if(cut==null)return false;
            if(!w.bag.makeRoom(new ItemStack(Items.END_STONE))){cut=null;chooseAt=t+80;return false;}
            chooseAt=t;
        }
        if(!safe(cut,origin) || !w.hands.mine(cut)){cut=null;chooseAt=t+10;return false;}
        w.action="Mining End stone";
        if(!bot.level().getBlockState(cut).is(Blocks.END_STONE)){cut=null;dug++;chooseAt=t+16;}
        return true;
    }

    void tick(Vec3 origin){
        int t=bot.tickCount;
        if((w.survey.team==null || w.survey.team.endMiner(w)) && gather(origin,t))return;
        if(post==null || t>=moveAt || bot.blockPosition().distSqr(post)<3){
            double heading=bearing+(++turn)*.73;
            post=null;moveAt=t+100;
            var level=bot.level();
            for(int i=0;i<7;i++){
                double angle=heading+i*.24, radius=10+Math.floorMod(bot.getId()+i,10);
                var p=BlockPos.containing(origin.x+radius*Math.cos(angle),bot.getY(),origin.z+radius*Math.sin(angle));
                if(!level.isLoaded(p))continue;
                int y=level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,p.getX(),p.getZ());
                p=p.atY(y);
                if(y>=47 && y<80 && Terrain.stand(level,p) && level.getBlockState(p.below()).is(Blocks.END_STONE)){
                    post=p;break;
                }
            }
        }
        w.action="Circling the perch";
        if(post!=null && !w.nav.go(post,.85)){post=null;w.nav.reset();}
    }
}
