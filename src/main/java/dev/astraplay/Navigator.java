package dev.astraplay;

import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Local A* over foot positions. Only asks about loaded chunks. */
final class Navigator {
    private record Node(BlockPos pos, Node parent, double cost, double score) {}
    private final ServerPlayer bot;
    private final DoorTravel doors;
    private final ArrayDeque<BlockPos> route = new ArrayDeque<>();
    private final Map<BlockPos,Integer> avoid = new HashMap<>();
    private BlockPos destination;
    private PortalSite exclusion;
    void avoidSite(PortalSite next) {
        if(!java.util.Objects.equals(next,exclusion)) {exclusion=next;reset();}
    }
    private int nextPlan, lastProgress, failures;
    private Vec3 anchor;
    private double range;
    private boolean approaching;

    Navigator(ServerPlayer bot) {
        this.bot=bot;doors=new DoorTravel(bot);
        reset();
    }

    void reset() {
        route.clear();
        avoid.clear();
        anchor=bot.position();
        destination=null;
        lastProgress=bot.tickCount;
        failures=nextPlan=0;
    }

    private static double estimate(BlockPos a, BlockPos b) {
        double x=Math.abs(a.getX()-b.getX()), z=Math.abs(a.getZ()-b.getZ());
        return Math.max(x,z)+0.4142*Math.min(x,z)+Math.abs(a.getY()-b.getY())*0.85;
    }

    // Nether mobs often hover above a ledge or lava. Route to a usable
    // position on our own side of the gap, with a clear line of attack.
    private boolean visible(Vec3 feet,Vec3 aim,BlockPos goal) {
        var hit=bot.level().clip(new ClipContext(feet.add(0,bot.getEyeHeight(),0),aim,
                ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,bot));
        return hit.getType()==HitResult.Type.MISS || hit.getBlockPos().equals(goal);
    }
    private static boolean portal(ServerLevel w,BlockPos p) {
        return w.getBlockState(p).is(Blocks.NETHER_PORTAL) || w.getBlockState(p.above()).is(Blocks.NETHER_PORTAL);
    }

    private void plan(BlockPos goal, double stop,Vec3 aim) {
        route.clear();
        ServerLevel w=bot.level();
        BlockPos start=BlockPos.containing(bot.getX(),bot.getY()+0.15,bot.getZ());
        if (!Terrain.walkable(w,start) && bot.onGround() && Terrain.walkable(w,start.above())) start=start.above();
        PriorityQueue<Node> heap = new PriorityQueue<>(Comparator.comparingDouble(Node::score));
        Map<BlockPos,Double> best=new HashMap<>();
        Node root=new Node(start,null,0,0), near=root;
        heap.add(root);
        best.put(start,0.0);
        double closest=estimate(start,goal);
        avoid.entrySet().removeIf(e->e.getValue()<bot.tickCount);
        boolean helper=bot instanceof Avatar av && av.helper;
        boolean entering=aim==null && w.isLoaded(goal) && w.getBlockState(goal).is(Blocks.NETHER_PORTAL);
        int budget=helper?95:220;
        long end=System.nanoTime()+(helper?540_000L:1_350_000L);
        while (!heap.isEmpty() && --budget>=0) {
            if((budget&15)==0 && System.nanoTime()>end && (near!=root || helper))break;
            Node cur=heap.poll();
            BlockPos p=cur.pos();
            if (best.get(p)<cur.cost()) continue;
            double distance=estimate(p,goal);
            if (distance<closest) { near=cur; closest=distance; }
            if (p.distSqr(goal)<=stop*stop && (aim==null || visible(Vec3.atBottomCenterOf(p),aim,goal))) {
                near=cur;break;
            }
            boolean canStep=Terrain.open(w,p.above(2));
            for(int dx=-1;dx<=1;dx++) for(int dz=-1;dz<=1;dz++) {
                if(dx==0 && dz==0) continue;
                BlockPos side=p.offset(dx,0,dz);
                if (Math.abs(side.getX()-start.getX())>32 || Math.abs(side.getZ()-start.getZ())>32) continue;
                boolean diag=dx!=0 && dz!=0;
                if (diag && (!Terrain.open(w,p.offset(dx,0,0)) || !Terrain.open(w,p.offset(0,0,dz))
                        || !Terrain.open(w,p.offset(dx,1,0)) || !Terrain.open(w,p.offset(0,1,dz)))) continue;
                BlockPos next=Terrain.landing(w,side,3,true);
                if(next==null && !diag && bot instanceof Avatar a && !a.practice && DoorTravel.walkable(w,side))next=side;
                if (next==null || avoid.containsKey(next)) continue;
                if(w.getBlockState(next.below()).is(Blocks.NETHER_BRICK_FENCE))continue;
                if(!entering && (portal(w,next) || diag && (portal(w,p.offset(dx,0,0)) || portal(w,p.offset(0,0,dz)))))continue;
                if(exclusion!=null && exclusion.level()==w && !exclusion.reserved(p) && exclusion.reserved(next))continue;
                int step=next.getY()-p.getY();
                if (step>0 && (!canStep || diag)) continue;
                if (step<0 && !Terrain.open(w,side.above())) continue;
                if (step < -1 && diag) continue;
                double g=cur.cost()+(diag?1.4142:1)+Math.max(step,0)*0.6+Math.max(-step-1,0)*1.3;
                if (w.getFluidState(next).is(FluidTags.WATER)) g+=2.3;
                if(g>=best.getOrDefault(next,Double.MAX_VALUE)-1e-6)continue;
                best.put(next,g);
                heap.add(new Node(next,cur,g,g+estimate(next,goal)*1.23));
            }
        }
        for (Node n=near;n.parent()!=null;n=n.parent()) route.addFirst(n.pos());
        if (route.isEmpty() && (aim!=null || start.distSqr(goal)>stop*stop)) failures++;
        nextPlan=bot.tickCount+(route.isEmpty()?(helper?16:10):36);
    }

