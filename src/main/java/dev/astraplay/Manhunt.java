package dev.astraplay;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** The host always controls the runner. Hunters use survival inventories and move
 * through the world on foot. Respawns return to the original camp, never the runner. */
final class Manhunt implements AutoCloseable {
    static final int LIMIT=AstraPlay.BOT_LIMIT;
    private final Session s;
    private final ServerPlayer host;
    private final Vec3 origin;
    private final ServerLevel base;
    private final List<Hunter> party=new ArrayList<>();
    private final Map<ServerLevel,BlockPos> exits=new HashMap<>();
    private ServerLevel previous;
    private BlockPos last;
    private int elapsed,falls,watchAt,releasedAt;
    private int requested;
    private SpawnArea arrivals;
    private String result="";
    boolean started, realDeath;

    Manhunt(Session session) {
        s=session;host=s.owner;base=previous=host.level();origin=host.position();last=host.blockPosition();
        party.add(new Hunter(1,(Avatar)s.a,s.runner));
    }

    void create(int count,boolean lethal) {
        if(count<1 || count>LIMIT)throw new IllegalArgumentException("Choose 1 to "+LIMIT+" hunters.");
        realDeath=lethal;requested=count;
        if(count>10){
            arrivals=new SpawnArea(s.a);
            s.message("Calling "+count+" hunters • Move 2 blocks or hit one to start.");
            return;
        }
        for(int i=2;i<=count;i++) {
            double angle=Math.toRadians(host.getYRot()+360d*(i-1)/count);
            double radius=count>6?5:4;
            Vec3 spot=null;
            for(int attempt=0;attempt<4 && spot==null;attempt++) {
                double a=angle+attempt*0.24;
                Vec3 around=origin.add(-Math.sin(a)*(radius+attempt),0,Math.cos(a)*(radius+attempt));
                Vec3 candidate=Session.site(host,around,s.a.position());
                if(candidate!=null && party.stream().noneMatch(h->h.actor.distanceToSqr(candidate)<1.5))spot=candidate;
            }
            if(spot==null)throw new IllegalArgumentException("Move to open ground for "+count+" hunters.");
            admit(spot);
        }
        s.message(party.size()+" hunters ready • Move 2 blocks or hit one to start.");
    }
    private void admit(Vec3 spot){
        int slot=party.size()+1;
        Avatar a=new Avatar(base,s.appearance(s.name("Hunter_"+slot),slot-1),spot,false);a.helper=true;
        var hunter=new Hunter(slot,a,new Runner(new Worker(a)));
        party.add(hunter);
        a.join();a.look(host.getEyePosition());
    }
    private void admitBatch(){
        if(arrivals==null)return;
        arrivals.batch(requested-party.size(),this::admit);
        if(party.size()==requested || arrivals.exhausted()){
            arrivals=null;
            if(party.size()<requested)s.message("Open ground for "+party.size()+" of "+requested+" hunters.");
            else s.message(party.size()+" hunters "+(started?"in pursuit":"ready • Move 2 blocks or hit one to start."));
        }
    }

