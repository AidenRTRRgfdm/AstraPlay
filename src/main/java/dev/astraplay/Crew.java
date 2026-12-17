package dev.astraplay;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** One strategy and inventory destination for a team. Helpers have their own bodies,
 * inventories, tools, path searches and work reservations. No kit is created here. */
final class Crew implements AutoCloseable {
    static final int LIMIT=AstraPlay.BOT_LIMIT;
    enum Job {
        AUTO, WOOD, MINER, FOOD, GUARD, SPEEDRUNNER;
        String title(){String n=name();return n.charAt(0)+n.substring(1).toLowerCase(Locale.ROOT);}
    }
    private final Session session;
    private Worker lead;
    private ServerPlayer player;
    private final List<Member> members=new ArrayList<>();
    // A dropped log can attract dozens of nearby runners. Only one should
    // chase it. Natural pickups and a successor's recovery of drops still work.
    private final java.util.Map<Integer,Worker> pickups=new java.util.HashMap<>();
    boolean available(Worker w,int drop){
        Worker owner=pickups.get(drop);
        return owner==null || owner==w || !owner.collecting(drop);
    }
    void claim(Worker w,int drop){if(size()>1)pickups.put(drop,w);}
    private int total;
    private final List<PortalSite> sites=new ArrayList<>();
    private PortalSite currentSite;
    private PortalSite prioritySite(Member m) {
        // The primary runner has priority. Other speedrunners may build at a
        // different site, but must not try to work on the same frame.
        for(var site:sites) {
            if(site.builder()==m.bot)break;
            if(site.level()==m.bot.level() && site.near(m.bot.position(),3.3))return site;
        }
        return null;
    }
    private boolean grouping;
    private int pending;
    private SpawnArea arrivals;
    int pending(){return pending;}
    private int nextSlot(){
        int slot=1;
        while(member(slot)!=null)slot++;
        return slot;
    }
    private void admitBatch(){
        if(pending==0)return;
        if(arrivals.level()!=player.level())arrivals=new SpawnArea(player);
        arrivals.batch(pending,point->{
            admit(nextSlot(),initial,point);
            pending--;
        });
        if(pending==0 || arrivals.exhausted()){
            arrivals=null;
            String text=pending>0?" • More open ground needed for "+pending+" more":" • Team ready";
            pending=0;
            session.message(size()+" helpers"+text);
        }
    }
    private Job initial=Job.AUTO;
    private String victory="";
    String victory(){return victory;}
    boolean runner(ServerPlayer p){for(var m:members)if(m.bot==p)return m.job()==Job.SPEEDRUNNER;return false;}
    String job(ServerPlayer p){for(var m:members)if(m.bot==p)return m.role.title();return "";}
    Job initial(){return initial;}
    private ServerLevel lastWorld;
    private BlockPos lastPoint;

    Crew(Session s) {
        session=s;lead=s.first;player=lead.bot;
        lastWorld=player.level();lastPoint=player.blockPosition();
        lead.join(this);
    }

    int slot(ServerPlayer bot) {
        for(var m:members)if(m.bot==bot)return m.slot;
        return 0;
    }
    String slotName(int slot) {
        Member m=member(slot);
        return m==null?"":m.bot.getPlainTextName();
    }
    // Keep the actual survivor, including its inventory, name, health, position,
    // running furnaces, route and stats. Never manufacture a replacement body.
    boolean succeed(boolean dismissed) {
        if(!(player instanceof Avatar old) || session.self)return false;
        Member next=null;
        double high=Double.NEGATIVE_INFINITY;
        for(var m:members) {
            if(m.failed || !m.bot.isAlive() || m.bot.isRemoved())continue;
            double rank=m.r.best*60+(m.job()==Job.SPEEDRUNNER?25:0)+m.bot.getArmorValue()+
                    m.bot.getHealth()+(m.bot.level()==player.level()?8:0)-m.slot*.001;
            if(rank>high){high=rank;next=m;}
        }
        if(next==null)return false;
        boolean watching=session.owner.getCamera()==old;
        members.remove(next);
        lead.hands.stop();lead.join(null);
        boolean independent=next.job()==Job.SPEEDRUNNER;
        next.clearPost();
        if(!independent)next.w.reset();
        lead=next.w;player=next.bot;next.bot.helper=false;next.bot.onCollect=null;
        lastPoint=player.blockPosition();lastWorld=player.level();
        sites.clear();currentSite=null;
        for(var m:members) {
            m.delivering=false;m.clearPost();m.recovered.clear();
            if(m.bot.level()==player.level())m.portal=null;
        }
        Runner previous=session.runner;
        session.changeLead(lead,session.mode==Session.Mode.RUN?next.r:null);
        if(watching)session.owner.setCamera(player);
        old.retire();
        if(previous!=null && session.runner!=null)session.runner.trip.takeOver(previous.trip,old);
        session.message(old.getPlainTextName()+(dismissed?" left":" fell")+" • "+player.getPlainTextName()+" takes the lead");
        return true;
    }

