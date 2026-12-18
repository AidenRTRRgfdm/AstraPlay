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

/** Each runner has a separate starting point, elimination state and portal trail.
 * Hunters share the chase and respawn at camp, even when the lead hunter falls. */
final class Manhunt implements AutoCloseable {
    static final int LIMIT=AstraPlay.BOT_LIMIT;
    private final Session s;
    private final List<Trail> runners=new ArrayList<>();
    private final List<Trail> active=new ArrayList<>();
    private final Vec3 origin;
    private final ServerLevel base;
    private final List<Hunter> party=new ArrayList<>();
    private static final class Trail {
        ServerPlayer player;
        final Vec3 start;
        final Map<ServerLevel,BlockPos> exits=new HashMap<>();
        ServerLevel previous;
        BlockPos last;
        boolean out;
        int assigned;
        Trail(ServerPlayer player) {
            this.player=player;start=player.position();
            previous=player.level();last=player.blockPosition();
        }
    }
    private int elapsed,falls,watchAt,releasedAt;
    private int requested;
    private SpawnArea arrivals;
    private String result="";
    boolean started, realDeath;

    Manhunt(Session session) {
        s=session;base=s.owner.level();origin=s.owner.position();
        runners.add(new Trail(s.owner));
        party.add(new Hunter(1,(Avatar)s.a,s.runner));
    }