    List<ServerPlayer> bots(){
        return party.stream().filter(Hunter::live).map(h->(ServerPlayer)h.actor).toList();
    }
    List<String> lines(){
        return party.stream().map(h->h.actor.getPlainTextName()+" • "+
            (!h.live()?"Respawning":!started?"Waiting":h.w.action)).toList();
    }
    Gear gear(ServerPlayer target) {for(var h:party)if(h.actor==target)return h.w.gear;return null;}
    boolean member(ServerPlayer player){for(var h:party)if(h.actor==player)return true;return false;}
    boolean attacks(ServerPlayer src,ServerPlayer target) {
        return started && !s.paused && !s.ko && target==host && member(src) && !(host.containerMenu instanceof PackWindow);
    }
    void hit(ServerPlayer src,ServerPlayer target){
        if(src==host && member(target) && !s.paused && !(host.containerMenu instanceof PackWindow))release("Hit");
    }
    private void release(String why) {
        if(started)return;
        started=true;
        releasedAt=elapsed;
        s.message(why+" • The hunt is on!");
    }
    boolean ready() {
        // Individual camp timers also run while the starting line is held.
        elapsed++;
        admitBatch();
        for(var h:party)if(!h.live())h.respawn();
        if(!s.a.isAlive() || s.a.isRemoved()) {
            Hunter next=null;
            for(var h:party)if(h.live() && (next==null || h.runner.best>next.runner.best))next=h;
            if(next!=null) {
                next.actor.helper=false;
                s.changeLead(next.w,next.runner);
                s.message(next.actor.getPlainTextName()+" takes the lead");
            }
        }
        // Coordinates like 0.3 to 2.3 can measure 3.999999999999999 squared.
        // Allow only rounding noise at the two-block boundary.
        if(!started && (host.level()!=base || host.position().distanceToSqr(origin)>=4.0-1.0e-8))release("2 blocks");
        if(!started){idle();return false;}
        return true;
    }
    void idle(){
        for(Hunter h:party)if(h.live()){
            h.actor.idle();h.w.hands.stop();h.actor.stopUsingItem();
            if(!started)h.actor.look(host.getEyePosition());
        }
    }
    void reset(){for(Hunter h:party)h.w.reset();}
    String activity(){
        if(!started)return "Move 2 blocks or hit a hunter";
        return (s.runner.best>0?s.runner.milestone+" • ":"")+(s.a.isAlive()?s.first.action:"Hunters respawning");
    }
    String stats() {
        return s.clock()+" • "+party.size()+(arrivals==null?"":"/"+requested)+" hunter"+(party.size()==1?"":"s")+" • "+falls+" down";
    }
    String outcome(){
        if(!result.isEmpty())return result;
        if(s.ko || host.isDeadOrDying())return "Hunters win • runner down";
        if(host.isRemoved() || host.isCreative() || host.isSpectator())return "Manhunt ended • stay in Survival";
        return "";
    }
    void dragonDown(EnderDragon dragon) {
        if(!started || !result.isEmpty())return;
        var winner=dragon.getKillCredit();
        if(winner==null)winner=dragon.getLastHurtByPlayer();
        if(winner==host)result="You win • dragon defeated";
        else if(winner instanceof ServerPlayer p && member(p))result="Hunters win • dragon defeated";
        else if(host.level()==dragon.level())result="You win • dragon defeated";
        else result="Race ended • dragon defeated";
    }
    private void followPortals() {
        if(host.level()!=previous) {
            BlockPos gate=null;
            double dist=64;
            for(BlockPos p:BlockPos.betweenClosed(last.offset(-3,-3,-3),last.offset(3,3,3))) {
                if(!previous.isLoaded(p))continue;
                var state=previous.getBlockState(p);
                if((state.is(Blocks.NETHER_PORTAL)||state.is(Blocks.END_PORTAL)) && p.distSqr(last)<dist) {
                    gate=p.immutable();dist=gate.distSqr(last);
                }
            }
            if(gate!=null)exits.put(previous,gate);
            previous=host.level();
        }
        last=host.blockPosition();
    }
    void tick(){
        followPortals();
        if(elapsed>=watchAt) {
            watchAt=elapsed+4;
            var end=base.getServer().getLevel(Level.END);
            if(end!=null)for(var d:end.getDragons())if(d.isDeadOrDying())dragonDown(d);
        }
        if(!result.isEmpty())return;
        // The leader races the runner when separated. Pursuers stay on the runner's
        // trail, with a small lead offset so they don't all stand on the same block.
        long deadline=System.nanoTime()+3_200_000L;
        int count=party.size();
        int first=0;
        for(int i=0;i<count;i++)if(party.get(i).actor==s.a){first=i;break;}
        for(int j=0;j<count;j++) {
            int i=j==0?first:(first+1+Math.floorMod(j-1+elapsed,count-1))%count;
            var h=party.get(i);
            if(!h.live())continue;
            // Rotate the starting slot so a large pack shares the pathfinding
            // budget. Retain brief movement input between decisions.
            if(count>16 && j>0 && !h.actor.isUsingItem() && h.w.hands.digging==null &&
                !h.actor.isInLava() && !h.actor.isInWater() &&
                (j>6 && System.nanoTime()>deadline || (i+elapsed)%Math.min(4,1+count/24)!=0)){
                if(elapsed-h.lastAction>4)h.actor.idle();
                continue;
            }
            if(j>0 && (h.actor.level()!=host.level() || h.actor.distanceToSqr(host)>7*7) &&
                 h.w.hands.digging==null && !h.actor.isUsingItem()) {
                if(count<=16 && (elapsed+i)%2==0 && h.actor.distanceToSqr(host)>16*16)continue;
                if(j>1 && System.nanoTime()>deadline)continue;
            }
            h.lastAction=elapsed;h.act();
        }
    }
    @Override public void close() {
        for(var h:party) {
            try{h.w.hands.stop();h.actor.retire();}
            catch(RuntimeException e){AstraPlay.LOG.warn("Hunter cleanup",e);}
        }
        party.clear();exits.clear();arrivals=null;
    }