    // If a guard caught the previous builder's drops, the successor goes
    // to them. This keeps every other helper out of the half-built frame.
    boolean recoverDrops(Worker builder){
        if(builder!=lead)return false;
        for(var m:members){
            if(m.recovered.isEmpty() || !m.bot.isAlive() || m.bot.level()!=player.level() ||
                    m.bot.distanceToSqr(player)>26*26)continue;
            if(m.bot.distanceToSqr(player)>10 || !player.hasLineOfSight(m.bot)){
                lead.action="Collecting supplies from "+m.bot.getPlainTextName();
                if(lead.nav.go(m.bot.blockPosition(),1.45))return true;
                m.recovered.clear();lead.nav.reset();continue;
            }
            for(ItemStack receipt:m.recovered){
                int n=receipt.getCount();
                for(int i=0;n>0 && i<net.minecraft.world.entity.player.Inventory.INVENTORY_SIZE;i++){
                    var s=m.bag.inv.getItem(i);
                    if(s.isEmpty() || !ItemStack.isSameItemSameComponents(s,receipt))continue;
                    var moved=m.bag.inv.removeItem(i,Math.min(n,s.getCount()));
                    n-=moved.getCount();total+=moved.getCount();lead.bag.give(moved);
                }
            }
            m.recovered.clear();m.bag.inv.setChanged();lead.bag.inv.setChanged();
            m.bot.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            lead.action="Recovered supplies from "+m.bot.getPlainTextName();
            AstraPlay.note(lead.action);return true;
        }
        return false;
    }

    boolean taken(ServerPlayer actor,BlockPos pos) {
        for(var site:sites)
            if(site.builder()!=actor && actor.level()==site.level() && site.reserved(pos))return true;
        if(actor!=player && player.level()==actor.level() && lead.busyAt(pos))return true;
        for(Member m:members)
            if(actor!=m.bot && actor.level()==m.bot.level() && m.w.busyAt(pos))return true;
        return false;
    }
    int size(){return members.size();}
    List<ServerPlayer> avatars(){return members.stream().map(m->(ServerPlayer)m.bot).toList();}
    Gear gear(ServerPlayer target){for(var m:members)if(m.bot==target)return m.w.gear;return null;}
    int delivered(){return total;}
    List<String> lines() {
        return members.stream().map(m->"#"+m.slot+" "+m.job().title()+" • "+(int)Math.ceil(m.bot.getHealth())+" HP • "+m.w.action).toList();
    }
    private Member member(int id) {
        for(var m:members)if(m.slot==id)return m;
        return null;
    }
    boolean add(Job job) {
        if(size()+pending>=LIMIT){session.message("The team already has "+LIMIT+" helpers.");return false;}
        int slot=nextSlot();
        double angle=Math.toRadians(player.getYRot()+75+(slot-1)*137.508);
        Vec3 point=null;
        for(int attempt=0;attempt<5 && point==null;attempt++){
            double radius=(slot<=4?3.3:5.3)+attempt*.85;
            Vec3 at=player.position().add(-Math.sin(angle)*radius,0,Math.cos(angle)*radius);
            var candidate=Session.site(player,at,null);
            if(candidate!=null && members.stream().noneMatch(m->m.bot.level()==player.level() && m.bot.distanceToSqr(candidate)<1.5))
                point=candidate;
            angle+=.65;
        }
        if(point==null && size()>=8){
            var area=new SpawnArea(player);
            Vec3[] free={null};
            area.batch(1,loc->free[0]=loc);
            point=free[0];
        }
        if(point==null) {session.message("No safe space beside the leader for another helper.");return false;}
        var m=admit(slot,job,point);
        if(!grouping)session.message(m.bot.getPlainTextName()+" joined • "+m.job().title());
        return true;
    }
    private Member admit(int slot,Job job,Vec3 point){
        // A promoted helper keeps its original name. Refill an empty job slot
        // without naming the newcomer after a living player in this team.
        int number=slot;
        String label=session.name("Astra_"+slot);
        if(session.named(label)!=null) {
            number=0;
            label=session.name("AstraBot");
            while(session.named(label)!=null)label=session.name("Astra_"+(++number));
        }
        int visualSlot=session.self?Math.max(0,number-1):number;
        Avatar bot=new Avatar(player.level(),session.appearance(label,visualSlot),point,false);
        bot.helper=true;
        Member m=new Member(slot,bot,job);
        try {
            bot.join();bot.look(player.getEyePosition());
            members.add(m);
        } catch(RuntimeException error) {bot.retire();throw error;}
        return m;
    }