    /** Returns false only after repeated stalls. The caller can abandon a bad target. */
    boolean go(BlockPos goal, double stop) {
        return go(goal,stop,null);
    }

    boolean approach(BlockPos goal,double stop,Vec3 aim,Hands hands) {
        if(go(goal,stop,aim))return true;
        if(hands!=null && hands.openPassage(goal)){
            if(hands.digging==null)reset();
            return true;
        }
        reset();
        return false;
    }

    // A player's feet can overlap leaves while the center is above a gap.
    // Start on the side already holding the player up, even if the intended
    // course points across the empty block. Never walk into the hole first.
    private boolean regainFooting(BlockPos goal){
        if(!bot.onGround() || bot.isInWater() || bot.isPassenger())return false;
        var world=bot.level();
        var here=bot.blockPosition();
        if(!world.getBlockState(here.below()).isAir())return false;
        var box=bot.getBoundingBox();
        BlockPos best=null;
        double score=Double.MAX_VALUE;
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++){
            if(x==0 && z==0)continue;
            var q=here.offset(x,0,z);
            if(box.maxX<=q.getX() || box.minX>=q.getX()+1 || box.maxZ<=q.getZ() || box.minZ>=q.getZ()+1 ||
                    !Terrain.walkable(world,q) || !world.getFluidState(q.below()).isEmpty() ||
                    !world.getBlockState(q.below()).is(net.minecraft.tags.BlockTags.LEAVES) ||
                    portal(world,q) || exclusion!=null && exclusion.level()==world && exclusion.reserved(q))continue;
            double cost=Vec3.atBottomCenterOf(q).distanceToSqr(bot.position())+.1*estimate(q,goal);
            if(cost<score){best=q;score=cost;}
        }
        if(best==null)return false;
        route.clear();nextPlan=0;
        var feet=Vec3.atBottomCenterOf(best);
        Drive.look(bot,feet.add(0,1.4,0));
        Drive.sneak(bot,true);
        Drive.step(bot,feet.subtract(bot.position()),.92,false);
        return true;
    }

    private boolean go(BlockPos goal, double stop,Vec3 aim) {
        if (goal==null) return false;
        if(regainFooting(goal))return true;
        int now=bot.tickCount;
        if (destination==null || destination.distSqr(goal)>1.01 || stop!=range || approaching!=(aim!=null)) {
            reset();
            destination=goal;
            range=stop;
            approaching=aim!=null;
        }
        if (bot.position().distanceToSqr(Vec3.atBottomCenterOf(goal)) <= stop*stop && stop>0.31 &&
                (aim==null || visible(bot.position(),aim,goal))) return true;
        Vec3 moved=bot.position().subtract(anchor);
        if (moved.horizontalDistanceSqr()>.38 || (bot.onGround() || bot.isInWater()) && Math.abs(moved.y)>.62) {
            anchor=bot.position(); lastProgress=now; failures=0;
        } else if (now-lastProgress>22) {
            if (!route.isEmpty()) avoid.put(route.getFirst(),now+45);
            lastProgress=now;
            nextPlan=0;
            failures++;
        }
        if (failures>=4) return false;
        if (now>=nextPlan && (bot.onGround() || bot.isInWater() || route.isEmpty())) plan(goal,stop,aim);
        while (!route.isEmpty()) {
            BlockPos step=route.peek();
            Vec3 dif=Vec3.atBottomCenterOf(step).subtract(bot.position());
            double allowance=route.size()==1?0.23:0.43;
            if (dif.horizontalDistance()>allowance || Math.abs(dif.y)>0.57) break;
            route.removeFirst();
            if (route.isEmpty()) nextPlan=now;
        }
        if (route.isEmpty()) {
            Vec3 dif=Vec3.atBottomCenterOf(goal).subtract(bot.position());
            if (aim==null && dif.horizontalDistance()<1.5 && dif.y>=-3 && dif.y<=1.1 && Terrain.walkable(bot.level(),goal) &&
                    !bot.level().getBlockState(goal.below()).is(Blocks.NETHER_BRICK_FENCE) &&
                    dif.horizontalDistance()>Math.max(0.13,stop)) {
                Drive.look(bot,Vec3.atBottomCenterOf(goal).add(0,1.3,0));
                Drive.step(bot,dif,Math.min(0.76,dif.horizontalDistance()*1.8),dif.y>0.53 && bot.onGround());
            }
            return failures<4;
        }
        BlockPos next=route.peek();
        doors.open(next);
        Vec3 delta=Vec3.atBottomCenterOf(next).subtract(bot.position());
        double d=delta.horizontalDistance();
        if (d>3.4) { nextPlan=0; return true; }
        boolean jump=delta.y>0.50 && d<1.65 && bot.onGround();
        Drive.look(bot,Vec3.atBottomCenterOf(next).add(0,bot.getEyeHeight()-0.10,0));
        boolean sprint=aim==null && route.size()>2 && delta.y>=-0.1 && !bot.isInWater();
        double input=route.size()>1?1:Math.min(.95,Math.max(.18,d*1.4));
        if(route.size()<=2 || jump || bot.horizontalCollision || !bot.onGround() && !bot.isInWater() ||
                Math.abs(delta.y)>.45)Drive.step(bot,delta,input,jump);
        else Drive.steer(bot,delta,input,sprint,jump);
        if(delta.y< -0.55 && bot.isInWater())Drive.submerge(bot);
        return true;
    }
}
