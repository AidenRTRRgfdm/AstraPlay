package dev.astraplay;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Moving slots in the host's horizontal frame. A slot belongs to one bot
 * for the whole tick, independently of the order the crew gets to move. */
final class Formation {
    record Offset(int right,int back){}

    private final int shape,spacing,repeat;
    private final List<Offset> pattern;
    private final Map<ServerPlayer,Vec3> targets=new HashMap<>();
    private final Set<BlockPos> reserved=new HashSet<>();
    private ServerLevel world;
    private Vec3 host,forward;
    private int fileLength;

    Formation(GoalPrompt g){
        shape=g.x();spacing=g.y();pattern=g.offsets();
        int min=pattern.stream().mapToInt(Offset::back).min().orElse(0);
        int max=pattern.stream().mapToInt(Offset::back).max().orElse(0);
        repeat=max-min+spacing;
    }

    String label(){
        return switch(shape){
            case 0 -> "Following in a line";
            case 1 -> "Side by side";
            case 2 -> "Circle";
            case 3 -> "V formation";
            case 4 -> "Grid";
            case 5 -> "Left diagonal";
            case 6 -> "Right diagonal";
            default -> "Custom formation";
        };
    }

    private Vec3 point(double right,double back){
        return host.add(-forward.z*right-forward.x*back,0,forward.x*right-forward.z*back);
    }

    private Vec3 slot(int i,int count){
        int rank=(i+1)/2,side=(i&1)==0?1:-1;
        return switch(shape){
            case 0 -> {
                // At the unloaded edge, continue in alternating parallel files.
                int file=i/fileLength;
                int across=(file+1)/2*((file&1)==0?1:-1);
                yield point(across*spacing,(i%fileLength+1)*spacing);
            }
            case 1 -> point(((count&1)==1?rank*side:(i/2+.5)*side)*spacing,spacing);
            case 2 -> {
                double angle=2*Math.PI*i/count;
                double radius=Math.clamp(spacing/(2*Math.sin(Math.PI/Math.max(2,count))),spacing,80);
                yield point(Math.sin(angle)*radius,Math.cos(angle)*radius);
            }
            case 3 -> point(side*rank*spacing,(rank+1)*spacing);
            case 4 -> grid(i,count,spacing);
            case 5,6 -> point((shape==5?-1:1)*(i+1)*spacing,(i+1)*spacing);
            case 7 -> {
                var offset=pattern.get(i%pattern.size());
                yield point(offset.right(),offset.back()+(i/pattern.size())*repeat);
            }
            default -> throw new IllegalArgumentException("Unknown formation");
        };
    }

    private Vec3 grid(int index,int count,int gap){
        int width=(int)Math.ceil(Math.sqrt(count)),row=index/width;
        int columns=Math.min(width,count-row*width);
        return point((index%width-(columns-1)*.5)*gap,(row+1)*gap);
    }

    private boolean loaded(BlockPos p){
        return world.getWorldBorder().isWithinBounds(p) && world.isLoaded(p);
    }

    private boolean safe(BlockPos p){
        return Terrain.walkable(world,p) && !world.getBlockState(p).is(Blocks.NETHER_PORTAL)
                && !world.getBlockState(p).is(Blocks.END_PORTAL) && !world.getBlockState(p).is(Blocks.END_GATEWAY);
    }

    private Vec3 reserve(Vec3 desired){
        BlockPos center=BlockPos.containing(desired);
        if(!loaded(center))return null;
        // Permit a step up, a short drop or a sidestep around a blocked spot.
        for(int j=0;j<9;j++){
            BlockPos p=j==0?center:center.offset(DX[j],0,DZ[j]);
            if(!loaded(p))continue;
            var feet=Terrain.landing(world,p,3,true);
            if(feet==null || !safe(feet) || !reserved.add(feet))continue;
            return j==0?new Vec3(desired.x,feet.getY(),desired.z):Vec3.atBottomCenterOf(feet);
        }
        return null;
    }
    private static final int[] DX={0,1,-1,0,0,1,-1,1,-1},DZ={0,0,0,1,-1,1,1,-1,-1};

    void update(Session s){
        targets.clear();reserved.clear();
        var bots=s.actors();
        world=s.owner.level();host=s.owner.position();
        double yaw=Math.toRadians(s.owner.getYRot());
        forward=new Vec3(-Math.sin(yaw),0,Math.cos(yaw));
        reserved.add(s.owner.blockPosition());
        if(shape==0){
            fileLength=1;
            while(fileLength<bots.size() && loaded(BlockPos.containing(point(0,(fileLength+1)*spacing))))fileLength++;
        }
        for(int i=0;i<bots.size();i++){
            var bot=bots.get(i);
            if(bot.level()!=world)continue;
            var desired=slot(i,bots.size());
            // A custom diagonal can have two valid components yet put the
            // leader beyond Follow's radius. Keep its bearing when clipping.
            if(i==0 && desired.distanceToSqr(host)>96*96)
                desired=host.add(desired.subtract(host).normalize().scale(94));
            var target=reserve(desired);
            if(target==null)target=reserve(grid(i,bots.size(),Math.min(spacing,3)));
            if(target!=null)targets.put(bot,target);
        }
    }

    void move(Worker w){
        if(!(w.bot instanceof Avatar bot))return;
        Drive.idle(bot);
        w.hands.stop();
        bot.crossing();
        var target=targets.get(bot);
        if(target==null || bot.level()!=world){
            w.action="Waiting for safe ground";
            return;
        }
        w.action=label();
        var feet=BlockPos.containing(target);
        if(w.swimToward(feet))return;
        var delta=target.subtract(bot.position());
        double distance=delta.horizontalDistance();
        if(Math.abs(delta.y)<.4 && distance<.14){
            Drive.look(bot,bot.getEyePosition().add(forward));
            return;
        }
        // The navigator aims at block centers. On level ground, steer to the
        // fractional slot instead, including when the host faces diagonally.
        if(bot.onGround() && Math.abs(delta.y)<.4 && distance<1.6 && safe(feet)
                && safe(BlockPos.containing(bot.position().add(delta.scale(.5))))){
            Drive.look(bot,target.add(0,bot.getEyeHeight(),0));
            Drive.step(bot,delta,Math.min(1,distance*1.8),false);
            return;
        }
        // Use the walking navigator alone. A blocked formation never calls
        // the mining, tunneling or block placement routines.
        if(!w.nav.go(feet,.2))w.nav.reset();
    }
}