    void assign(int id,Job job) {
        Member member=member(id);
        if(member==null){session.message("Use /astra team to see active helper numbers.");return;}
        member.setJob(job);
        session.message(member.bot.getPlainTextName()+" • "+member.job().title());
    }
    void all(Job job) {
        initial=job;
        for(var m:members)m.setJob(job);
        session.message(size()+" helpers • All "+job.title());
    }
    void resize(int count,Job job) {
        if(count<0 || count>LIMIT){session.message("Choose 0 to "+LIMIT+" helpers.");return;}
        arrivals=null;pending=0;
        if(job!=null)initial=job;
        grouping=true;
        try {
            while(size()>count)remove(members.getLast().slot);
            if(count>10 && size()<count) {
                if(job!=null)for(var m:members)m.setJob(job);
                pending=count-size();arrivals=new SpawnArea(player);
                session.message("Adding "+pending+(pending==1?" helper":" helpers")+" • "+initial.title());
                return;
            }
            while(size()<count && add(initial)){}
        }finally {grouping=false;}
        if(job!=null)all(job);
        else if(count>0 || !members.isEmpty())session.message(size()+" helpers • "+initial.title());
    }
    void resize(int count){resize(count,null);}
    void remove(int id) {
        if(id==0 && pending>0) {
            if(--pending==0)arrivals=null;
            session.message((size()+pending)+" helpers selected");return;
        }
        if(id==0 && !members.isEmpty())id=members.getLast().slot;
        Member m=member(id);
        if(m==null){session.message("No such helper.");return;}
        members.remove(m);
        if(m.bot.level()==player.level() && m.bot.distanceToSqr(player)<12 && m.bot.hasLineOfSight(player))
            m.pass(stack->true);
        m.end();
        if(!grouping)session.message(m.bot.getPlainTextName()+" left • "+m.bot.blockPosition().toShortString());
    }
    void afterPack() {
        for(var m:members){m.w.reset();m.delivering=false;}
    }
    void idle() {
        for(var m:members) {m.w.hands.stop();m.bot.idle();m.bot.stopUsingItem();}
    }
    void tick() {
        admitBatch();
        if(!pickups.isEmpty())pickups.entrySet().removeIf(e->!e.getValue().collecting(e.getKey()));
        if(members.isEmpty()){lastPoint=player.blockPosition();lastWorld=player.level();return;}
        if(lastWorld!=player.level()) {
            int order=0;
            for(var m:members) if(m.bot.level()==lastWorld && (m.job()!=Job.SPEEDRUNNER || m.post!=null)) {
                m.portal=lastPoint;
                m.depart=m.bot.tickCount+order++*12;
                m.w.reset();
                m.clearPost();
            }
            lastWorld=player.level();
        }
        lastPoint=player.blockPosition();
        for(int i=members.size()-1;i>=0;i--) {
            var m=members.get(i);
            if(!m.bot.isAlive() || m.bot.isRemoved() || m.failed) {
                members.remove(i);m.end();
                session.message(m.bot.getPlainTextName()+(m.bot.getHealth()<=0?" fell":" left the team")+" • "+m.bot.blockPosition().toShortString());
            }
        }
        sites.clear();
        var next=session.runner==null?null:session.runner.trip.site();
        if(next!=null) {
            if(currentSite==null)AstraPlay.note(player.getPlainTextName()+" • Portal site reserved • team on guard");
            sites.add(next);
        }
        currentSite=next;
        for(Member m:members) if(m.job()==Job.SPEEDRUNNER) {
            var site=m.r.trip.site();
            if(site!=null)sites.add(site);
        }
        int n=members.size();
        long end=System.nanoTime()+Math.min(3_800_000L,1_600_000L+n*340_000L);
        for(int k=0;k<n;k++) {
            Member m=members.get((player.tickCount/2+k)%n);
            try {
                boolean action=m.w.hands.digging!=null || m.fighting || m.bot.isUsingItem() ||
                    currentSite!=null && currentSite.level()==m.bot.level() && currentSite.near(m.bot.position(),.15);
                if(k>0 && !action && ((m.bot.tickCount+m.slot)%2!=0 || System.nanoTime()>end)) {
                    if(m.bot.tickCount-m.lastWork>2)m.bot.idle();
                    continue;
                }
                m.lastWork=m.bot.tickCount;m.work();
            } catch(RuntimeException ex) {
                AstraPlay.LOG.warn("Helper stopped",ex);
                m.failed=true;m.bot.idle();
            }
        }
    }