    private final class Hunter {
        final int n;
        final Vec3 home;
        Avatar actor;
        Worker w;
        Runner runner;
        int returnAt,missed,contactAt,lastAction;
        boolean racing;
        Hunter(int slot,Avatar a,Runner run){n=slot;home=a.position();actor=a;runner=run;w=run.w;w.bag.link=s.supplies;}
        boolean live(){return actor.isAlive() && !actor.isRemoved();}
        void respawn(){
            if(returnAt==0){
                w.hands.stop();actor.retire();
                returnAt=elapsed+100;falls++;
                s.message(actor.getPlainTextName()+" down • back in 5s");
                return;
            }
            if(elapsed<returnAt)return;
            BlockPos spawn=BlockPos.containing(home);
            if(!base.isLoaded(spawn)){
                // The spawn area can have unloaded during the chase. Only load the original camp.
                Avatar.loadCamp(base,spawn);returnAt=elapsed+12;return;
            }
            BlockPos safe=null;
            for(var p:BlockPos.withinManhattan(spawn,4,4,4))if(Terrain.stand(base,p) && base.getFluidState(p).isEmpty()) {
                safe=p.immutable();break;
            }
            if(safe==null){returnAt=elapsed+100;return;}
            var fresh=new Avatar(base,actor.appearance,Vec3.atBottomCenterOf(safe),false);
            fresh.helper=true;
            var mode=w.gear.mode;
            actor=fresh;w=new Worker(fresh);w.bag.link=s.supplies;w.gear.mode=mode;runner=new Runner(w);
            actor.join();returnAt=0;missed=0;racing=false;contactAt=elapsed;

            AstraPlay.note(actor.getPlainTextName()+" returned to camp");
        }
        void act(){
            boolean here=actor.level()==host.level();
            double distance=here?actor.distanceTo(host):Double.POSITIVE_INFINITY;
            boolean end=actor.level().dimension()==Level.END;
            if(distance<6)contactAt=elapsed;
            boolean lead=actor==s.a;
            boolean chase=here && (distance<7 || elapsed-releasedAt<75 || elapsed-contactAt<45 ||
                    !lead || party.size()==1 && distance<30 && (elapsed%500<310 || distance<12));
            BlockPos gate=here?null:exits.get(actor.level());
            boolean route=!here && gate!=null && (!lead || !racing || host.level().dimension()==Level.END);
            boolean run=end && distance>8 || !chase && !route;
            if(run!=racing){w.reset();w.combat.release();racing=run;}
            if(run) {
                runner.tick();
                if(runner.trip.finished && result.isEmpty())result="Hunters win • dragon defeated";
                return;
            }
            w.begin();
            if(actor.isInLava()){Drive.jump(actor,true);w.explore();return;}
            if(distance>6 && (w.bag.eat() || w.gear.nearby()))return;
            if(distance>6 && w.recovery.check(null,true))return;
            if(route) {
                Vec3 step=Vec3.atBottomCenterOf(gate).subtract(actor.position());
                w.action="Following through portal";
                if(step.horizontalDistance()<1.6 && Math.abs(step.y)<2.2) {
                    if(step.horizontalDistance()>.21) {actor.look(Vec3.atCenterOf(gate));actor.steer(step,0.5,false,step.y>0.5);}
                }else w.travel(gate,.4,true);
                return;
            }
            if(distance<=5.7 && actor.hasLineOfSight(host)) {
                missed=0;
                w.combat.fight(host);w.action=w.combat.action+" • runner";
                return;
            }
            w.combat.release();
            if(distance>8 && runner.defend(4))return;
            Vec3 movement=host.getKnownMovement().multiply(1,0,1);
            if(movement.lengthSqr()>0.25)movement=Vec3.ZERO;
            Vec3 goal=host.position();
            if(!lead && distance>7) {
                Vec3 across=goal.subtract(actor.position()).multiply(1,0,1).normalize();
                int side=n%2==0?1:-1;
                double spacing=n<=10?1.8:1.5+(n%6)*.65;
                Vec3 leadPoint=goal.add(movement.scale(3+(n-1)%10)).add(-across.z*side*spacing,0,across.x*side*spacing);
                if(Terrain.stand(actor.level(),BlockPos.containing(leadPoint)))goal=leadPoint;
            }
            w.action=lead?"Chasing runner":"Intercepting runner";
            if(!w.travel(BlockPos.containing(goal),.8,missed>30 || Math.abs(goal.y-actor.getY())>3)) {
                if(++missed>90){missed=0;w.nav.reset();w.explore();}
            } else if(actor.getKnownMovement().horizontalDistanceSqr()<0.0001 && actor.onGround())missed++;
            else missed=0;
        }
    }
}
