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
import net.minecraft.world.phys.Vec3;

/** Local A* over foot positions. Only asks about loaded chunks. */
final class Navigator {
    private record Node(BlockPos pos, Node parent, double cost, double score) {}
    private final ServerPlayer bot;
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

    Navigator(ServerPlayer bot) {
        this.bot=bot;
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

    private void plan(BlockPos goal, double stop) {
        route.clear();
        ServerLevel w=bot.level();
        BlockPos start=BlockPos.containing(bot.getX(),bot.getY()+0.15,bot.getZ());
        if (!Terrain.stand(w,start) && bot.onGround() && Terrain.stand(w,start.above())) start=start.above();
        PriorityQueue<Node> heap = new PriorityQueue<>(Comparator.comparingDouble(Node::score));
        Map<BlockPos,Double> best=new HashMap<>();
        Node root=new Node(start,null,0,0), near=root;
        heap.add(root);
        best.put(start,0.0);
        double closest=estimate(start,goal);
        avoid.entrySet().removeIf(e->e.getValue()<bot.tickCount);
        boolean helper=bot instanceof Avatar av && av.helper;
        int budget=helper?95:220;
        long end=System.nanoTime()+(helper?540_000L:1_350_000L);
        while (!heap.isEmpty() && --budget>=0) {
            if((budget&15)==0 && System.nanoTime()>end && near!=root)break;
            Node cur=heap.poll();
            BlockPos p=cur.pos();
            if (best.get(p)<cur.cost()) continue;
            double distance=estimate(p,goal);
            if (distance<closest) { near=cur; closest=distance; }
            if (p.distSqr(goal)<=stop*stop || p.equals(goal)) { near=cur; break; }
            boolean canStep=Terrain.open(w,p.above(2));
            for(int dx=-1;dx<=1;dx++) for(int dz=-1;dz<=1;dz++) {
                if(dx==0 && dz==0) continue;
                BlockPos side=p.offset(dx,0,dz);
                if (Math.abs(side.getX()-start.getX())>32 || Math.abs(side.getZ()-start.getZ())>32) continue;
                boolean diag=dx!=0 && dz!=0;
                if (diag && (!Terrain.open(w,p.offset(dx,0,0)) || !Terrain.open(w,p.offset(0,0,dz))
                        || !Terrain.open(w,p.offset(dx,1,0)) || !Terrain.open(w,p.offset(0,1,dz)))) continue;
                BlockPos next=Terrain.landing(w,side,3);
                if (next==null || avoid.containsKey(next)) continue;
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
        if (route.isEmpty() && start.distSqr(goal)>stop*stop) failures++;
        nextPlan=bot.tickCount+(route.isEmpty()?(helper?16:10):36);
    }

    /** Returns false only after repeated stalls. The caller can abandon a bad target. */
    boolean go(BlockPos goal, double stop) {
        if (goal==null) return false;
        int now=bot.tickCount;
        if (destination==null || destination.distSqr(goal)>1.01 || stop!=range) {
            reset();
            destination=goal;
            range=stop;
        }
        if (bot.position().distanceToSqr(Vec3.atBottomCenterOf(goal)) <= stop*stop && stop>0.31) return true;
        if (bot.position().distanceToSqr(anchor)>0.38) {
            anchor=bot.position(); lastProgress=now; failures=0;
        } else if (now-lastProgress>22) {
            if (!route.isEmpty()) avoid.put(route.getFirst(),now+45);
            lastProgress=now;
            nextPlan=0;
            failures++;
        }
        if (failures>=4) return false;
        if (now>=nextPlan && (bot.onGround() || bot.isInWater() || route.isEmpty())) plan(goal,stop);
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
            if (dif.horizontalDistance()<1.5 && Terrain.stand(bot.level(),goal) && dif.horizontalDistance()>Math.max(0.13,stop)) {
                Drive.look(bot,Vec3.atBottomCenterOf(goal).add(0,1.3,0));
                Drive.steer(bot,dif,Math.min(0.76,dif.horizontalDistance()*1.8),false,dif.y>0.53);
            }
            return failures<4;
        }
        BlockPos next=route.peek();
        Vec3 delta=Vec3.atBottomCenterOf(next).subtract(bot.position());
        double d=delta.horizontalDistance();
        if (d>3.4) { nextPlan=0; return true; }
        boolean jump=(delta.y>0.50 && d<1.65 || (bot.horizontalCollision && delta.y>=-0.15)) && bot.onGround();
        Drive.look(bot,Vec3.atBottomCenterOf(next).add(0,bot.getEyeHeight()-0.10,0));
        boolean sprint=route.size()>2 && delta.y>=-0.1 && !bot.isInWater();
        Drive.steer(bot,delta,route.size()>1?1:Math.min(0.95,Math.max(0.18,d*1.4)),sprint,jump);
        if(delta.y< -0.55 && bot.isInWater())Drive.submerge(bot);
        return true;
    }
}