    @Override public void close() {
        for(Member m:members)try {m.end();}catch(RuntimeException ex){AstraPlay.LOG.warn("Helper cleanup",ex);}
        members.clear();pickups.clear();pending=0;arrivals=null;
        lead.join(null);
    }
    private boolean ally(net.minecraft.world.entity.Entity e) {
        if(e==player || e==session.owner)return true;
        for(Member m:members)if(e==m.bot)return true;
        return false;
    }

    private final class Member {
        final int slot;
        final Avatar bot;
        final Worker w;
        final Runner r;
        final Bag bag;
        Job role,last;
        BlockPos portal,spreadTo,post;
        PortalSite assigned;
        int postAt,depart;
        int spreadUntil;
        int deliveryStart,miss,guardScan,lastWork,announced;
        boolean failed;
        boolean delivering,fighting;
        Mob threat;
        final List<ItemStack> recovered=new ArrayList<>();
        Member(int slot,Avatar bot,Job job) {
            this.slot=slot;this.bot=bot;role=job;
            w=new Worker(bot);r=new Runner(w);bag=w.bag;bag.link=session.supplies;w.join(Crew.this);
            bot.onCollect=drop->{
                if(session.runner!=null && session.runner.trip.fromBuilder(drop.getId()))
                    recovered.add(drop.getItem().copy());
            };
        }
        void setJob(Job next) {
            clearPost();role=next;w.reset();last=null;delivering=fighting=false;
            portal=null;guardScan=0;threat=null;bot.stopUsingItem();bot.idle();
        }
        Job job() {
            if(role!=Job.AUTO)return role;
            if(session.runner==null)return Job.GUARD;
            if(slot>10) {
                // Repeat a mix of gathering and independent running jobs, rather
                // than sending every extra helper to stand beside the leader.
                if(last==Job.SPEEDRUNNER || slot%10>=5)return Job.SPEEDRUNNER;
                if(player.level().dimension()!=Level.OVERWORLD)return Job.GUARD;
                return switch(slot%10) {
                    case 1 -> session.runner.best<5?Job.WOOD:Job.SPEEDRUNNER;
                    case 2 -> session.runner.best<7?Job.MINER:Job.SPEEDRUNNER;
                    case 3 -> session.runner.best<6?Job.FOOD:Job.SPEEDRUNNER;
                    default -> Job.GUARD;
                };
            }
            if(slot==5 || slot==6 || slot==10 || slot>=4 && last==Job.SPEEDRUNNER)return Job.SPEEDRUNNER;
            if(player.level().dimension()!=Level.OVERWORLD)return Job.GUARD;
            int stage=session.runner.best;
            if(stage>=7 && stage<10){
                if(slot==1 && player.getY()>40 && lead.bag.count(ItemTags.LOGS_THAT_BURN)<4)return Job.WOOD;
                if(slot==2 && (player.getArmorValue()<15 || lead.bag.count(ItemTags.STONE_TOOL_MATERIALS)<28))return Job.MINER;
                if(slot==3 && player.getY()>35 && lead.bag.count(Bag::edible)<5)return Job.FOOD;
            }
            return switch(slot) {
                case 1 -> stage<5 && (stage<3 || player.getY()>32)?Job.WOOD:stage<=7 && player.getY()>50 && lead.bag.count(Bag::edible)<5?Job.FOOD:Job.GUARD;
                case 2 -> stage<6 || stage==7 && session.runner.ironForArmor()>0?Job.MINER:Job.GUARD;
                case 4 -> stage<8 && lead.bag.count(Bag::edible)<8?Job.FOOD:Job.SPEEDRUNNER;
                case 7 -> stage<6 || stage==7 && session.runner.ironForArmor()>0?Job.MINER:Job.SPEEDRUNNER;
                case 8 -> stage<5 && lead.bag.count(ItemTags.LOGS_THAT_BURN)<6?Job.WOOD:Job.SPEEDRUNNER;
                default -> Job.GUARD;
            };
        }
        void end(){w.hands.stop();bot.retire();}
        void clearPost(){
            post=null;assigned=null;postAt=0;w.nav.avoidSite(null);w.recovery.clear();
        }
        boolean freePost(PortalSite site,BlockPos p) {
            if(p==null || !Terrain.stand(bot.level(),p) || !bot.level().getFluidState(p).isEmpty() ||
               site.near(Vec3.atBottomCenterOf(p),.65))return false;
            for(var other:members) if(other!=this && other.bot.level()==bot.level() &&
                (other.post!=null && other.post.distSqr(p)<2.25 || other.bot.position().distanceToSqr(Vec3.atBottomCenterOf(p))<1.35))return false;
            return bot.level().noCollision(bot,bot.getBoundingBox().move(Vec3.atBottomCenterOf(p).subtract(bot.position())));
        }
        void findPost(PortalSite site) {
            post=null;postAt=bot.tickCount;
            BlockPos origin=site.face();
            double angle=slot*2.39996;
            double best=Double.MAX_VALUE;
            for(int j=0;j<36;j++) {
                double t=angle+(j%12)*Math.PI/6;
                double radius=3.85+(j/12)*1.12;
                int dx=(int)Math.round(Math.cos(t)*radius),dz=(int)Math.round(Math.sin(t)*radius);
                var p=Terrain.landing(bot.level(),origin.offset(dx,bot.blockPosition().getY()-origin.getY(),dz),2);
                if(!freePost(site,p))continue;
                Vec3 dest=Vec3.atBottomCenterOf(p);
                double cost=dest.distanceToSqr(bot.position())+Math.abs(bot.getY()-dest.y)*4+(1-Math.cos(t-angle))*3;
                if(cost>=best)continue;
                if(!Terrain.clear(bot,dest.add(0,1.1,0)))cost+=24;
                if(cost<best){post=p;best=cost;}
            }
            w.nav.reset();
        }
        void yieldToBuilder(PortalSite site) {
            w.begin();
            if(w.escapeHazard())return;
            w.hands.stop();
            if(!site.equals(assigned)) {
                assigned=site;post=null;postAt=0;w.nav.avoidSite(site);w.combat.release();
                w.recovery.clear();delivering=fighting=false;
            }
            if(site.builder()==player && session.runner!=null && session.runner.trip.needsScaffold() &&
               job()!=Job.SPEEDRUNNER && bot.distanceToSqr(player)<11 && bot.hasLineOfSight(player) &&
               bag.count(ItemTags.STONE_TOOL_MATERIALS)>0)pass(s->s.is(ItemTags.STONE_TOOL_MATERIALS));
            boolean inside=site.near(bot.position(),.25);
            if(post!=null && !freePost(site,post))post=null;
            if(post==null && (postAt==0 || bot.tickCount-postAt>=12) || inside && bot.tickCount-postAt>46)findPost(site);
            if(post!=null && bot.position().distanceToSqr(Vec3.atBottomCenterOf(post))>.48) {
                w.action=inside?"Clearing portal site":"Moving to guard post";
                if(!w.nav.go(post,.48)){post=null;postAt=0;}
                return;
            }
            if(inside) {
                // A narrow ledge might have no full ring. Take one safe step
                // away from the builder instead of walking into a drop.
                BlockPos from=bot.blockPosition(),choice=null;
                double best=from.distSqr(site.face())+from.distSqr(site.step());
                for(var d:net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    var q=Terrain.landing(bot.level(),from.relative(d),1);
                    if(q==null || !bot.level().getFluidState(q).isEmpty())continue;
                    double dist=q.distSqr(site.face())+q.distSqr(site.step());
                    if(dist>best){choice=q;best=dist;}
                }
                w.action="Clearing portal site";
                if(choice!=null)w.nav.go(choice,.28);
                return;
            }
            if(bag.eat()){w.action="Eating on watch";return;}
            // Protect the builder from outside. Never chase a threat through the frame.
            if(bot.tickCount>=guardScan){
                guardScan=bot.tickCount+9;
                threat=bot.level().getEntitiesOfClass(Mob.class,bot.getBoundingBox().inflate(5),
                    m->m instanceof Enemy && m.isAlive() && !m.hasCustomName() && ally(m.getTarget()) && bot.hasLineOfSight(m))
                    .stream().min(Comparator.comparingDouble(m->bot.distanceToSqr(m))).orElse(null);
            }
            fighting=threat!=null && threat.level()==bot.level() && threat.isAlive() && bot.distanceToSqr(threat)<25;
            if(fighting) {
                w.combat.fight(threat);bot.idle();w.action="Defending portal";
            } else {
                w.combat.release();bot.look(site.builder().getEyePosition());
                w.action="Guarding portal";
            }
        }
        void work() {
            Job job=job();
            var site=prioritySite(this);
            if(site!=null) {yieldToBuilder(site);return;}
            if(assigned!=null){clearPost();w.reset();}
            if(portal!=null && bot.level()!=player.level()){
                w.begin();
                if(w.escapeHazard())return;
                if(bot.tickCount<depart) {w.action="Waiting for portal";return;}
                w.action="Following through portal";
                if(bot.blockPosition().distSqr(portal)<55*55) {
                    Vec3 d=Vec3.atBottomCenterOf(portal).subtract(bot.position());
                    if(d.horizontalDistance()<1.6 && Math.abs(d.y)<2 &&
                       Terrain.clear(bot,Vec3.atBottomCenterOf(portal).add(0,1,0))) {
                        if(d.horizontalDistance()>0.16)bot.steer(d,0.6,false,d.y>0.4);
                    } else if(!w.recovery.check(null,false) && !w.travel(portal,0.25,false))w.nav.reset();
                }
                return;
            }
            if(job==Job.SPEEDRUNNER) {
                if(last!=job){w.reset();last=job;AstraPlay.note(bot.getPlainTextName()+" • Speedrunner");}
                portal=null;delivering=false;
                if(session.runner!=null && player.level()==bot.level())r.useStation(session.runner.station());
                w.combat.stance=lead.combat.stance;
                r.tick();
                fighting=bot.tickCount-w.combat.lastSwing<12;
                if(r.best>announced){
                    announced=r.best;
                    AstraPlay.note(bot.getPlainTextName()+" • "+r.milestone);
                }
                if(r.trip.finished)victory=bot.getPlainTextName()+" defeated the dragon";
                return;
            }
            w.begin();
            // A long detour or a blocked doorway is not a death. Keep the
            // helper, its identity and its pack until it can regroup.
            if(w.escapeHazard())return;
            if(bot.level()!=player.level()) {
                if(!protect(Job.GUARD))w.action=bag.eat()?"Eating":"Waiting for team";
                return;
            }
            portal=null;
            double distance=bot.distanceToSqr(player);
            if(job!=last) {
                w.reset();last=job;threat=null;
                AstraPlay.note(bot.getPlainTextName()+" • "+job.title());
            }
            if(protect(job))return;
            if(w.recovery.check(null,session.runner!=null && job!=Job.GUARD)){delivering=false;miss=bot.tickCount+10;return;}
            if(bag.eat()) {w.action="Eating";return;}
            if(w.gear.nearby())return;
            if(distance>26*26) {follow("Regrouping");return;}
            Predicate<ItemStack> supplies=stack->stack.is(ItemTags.LOGS_THAT_BURN) || stack.is(Items.RAW_IRON)
                    || stack.is(Items.IRON_INGOT) || stack.is(ItemTags.COALS) || stack.is(Items.FLINT) ||
                    stack.is(Items.ARROW) || stack.is(Items.STRING) || stack.is(Items.FEATHER) || Bag.edible(stack);
            boolean startingMiner=job==Job.MINER && !bag.has(Items.STONE_PICKAXE) && !bag.has(Items.IRON_PICKAXE);
            boolean blocks=job==Job.MINER && !startingMiner && session.runner!=null && session.runner.best>=7 &&
                    lead.bag.count(ItemTags.STONE_TOOL_MATERIALS)<28 && bag.count(ItemTags.STONE_TOOL_MATERIALS)>=6;
            if(blocks)supplies=supplies.or(stack->stack.is(ItemTags.STONE_TOOL_MATERIALS));
            boolean ready=blocks || bag.has(Items.RAW_IRON) || bag.has(Items.IRON_INGOT) || bag.has(Items.FLINT) ||
                    bag.has(ItemTags.COALS) || bag.count(Bag::edible)>=2 || bag.count(Items.ARROW)>0 ||
                    bag.count(Items.STRING)>0 || bag.count(ItemTags.LOGS_THAT_BURN)>=(job==Job.WOOD?2:1) && !startingMiner;
            if(session.supplies.includes(player) && session.supplies.includes(bot)){
                // Linked materials already count at the destination.
                delivering=false;ready=false;
            }
            if(ready && !delivering && bot.tickCount>miss) {
                delivering=true;deliveryStart=bot.tickCount;
            }
            if(delivering) {
                if(distance<11 && bot.hasLineOfSight(player)) {
                    pass(supplies);
                    delivering=false;miss=bot.tickCount+32;w.nav.reset();
                    return;
                }
                if(bot.tickCount-deliveryStart<470) {
                    w.action="Bringing supplies";
                    if(!w.travel(player.blockPosition(),1.2,session.runner!=null))w.nav.reset();
                    return;
                }
                delivering=false;miss=bot.tickCount+75;
            }
            if(job==Job.WOOD && lead.bag.count(ItemTags.LOGS_THAT_BURN)<10) {
                w.gather(Survey.Find.LOG);return;
            }
            if(job==Job.MINER) {
                if(session.runner!=null)r.useStation(session.runner.station());
                if(!r.starter(true))return;
                int count=lead.bag.count(Items.RAW_IRON)+lead.bag.count(Items.IRON_INGOT);
                if(count<7 && (session.runner==null || session.runner.best<5) || session.runner!=null && session.runner.best==7 && count<session.runner.ironForArmor()) {w.gather(Survey.Find.IRON);return;}
                if(session.runner!=null && session.runner.best>=7 && session.runner.best<10) {
                    if(player.getArmorValue()<15 && count<8 && lead.gear.mode!=Gear.Mode.MANUAL){w.gather(Survey.Find.IRON);return;}
                    if(lead.bag.count(ItemTags.STONE_TOOL_MATERIALS)<28){w.gather(Survey.Find.STONE);return;}
                }
                if(!lead.bag.has(ItemTags.COALS) && !bag.has(ItemTags.COALS)){w.gather(Survey.Find.COAL);return;}
            }
            if(job==Job.FOOD && lead.bag.count(Bag::edible)<10 && r.forage(false))return;
            if(w.collect(stack->stack.is(Items.ARROW) || stack.is(Items.STRING) || stack.is(Items.FEATHER),5))return;
            if(members.size()>12 && slot>6 && distance<26*26){
                // Keep the inner ring free for deliveries, pickups and crafting.
                double theta=slot*2.39996;
                double radius=3+Math.sqrt(slot)*.78;
                var goal=player.blockPosition().offset((int)Math.round(Math.cos(theta)*radius),0,(int)Math.round(Math.sin(theta)*radius));
                var post=Terrain.landing(bot.level(),goal,3);
                if(post!=null && bot.level().getFluidState(post).isEmpty()){
                    if(bot.blockPosition().distSqr(post)>3.5) {
                        w.action="Covering team";
                        if(w.nav.go(post,1.25))return;
                    }else{w.action="Guarding";bot.look(player.getEyePosition());return;}
                }
            }
            if(distance>20)follow("Following");
            else {
                w.action=job==Job.GUARD?"Guarding":"Standing by";
                bot.look(player.getEyePosition());
                if(bot.onGround() && (distance<3.4 || bot.tickCount<spreadUntil ||
                        (bot.tickCount+slot)%32<3 && !bot.level().getEntitiesOfClass(Avatar.class,
                            bot.getBoundingBox().inflate(.6),other->other!=bot && other.isAlive()).isEmpty())) {
                    if(spreadUntil<=bot.tickCount || spreadTo==null){
                        double a=(slot*2.4+bot.tickCount/55);
                        spreadTo=null;
                        for(int i=0;i<8;i++) {
                            var q=player.blockPosition().offset((int)Math.round(Math.cos(a+i*.785)*3),0,(int)Math.round(Math.sin(a+i*.785)*3));
                            var cell=Terrain.landing(bot.level(),q,1);
                            if(cell!=null && Terrain.clear(bot,Vec3.atCenterOf(cell).add(0,.5,0)) &&
                               bot.level().getEntitiesOfClass(Avatar.class,new net.minecraft.world.phys.AABB(cell).inflate(.3),e->e!=bot).isEmpty()){
                                spreadTo=cell;spreadUntil=bot.tickCount+20;break;
                            }
                        }
                    }
                    if(spreadTo!=null){w.nav.go(spreadTo,.5);w.action="Making room";}
                }
            }
        }
        void follow(String text) {
            w.action=text;
            if(!w.nav.go(player.blockPosition(),2.4)) {
                if(session.runner!=null && Math.abs(bot.getY()-player.getY())>2)w.excavate(player.blockPosition());
                w.nav.reset();
            }
        }
        boolean protect(Job job) {
            if(bot.tickCount>=guardScan || threat!=null && !threat.isAlive()) {
                guardScan=bot.tickCount+7;
                int range=job==Job.GUARD?13:6;
                threat=bot.level().getEntitiesOfClass(Mob.class,bot.getBoundingBox().inflate(range),
                        m->m instanceof Enemy && m.isAlive() && !m.hasCustomName() && ally(m.getTarget()) && bot.hasLineOfSight(m))
                        .stream().min(Comparator.comparingDouble(m->bot.distanceToSqr(m))).orElse(null);
            }
            fighting=threat!=null && threat.isAlive() && threat.level()==bot.level() && bot.distanceToSqr(threat)<18*18;
            if(!fighting){w.combat.release();return false;}
            w.combat.stance=lead.combat.stance;
            w.combat.fight(threat);w.action="Protecting team";return true;
        }

        void pass(Predicate<ItemStack> select) {
            int n=0;String name="";
            for(int i=0;i<net.minecraft.world.entity.player.Inventory.INVENTORY_SIZE;i++) {
                ItemStack stack=bag.inv.getItem(i);
                if(stack.isEmpty() || !select.test(stack))continue;
                int before=stack.getCount();
                String label=stack.getItemName().getString();
                if(!lead.bag.makeRoom(stack))continue;
                lead.bag.inv.add(stack);
                int handed=before-stack.getCount();
                if(handed>0) {n+=handed;if(name.isEmpty())name=label;else name="supplies";}
            }
            if(n>0) {
                bot.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
                bag.inv.setChanged();lead.bag.inv.setChanged();
                total+=n;w.action="Delivered "+name;
                AstraPlay.note(bot.getPlainTextName()+" handed over "+n+" "+name);
            } else w.action="No room for supplies";
        }
    }
}