    void create(int count,boolean lethal,List<ServerPlayer> guests) {
        var host=s.owner;
        for(var p:guests) {
            if(p==host || p instanceof Avatar || p.isRemoved() || !p.isAlive() || p.getHealth()<=4 ||
                    p.level()!=base || p.isSleeping() || p.isPassenger() ||
                    p.gameMode.getGameModeForPlayer()!=net.minecraft.world.level.GameType.SURVIVAL)
                throw new IllegalArgumentException(p.getPlainTextName()+" must be healthy, on foot and in Survival in the host's dimension.");
            runners.add(new Trail(p));
        }
        active.addAll(runners);
        if(count<1 || count>LIMIT)throw new IllegalArgumentException("Choose 1 to "+LIMIT+" hunters.");
        realDeath=lethal;requested=count;
        if(count>10){
            arrivals=new SpawnArea(s.a);
            assignTargets();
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
        assignTargets();
        s.message(party.size()+" hunters ready • Move 2 blocks or hit one to start.");
    }
    private void admit(Vec3 spot){
        int slot=party.size()+1;
        Avatar a=new Avatar(base,s.appearance(s.name("Hunter_"+slot),slot-1),spot,false);a.helper=true;
        var hunter=new Hunter(slot,a,new Runner(new Worker(a)));
        party.add(hunter);
        s.supplies.joined(a,hunter.w.gear);a.join();a.look(s.owner.getEyePosition());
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

    void reserveReturning(java.util.function.Consumer<CreatorSkins.Appearance> reserve) {
        for(var h:party)if(!h.live())reserve.accept(h.actor.appearance);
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
    private Trail trail(ServerPlayer player) {
        for(var t:runners)if(t.player==player)return t;
        return null;
    }
    boolean participant(ServerPlayer player){return trail(player)!=null;}
    boolean running(ServerPlayer player) {
        var t=trail(player);
        return t!=null && !t.out && player.isAlive() && !player.isRemoved() &&
            player.gameMode.getGameModeForPlayer()==net.minecraft.world.level.GameType.SURVIVAL;
    }
    void notifyGuests(String text) {
        for(var t:runners)if(t.player!=s.owner && !t.player.isRemoved())
            t.player.sendSystemMessage(AstraPlay.prefix().append(text));
    }
    private void eliminate(Trail t) {
        if(t==null || t.out)return;
        t.out=true;active.remove(t);
        if(!active.isEmpty()) {
            String msg=t.player.getPlainTextName()+" is out • "+active.size()+" still running";
            s.message(msg);notifyGuests(msg);
        }
    }
    void left(ServerPlayer p){eliminate(trail(p));}
    void respawned(ServerPlayer before,ServerPlayer after,boolean alive) {
        var t=trail(before);
        if(t==null)return;
        if(!alive)eliminate(t);
        t.player=after;
        if(s.owner==before){s.owner=after;s.supplies.dirty();}
    }
    boolean knockout(ServerPlayer player,ServerPlayer hunter) {
        var t=trail(player);
        if(realDeath || t==null || t.out || !member(hunter))return false;
        player.setHealth(2);eliminate(t);
        return true;
    }
    boolean attacks(ServerPlayer src,ServerPlayer target) {
        return started && !s.paused && running(target) && member(src) && !(s.owner.containerMenu instanceof PackWindow);
    }
    void hit(ServerPlayer src,ServerPlayer target){
        if(running(src) && member(target) && !s.paused && !(s.owner.containerMenu instanceof PackWindow))release("Hit");
    }
    ServerPlayer targetOf(ServerPlayer hunter) {
        for(var h:party)if(h.actor==hunter && h.target!=null && !h.target.out)return h.target.player;
        return null;
    }
    // Assign each living hunter once. With fewer hunters than runners, rotate
    // coverage every ten seconds so each runner gets a turn being chased.
    private void assignTargets(){
        if(active.isEmpty())return;
        int live=0;
        for(var h:party)if(h.live())live++;
        for(var t:active)t.assigned=0;
        int slot=started && live<active.size()?(elapsed-releasedAt)/200:0;
        for(var h:party)if(h.live()){
            var next=active.get(slot++%active.size());
            next.assigned++;
            if(h.target!=next) {
                if(h.target!=null){h.w.reset();h.w.combat.release();h.actor.idle();}
                h.target=next;h.missed=0;h.contactAt=elapsed;
            }
        }
    }
    private void release(String why) {
        if(started)return;
        started=true;
        releasedAt=elapsed;
        s.message(why+" • The hunt is on!");notifyGuests("The hunt is on!");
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
        assignTargets();
        if(!started)for(var t:active)if(t.player.level()!=base || t.player.position().distanceToSqr(t.start)>=4.0-1.0e-8) {
            release("2 blocks");break;
        }
        if(!started){idle();return false;}
        return true;
    }
    void idle(){
        for(Hunter h:party)if(h.live()){
            h.actor.idle();h.w.hands.stop();h.w.boat.stop();h.actor.stopUsingItem();
            if(!started && h.target!=null)h.actor.look(h.target.player.getEyePosition());
        }
    }
    void reset(){for(Hunter h:party)h.w.reset();}
    String activity(){
        if(!started)return runners.size()==1?"Move 2 blocks or hit a hunter":"Move 2 blocks or hit • "+active.size()+" runners";
        return (s.runner.best>0?s.runner.milestone+" • ":"")+(s.a.isAlive()?s.first.action:"Hunters respawning");
    }
    String stats() {
        return s.clock()+" • "+party.size()+(arrivals==null?"":"/"+requested)+" hunter"+(party.size()==1?"":"s")+(runners.size()>1?" • "+active.size()+"/"+runners.size()+" runners":" • "+falls+" down");
    }
    String outcome(){
        if(!result.isEmpty())return result;
        for(var t:runners)if(!t.out && !running(t.player)) {
            if(runners.size()==1 && !t.player.isDeadOrDying())return "Manhunt ended • stay in Survival";
            eliminate(t);
        }
        if(active.isEmpty())return runners.size()==1?"Hunters win • runner down":"Hunters win • all runners out";
        return "";
    }
    void dragonDown(EnderDragon dragon) {
        if(!started || !result.isEmpty())return;
        var winner=dragon.getKillCredit();
        if(winner==null)winner=dragon.getLastHurtByPlayer();
        if(winner instanceof ServerPlayer p && running(p))result=runners.size()==1?"You win • dragon defeated":"Runners win • dragon defeated";
        else if(winner instanceof ServerPlayer p && member(p))result="Hunters win • dragon defeated";
        else if(!(winner instanceof ServerPlayer) && active.stream().anyMatch(t->t.player.level()==dragon.level()))
            result=runners.size()==1?"You win • dragon defeated":"Runners win • dragon defeated";
        else result="Race ended • dragon defeated";
    }
    private void followPortals(Trail t) {
        var previous=t.previous;
        var last=t.last;
        if(t.player.level()!=previous) {
            BlockPos gate=null;
            double dist=64;
            for(BlockPos p:BlockPos.betweenClosed(last.offset(-3,-3,-3),last.offset(3,3,3))) {
                if(!previous.isLoaded(p))continue;
                var state=previous.getBlockState(p);
                if((state.is(Blocks.NETHER_PORTAL)||state.is(Blocks.END_PORTAL)) && p.distSqr(last)<dist) {
                    gate=p.immutable();dist=gate.distSqr(last);
                }
            }
            if(gate!=null)t.exits.put(previous,gate);
            t.previous=t.player.level();
        }
        t.last=t.player.blockPosition();
    }
    void tick(){
        for(var t:active)followPortals(t);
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
            if(!h.live() || h.target==null || h.target.out)continue;
            var target=h.target.player;
            // Rotate the starting slot so a large pack shares the pathfinding
            // budget. Retain brief movement input between decisions.
            if(count>16 && j>0 && !h.w.boat.riding() && !h.actor.isUsingItem() && h.w.hands.digging==null &&
                !h.actor.isInLava() && !h.actor.isInWater() &&
                (j>6 && System.nanoTime()>deadline || (i+elapsed)%Math.min(4,1+count/24)!=0)){
                if(elapsed-h.lastAction>4)h.actor.idle();
                continue;
            }
            if(j>0 && !h.w.boat.riding() && (h.actor.level()!=target.level() || h.actor.distanceToSqr(target)>7*7) &&
                 h.w.hands.digging==null && !h.actor.isUsingItem()) {
                if(count<=16 && (elapsed+i)%2==0 && h.actor.distanceToSqr(target)>16*16)continue;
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
        party.clear();runners.clear();active.clear();arrivals=null;
    }

    private final class Hunter {
        final int n;
        final Vec3 home;
        Avatar actor;
        Worker w;
        Runner runner;
        int returnAt,missed,contactAt,lastAction;
        boolean racing;
        Trail target;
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
            s.supplies.joined(actor,w.gear);actor.join();returnAt=0;missed=0;racing=false;contactAt=elapsed;

            AstraPlay.note(actor.getPlainTextName()+" returned to camp");
        }
        void act(){
            var player=target.player;
            boolean here=actor.level()==player.level();
            double distance=here?actor.distanceTo(player):Double.POSITIVE_INFINITY;
            boolean end=actor.level().dimension()==Level.END;
            if(distance<6)contactAt=elapsed;
            boolean lead=actor==s.a;
            boolean solePursuer=runners.size()>1 && target.assigned==1;
            boolean chase=here && (solePursuer || distance<7 || elapsed-releasedAt<75 || elapsed-contactAt<45 ||
                    !lead || party.size()==1 && distance<30 && (elapsed%500<310 || distance<12));
            BlockPos gate=here?null:target.exits.get(actor.level());
            boolean route=!here && gate!=null && (solePursuer || !lead || !racing || player.level().dimension()==Level.END);
            boolean run=end && distance>8 && !solePursuer || !chase && !route;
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
                var frame=PortalTransit.at(actor.level(),gate);
                if(frame!=null) {
                    PortalTransit.approach(w,frame.entry(n),true);
                    return;
                }
                Vec3 step=Vec3.atBottomCenterOf(gate).subtract(actor.position());
                w.action="Following through portal";
                if(step.horizontalDistance()<1.6 && Math.abs(step.y)<2.2) {
                    if(step.horizontalDistance()>.21) {actor.look(Vec3.atCenterOf(gate));actor.steer(step,0.5,false,step.y>0.5);}
                }else w.travel(gate,.4,true);
                return;
            }
            if(distance<=5.7 && actor.hasLineOfSight(player)) {
                missed=0;
                w.combat.fight(player);w.action=w.combat.action+" • "+(runners.size()==1?"runner":player.getPlainTextName());
                return;
            }
            w.combat.release();
            if(distance>8 && runner.defend(4))return;
            Vec3 movement=player.getKnownMovement().multiply(1,0,1);
            if(movement.lengthSqr()>0.25)movement=Vec3.ZERO;
            Vec3 goal=player.position();
            if(!lead && distance>7) {
                Vec3 across=goal.subtract(actor.position()).multiply(1,0,1).normalize();
                int side=n%2==0?1:-1;
                double spacing=n<=10?1.8:1.5+(n%6)*.65;
                Vec3 leadPoint=goal.add(movement.scale(3+(n-1)%10)).add(-across.z*side*spacing,0,across.x*side*spacing);
                if(Terrain.stand(actor.level(),BlockPos.containing(leadPoint)))goal=leadPoint;
            }
            w.action=(lead?"Chasing ":"Intercepting ")+(runners.size()==1?"runner":player.getPlainTextName());
            if(!w.travel(BlockPos.containing(goal),.8,missed>30 || Math.abs(goal.y-actor.getY())>3)) {
                if(++missed>90){missed=0;w.nav.reset();w.explore();}
            } else if(actor.getKnownMovement().horizontalDistanceSqr()<0.0001 && actor.onGround())missed++;
            else missed=0;
        }
    }
}
