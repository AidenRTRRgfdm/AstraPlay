package dev.astraplay;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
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
    final TeamBenches benches=new TeamBenches();
    final FortressRoute fortresses;
    private int planAt,nextHelper;
    private boolean needStone,needCoal,needWood;
    private final java.util.Map<Integer,Member> hunts=new java.util.HashMap<>();
    private Worker lead;
    private ServerPlayer player;
    private final List<Member> members=new ArrayList<>();
    // A dropped log can attract dozens of nearby runners. Only one should
    // chase it. Natural pickups and a successor's recovery of drops still work.
    private final java.util.Map<Integer,Worker> pickups=new java.util.HashMap<>();
    boolean endMiner(Worker w){
        if(w==lead)return true;
        int n=0;
        for(var m:members)if(m.bot.level()==w.bot.level() && m.job()==Job.SPEEDRUNNER){
            if(m.w==w)return true;
            if(++n>=3)break;
        }
        return false;
    }
    boolean canBuildHere(Worker w){
        if(lead!=w && lead.bridge.busy() && lead.bot.level()==w.bot.level() && lead.bot.distanceToSqr(w.bot)<100)return false;
        for(var m:members)if(m.w!=w && m.w.bridge.busy() && m.bot.level()==w.bot.level() &&
                m.bot.distanceToSqr(w.bot)<100)return false;
        return true;
    }
    boolean available(Worker w,int drop){
        Worker owner=pickups.get(drop);
        return owner==null || owner==w || !owner.collecting(drop);
    }
    void claim(Worker w,int drop){if(size()>1)pickups.put(drop,w);}
    boolean crowded(Worker w) {
        var a=w.bot;
        if(a!=player && player.level()==a.level() && a.distanceToSqr(player)<2.25)return true;
        for(var m:members)if(m.bot!=a && m.bot.level()==a.level() && a.distanceToSqr(m.bot)<2.25)return true;
        return false;
    }
    private int total;
    private final List<PortalSite> sites=new ArrayList<>();
    private PortalSite currentSite;
    // A shared pack has one set of frame materials. Give the lead first use
    // and keep helpers from mining back a partly built frame.
    boolean sharesBuilder(Worker w){
        return w!=lead && session.runner!=null && w.bot.level()==player.level() &&
            player instanceof Avatar a && a.shared!=null && w.bot instanceof Avatar helper && helper.shared==a.shared;
    }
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
    private PortalTransit passage;

    void crossTogether(Worker starter,PortalTransit gate) {
        if(starter!=lead || members.isEmpty())return;
        if(!gate.equals(passage)) {
            passage=gate;
            AstraPlay.note(player.getPlainTextName()+" • Team entering Nether portal");
        }
        for(var m:members)if(m.bot.level()==gate.world() && !gate.equals(m.crossing)) {
            m.clearPost();m.w.reset();m.w.combat.release();m.bot.stopUsingItem();
            m.fighting=m.delivering=false;
            m.crossing=gate;m.portal=gate.entry(m.slot);m.depart=m.bot.tickCount;
            m.exit=m.waitingSpot=null;
        }
    }

    // Give the team the live portal while the leader is still approaching.
    // Don't restart helpers already walking up a lane when the leader crosses.
    void enterEnd(Worker starter,ServerLevel world,BlockPos center){
        if(starter!=lead || center==null)return;
        for(var m:members)if(m.bot.level()==world && !center.equals(m.portal)){
            m.clearPost();m.w.reset();m.w.combat.release();m.bot.stopUsingItem();
            m.fighting=m.delivering=false;m.exit=m.waitingSpot=null;
            m.crossing=null;m.portal=center;
            if(m.bot.blockPosition().distSqr(center)<=100)m.bot.crossing();
        }
    }

    Crew(Session s) {
        session=s;lead=s.first;player=lead.bot;
        fortresses=s.supplies.fortresses;
        lastWorld=player.level();lastPoint=player.blockPosition();
        lead.join(this);
    }

    CompoundTag saveCrew() {
        var tag=new CompoundTag();
        tag.putString("initial",initial.name());
        tag.putInt("pending",pending);
        tag.putInt("delivered",total);
        TaskState.deadline(tag,"plan",player.tickCount,planAt);
        tag.putBoolean("wood",needWood);
        tag.putBoolean("stone",needStone);
        tag.putBoolean("coal",needCoal);
        tag.putString("victory",victory);
        tag.store("lastWorld",Level.RESOURCE_KEY_CODEC,lastWorld.dimension());
        tag.putLong("lastPoint",lastPoint.asLong());
        if(passage!=null)tag.put("passage",passage.saveGate());
        var helpers=new ListTag();
        for(var member:members)if(member.bot.isAlive() && !member.bot.isRemoved())
            helpers.add(member.saveMember());
        tag.put("helpers",helpers);
        return tag;
    }

    void loadCrew(CompoundTag tag,Map<UUID,Avatar> actors) {
        var server=player.level().getServer();
        var helpers=tag.getListOrEmpty("helpers");
        pending=tag.getIntOr("pending",0);
        if(!members.isEmpty() || pending<0 || pending>LIMIT || helpers.size()>LIMIT-pending)
            throw new IllegalArgumentException("Invalid saved team size");
        initial=TaskState.choice(tag,"initial",Job.class,Job.AUTO);
        total=TaskState.number(tag,"delivered",Integer.MAX_VALUE);
        victory=tag.getStringOr("victory","");
        var level=tag.read("lastWorld",Level.RESOURCE_KEY_CODEC).map(server::getLevel).orElse(null);
        var pos=tag.getLong("lastPoint").map(BlockPos::of).orElse(null);
        if(level!=null && pos!=null && level.isInWorldBounds(pos)){lastWorld=level;lastPoint=pos;}
        passage=PortalTransit.loadGate(server,tag.getCompoundOrEmpty("passage"));
        var seen=new HashSet<UUID>();
        if(player instanceof Avatar && actors.get(player.getUUID())==player)seen.add(player.getUUID());
        for(int i=0;i<helpers.size();i++) {
            var saved=helpers.getCompound(i).orElseThrow();
            int slot=saved.getIntOr("slot",0);
            var id=saved.read("id",UUIDUtil.CODEC).orElseThrow();
            var bot=actors.get(id);
            if(slot<1 || slot>LIMIT || member(slot)!=null || bot==null || !seen.add(id))
                throw new IllegalArgumentException("Missing or duplicate helper");
            bot.helper=true;
            var member=new Member(slot,bot,TaskState.choice(saved,"role",Job.class,Job.AUTO));
            member.loadMember(saved,actors);
            members.add(member);
        }
        if(seen.size()!=actors.size())throw new IllegalArgumentException("Unexpected helper");
        arrivals=pending>0?new SpawnArea(player):null;
        // Keep the current assignments until the next normal supply check.
        planAt=TaskState.until(tag,"plan",player.tickCount,20);
        needWood=tag.getBooleanOr("wood",false);
        needStone=tag.getBooleanOr("stone",false);
        needCoal=tag.getBooleanOr("coal",false);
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
        members.remove(next);planAt=0;hunts.clear();
        lead.hands.stop();lead.join(null);
        boolean independent=next.job()==Job.SPEEDRUNNER;
        next.clearPost();
        if(!independent)next.w.reset();
        lead=next.w;player=next.bot;next.bot.helper=false;next.bot.onCollect=null;
        lastPoint=player.blockPosition();lastWorld=player.level();
        sites.clear();currentSite=null;passage=null;
        for(var m:members) {
            m.delivering=false;m.clearPost();m.recovered.clear();
            if(m.bot.level()==player.level()){m.portal=null;m.crossing=null;}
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
        return members.stream().map(m->"#"+m.slot+" "+m.assignment()+" • "+(int)Math.ceil(m.bot.getHealth())+" HP • "+m.w.action).toList();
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
        if(!grouping)session.message(m.bot.getPlainTextName()+" joined • "+m.role.title());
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
            session.supplies.joined(bot,m.w.gear);bot.join();
            if(session.creativeHelpers)bot.creative(true);
            bot.look(player.getEyePosition());
            members.add(m);planAt=0;
        } catch(RuntimeException error) {bot.retire();throw error;}
        return m;
    }

    void assign(int id,Job job) {
        Member member=member(id);
        if(member==null){session.message("Use /astra team to see active helper numbers.");return;}
        member.setJob(job);
        session.message(member.bot.getPlainTextName()+" • "+member.role.title());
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
        members.remove(m);planAt=0;
        if(m.bot.level()==player.level() && m.bot.distanceToSqr(player)<12 && m.bot.hasLineOfSight(player))
            m.pass(stack->true);
        m.end();
        if(!grouping)session.message(m.bot.getPlainTextName()+" left • "+m.bot.blockPosition().toShortString());
    }
    void afterPack() {
        planAt=0;
        for(var m:members){m.w.reset();m.delivering=false;}
    }
    void idle() {
        for(var m:members) {m.w.hands.stop();m.w.boat.stop();m.bot.idle();m.bot.stopUsingItem();}
    }
    void tick() {
        admitBatch();
        if(!pickups.isEmpty())pickups.entrySet().removeIf(e->!e.getValue().collecting(e.getKey()));
        if(members.isEmpty()){lastPoint=player.blockPosition();lastWorld=player.level();return;}
        if(lastWorld!=player.level()) {
            // A player can step into an existing frame without the runner planning it.
            var gate=PortalTransit.near(lastWorld,lastPoint);
            if(gate!=null && player.level().dimension()!=Level.END)crossTogether(lead,gate);
            else if(player.level().dimension()==Level.END) {
                enterEnd(lead,lastWorld,EndEntry.find(lastWorld,lastPoint));
            }
            passage=null;lastWorld=player.level();planAt=0;
        } else if(session.self && session.runner==null && !player.isOnPortalCooldown() && PortalTransit.lit(player.level(),player.blockPosition())) {
            crossTogether(lead,PortalTransit.at(player.level(),player.blockPosition()));
            if(player instanceof Avatar a)a.crossing();
        }
        lastPoint=player.blockPosition();
        for(int i=members.size()-1;i>=0;i--) {
            var m=members.get(i);
            if(!m.bot.isAlive() || m.bot.isRemoved() || m.failed) {
                members.remove(i);m.end();planAt=0;
                session.message(m.bot.getPlainTextName()+(m.bot.getHealth()<=0?" fell":" left the team")+" • "+m.bot.blockPosition().toShortString());
            }
        }
        if(session.project==null && session.formation==null && player.tickCount>=planAt)assignWork();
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
        int first=nextHelper,waiting=-1;
        long end=System.nanoTime()+Math.min(3_800_000L,1_600_000L+n*340_000L);
        for(int k=0;k<n;k++) {
            int index=(first+k)%n;
            Member m=members.get(index);
            try {
                boolean action=m.w.endEntry.active(m.bot.tickCount) || m.w.endLanding.active() || EndLanding.arriving(m.bot) || m.bot.isInWater() || m.w.boat.riding() || m.w.bridge.busy() || m.exit!=null || m.crossing!=null && (m.bot.level()!=m.crossing.world() ||
                    m.bot.blockPosition().distSqr(m.portal)<9) || m.w.hands.digging!=null || m.fighting || m.bot.isUsingItem() ||
                    currentSite!=null && currentSite.level()==m.bot.level() && currentSite.near(m.bot.position(),.15);
                boolean due=(session.project!=null || session.formation!=null) && n<=12 || (m.bot.tickCount+m.slot)%2==0;
                if(k>0 && !action && (!due || System.nanoTime()>end)) {
                    if(due && waiting<0)waiting=index;
                    if(m.bot.tickCount-m.lastWork>2)m.bot.idle();
                    continue;
                }
                m.lastWork=m.bot.tickCount;m.work();
            } catch(RuntimeException ex) {
                AstraPlay.LOG.warn("Helper stopped",ex);
                m.failed=true;m.bot.idle();
            }
        }
        // Resume at the first helper deferred for time. Advancing by only
        // one place every two ticks could leave a large team idle for seconds.
        nextHelper=waiting>=0?waiting:n==0?0:(first+1)%n;
    }

    @Override public void close() {
        for(Member m:members)try {m.end();}catch(RuntimeException ex){AstraPlay.LOG.warn("Helper cleanup",ex);}
        members.clear();pickups.clear();hunts.clear();pending=0;arrivals=null;
        lead.join(null);
    }
    private boolean ally(net.minecraft.world.entity.Entity e) {
        if(e==player || e==session.owner)return true;
        for(Member m:members)if(e==m.bot)return true;
        return false;
    }

    // Check team supplies once a second and when the roster changes. Keep each worker on an unfinished
    // assignment across refreshes, even when other helpers join or die.
    private enum Task {
        TIMBER(Job.WOOD,null), IRON(Job.MINER,Survey.Find.IRON), STONE(Job.MINER,Survey.Find.STONE),
        FUEL(Job.MINER,Survey.Find.COAL), FLINT(Job.MINER,Survey.Find.GRAVEL), FOOD(Job.FOOD,null);
        final Job job;
        final Survey.Find find;
        Task(Job job,Survey.Find find){this.job=job;this.find=find;}
    }
    private void assignWork(){
        planAt=player.tickCount+20;
        hunts.entrySet().removeIf(e->e.getValue().bot.tickCount>=e.getValue().huntUntil);
        var tasks=new ArrayList<Task>();
        var helpers=new ArrayList<Member>();
        var workers=new ArrayList<Avatar>();
        int stage=session.runner==null?0:session.runner.best;
        boolean survival=session.runner!=null && player.level().dimension()==Level.OVERWORLD && stage<10;
        needWood=needStone=needCoal=false;
        if(survival){
            Bag pack=lead.bag;
            int logs=pack.count(ItemTags.LOGS_THAT_BURN);
            int rocks=pack.count(ItemTags.STONE_TOOL_MATERIALS);
            int iron=OreSupply.ironStock(pack);
            int scale=Math.min(6,1+size()/12);
            needWood=(stage<3 || player.getY()>32) && logs<(stage<5?10:4);
            needStone=rocks<(stage<7?20:28);
            needCoal=pack.count(ItemTags.COALS)<2 && stage<8;
            boolean needIron=stage<5 && iron<7 || stage>=5 && stage<=7 && iron<session.runner.ironForArmor();
            boolean food=player.getY()>32 && pack.count(Bag::edible)<8;
            boolean flint=stage<7 && !pack.has(Items.FLINT) && !pack.has(Items.FLINT_AND_STEEL);
            // Prioritize the first tools and furnace fuel. Limit excavations
            // by demand instead of starting another mine for every helper.
            if(needWood)tasks.add(Task.TIMBER);
            if(needIron)tasks.add(Task.IRON);
            if(needStone)tasks.add(Task.STONE);
            if(food)tasks.add(Task.FOOD);
            if(needCoal)tasks.add(Task.FUEL);
            if(flint)tasks.add(Task.FLINT);
            for(int i=1;i<scale;i++){
                if(needWood && logs+i<10)tasks.add(Task.TIMBER);
                if(needIron && iron+i<7)tasks.add(Task.IRON);
                if(needStone && i<3)tasks.add(Task.STONE);
                if(food && i<4)tasks.add(Task.FOOD);
                if(needCoal && i==1)tasks.add(Task.FUEL);
            }
        }
        for(var m:members){
            m.escort=null;
            if(m.role==Job.AUTO){
                if(m.bot.level()==player.level())helpers.add(m);
                else m.task=null;
            } else if(m.bot.level()==player.level() && m.role!=Job.SPEEDRUNNER && m.role!=Job.GUARD){
                // A manually assigned worker already covers one request.
                for(int i=0;i<tasks.size();i++)if(tasks.get(i).job==m.role){tasks.remove(i);break;}
                workers.add(m.bot);
            }
        }
        if(tasks.size()>helpers.size())tasks.subList(helpers.size(),tasks.size()).clear();
        for(var m:helpers)if(m.task!=null && !tasks.remove(m.task))m.task=null;
        for(var m:helpers) {
            if(m.task==null && !tasks.isEmpty())m.task=tasks.removeFirst();
            if(m.task!=null)workers.add(m.bot);
        }
        // Cover the actual gathering parties. Spare guards spread around the
        // leader rather than walking down the same shaft or crowding the table.
        int i=0;
        if(!workers.isEmpty())for(var m:helpers)if(m.task==null && i<workers.size()*2)
            m.escort=workers.get(i++%workers.size());
    }

    boolean canHunt(ServerPlayer hunter,Mob animal){
        var other=hunts.get(animal.getId());
        return other==null || other.bot==hunter || !other.bot.isAlive() || other.bot.tickCount>=other.huntUntil;
    }
    void hunting(ServerPlayer hunter,Mob animal){
        for(var m:members)if(m.bot==hunter){
            m.huntUntil=hunter.tickCount+16;hunts.put(animal.getId(),m);break;
        }
    }

    private static boolean routeItem(ItemStack stack){
        return stack.is(Items.BLAZE_ROD) || stack.is(Items.BLAZE_POWDER) || stack.is(Items.ENDER_PEARL) ||
                stack.is(Items.ENDER_EYE) || stack.is(Items.OBSIDIAN) || stack.is(Items.DIAMOND) || OreSupply.diamondOre(stack);
    }
    private final class Member {
        final int slot;
        final Avatar bot;
        final Worker w;
        final Runner r;
        final Bag bag;
        Job role,last;
        BlockPos portal,spreadTo,post,exit;
        PortalTransit crossing;
        int leaveBy;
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
        CompoundTag saveMember() {
            var tag=new CompoundTag();
            tag.putInt("slot",slot);
            tag.store("id",UUIDUtil.CODEC,bot.getUUID());
            tag.putString("role",role.name());
            if(last!=null)tag.putString("last",last.name());
            if(task!=null)tag.putString("task",task.name());
            if(escort!=null)tag.store("escort",UUIDUtil.CODEC,escort.getUUID());
            if(assigned!=null && assigned.level()==bot.level()) {
                tag.store("builder",UUIDUtil.CODEC,assigned.builder().getUUID());
                TaskState.put(tag,"face",assigned.face());
                TaskState.put(tag,"step",assigned.step());
                TaskState.put(tag,"post",post);
            }
            tag.put("work",w.saveTask());
            tag.put("run",r.saveTask());
            tag.putInt("announced",announced);
            int t=bot.tickCount;
            if(delivering)tag.putInt("deliveryAge",t-deliveryStart);
            TaskState.deadline(tag,"deliveryDelay",t,miss);
            TaskState.deadline(tag,"aid",t,aidAt);
            if(!recovered.isEmpty()) {
                var ops=bot.registryAccess().createSerializationContext(NbtOps.INSTANCE);
                tag.store("receipts",ItemStack.CODEC.listOf(),ops,recovered);
            }
            if(crossing!=null) {
                tag.put("crossing",crossing.saveGate());
                tag.putInt("departed",t-depart);
            } else TaskState.put(tag,"endPortal",portal);
            TaskState.put(tag,"exit",exit);
            TaskState.deadline(tag,"leave",t,leaveBy);
            return tag;
        }
        void loadMember(CompoundTag tag,Map<UUID,Avatar> actors) {
            last=TaskState.choice(tag,"last",Job.class,null);
            task=TaskState.choice(tag,"task",Task.class,null);
            w.loadTask(tag.getCompoundOrEmpty("work"));
            r.loadTask(tag.getCompoundOrEmpty("run"));
            escort=tag.read("escort",UUIDUtil.CODEC).map(actors::get).orElse(null);
            if(tag.contains("builder")) {
                var id=tag.read("builder",UUIDUtil.CODEC).orElseThrow();
                var builder=player.getUUID().equals(id)?player:actors.get(id);
                var face=TaskState.pos(tag,"face",bot,32);
                var step=TaskState.pos(tag,"step",bot,32);
                if(builder!=null && builder!=bot && builder.level()==bot.level() && face!=null && step!=null) {
                    assigned=new PortalSite(builder,face,step);
                    post=TaskState.pos(tag,"post",bot,16);
                    w.nav.avoidSite(assigned);
                }
            }
            announced=TaskState.number(tag,"announced",17);
            int t=bot.tickCount;
            delivering=tag.contains("deliveryAge");
            deliveryStart=t-TaskState.number(tag,"deliveryAge",470);
            miss=TaskState.until(tag,"deliveryDelay",t,75);
            aidAt=TaskState.until(tag,"aid",t,32);
            if(tag.contains("receipts")) {
                // Receipts identify supplies to return. recoverDrops moves the actual inventory stacks.
                var ops=bot.registryAccess().createSerializationContext(NbtOps.INSTANCE);
                tag.read("receipts",ItemStack.CODEC.listOf(),ops).ifPresent(recovered::addAll);
            }
            crossing=PortalTransit.loadGate(bot.level().getServer(),tag.getCompoundOrEmpty("crossing"));
            portal=crossing!=null?crossing.entry(slot):TaskState.pos(tag,"endPortal",bot,0);
            depart=t-TaskState.number(tag,"departed",1200);
            leaveBy=TaskState.until(tag,"leave",t,28);
            if(leaveBy>t)exit=TaskState.pos(tag,"exit",bot,8);
        }
        void setJob(Job next) {
            planAt=0;benches.release(bot);clearPost();role=next;task=null;escort=null;w.reset();last=null;delivering=fighting=false;
            portal=exit=null;crossing=null;guardScan=0;threat=null;bot.stopUsingItem();bot.idle();
        }
        Task task;
        Avatar escort;
        int huntUntil,aidAt;
        Job job() {
            if(role==Job.AUTO && bot.level().dimension()==Level.END && session.runner!=null)return Job.SPEEDRUNNER;
            return role!=Job.AUTO?role:task==null?Job.GUARD:task.job;
        }
        String assignment(){
            if(role!=Job.AUTO)return role.title();
            if(delivering)return "Delivery";
            if(escort!=null)return "Escort";
            return task!=null && task.find!=null ? switch(task){
                case IRON -> "Iron miner";
                case STONE -> "Stone miner";
                case FUEL -> "Coal miner";
                case FLINT -> "Flint";
                default -> job().title();
            }:job().title();
        }
        void end(){benches.release(bot);w.hands.stop();bot.retire();}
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
        boolean transit() {
            if(crossing!=null) {
                if(bot.level()!=crossing.world()) {
                    crossing=null;portal=null;w.reset();clearPost();
                    exit=PortalTransit.exit(bot,slot);leaveBy=bot.tickCount+28;
                } else if(bot.level().isLoaded(portal) && !PortalTransit.lit(bot.level(),portal)
                        || bot.tickCount-depart>1200) {
                    crossing=null;portal=null;w.reset();
                } else {
                    w.begin();
                    if(w.escapeHazard() || r.trip.escapeLava())return true;
                    if(bot.isOnPortalCooldown()) {
                        w.action="Portal cooldown";
                        if(PortalTransit.lit(bot.level(),bot.blockPosition())) {
                            var step=PortalTransit.exit(bot,slot);
                            if(step!=null)w.nav.go(step,.3);
                        }
                        return true;
                    }
                    PortalTransit.approach(w,portal,session.runner!=null && bot.tickCount-depart>65);
                    return true;
                }
            }
            if(exit==null && crossing==null && job()!=Job.SPEEDRUNNER &&
                    PortalTransit.lit(bot.level(),bot.blockPosition())) {
                exit=PortalTransit.exit(bot,slot);leaveBy=bot.tickCount+28;
            }
            if(exit==null)return false;
            if(bot.tickCount>=leaveBy || bot.blockPosition().equals(exit) || !Terrain.stand(bot.level(),exit)) {
                exit=null;w.nav.reset();return false;
            }
            w.begin();
            if(w.escapeHazard() || r.trip.escapeLava())return true;
            bot.crossing();w.action="Clearing portal exit";
            if(!w.nav.go(exit,.36))exit=null;
            return true;
        }
        private BlockPos waitingSpot;
        private int spaceAt,spaceUntil;

        // Search outwards along connected floor tiles. A straight ray can
        // see a ledge across lava but cannot tell the bot how to get there.
        BlockPos findSpace() {
            var here=bot.blockPosition();
            var occupied=new java.util.HashSet<BlockPos>();
            if(player.level()==bot.level())occupied.add(player.blockPosition());
            for(var m:members)if(m!=this && m.bot.level()==bot.level()){
                occupied.add(m.bot.blockPosition());
                if(m.waitingSpot!=null && m.bot.tickCount<m.spaceUntil)occupied.add(m.waitingSpot);
            }
            var seen=new java.util.HashSet<BlockPos>();
            var queue=new java.util.ArrayDeque<BlockPos>();
            seen.add(here);queue.add(here);
            BlockPos best=null;
            int score=-1;
            for(int budget=46;!queue.isEmpty() && budget>0;budget--) {
                var p=queue.removeFirst();
                for(int n=0;n<4;n++) {
                    var side=p.relative(net.minecraft.core.Direction.from2DDataValue((slot+n)&3));
                    var q=Terrain.landing(bot.level(),side,1);
                    if(q==null || !seen.add(q) || !bot.level().getFluidState(q.below()).isEmpty() ||
                            bot.level().getBlockState(q.below()).is(net.minecraft.world.level.block.Blocks.NETHER_BRICK_FENCE) ||
                            PortalTransit.lit(bot.level(),q) || q.getY()>p.getY() && !Terrain.open(bot.level(),p.above(2)))continue;
                    queue.addLast(q);
                    if(occupied.contains(q) || q.distSqr(here)<4)continue;
                    int open=0;
                    for(var dir:net.minecraft.core.Direction.Plane.HORIZONTAL) {
                        var other=q.relative(dir);
                        if(!occupied.contains(other) && Terrain.stand(bot.level(),other))open++;
                    }
                    if(open>score){best=q;score=open;}
                    if(open==4)return q;
                }
            }
            return best;
        }
        boolean makeSpace() {
            int t=bot.tickCount;
            if(bot.level().dimension()!=Level.NETHER || w.collectingPriority() || !bot.onGround() || bot.isOnFire() ||
                    bot.isUsingItem() || w.hands.digging!=null || w.bridge.busy() ||
                    t-w.combat.lastSwing<10 || bot.tickCount<spaceAt && waitingSpot==null)return false;
            if(waitingSpot==null || t>=spaceUntil) {
                waitingSpot=null;spaceAt=t+12;
                int crowd=0,rank=0;
                boolean builder=lead.bridge.busy() && player.level()==bot.level() && bot.distanceToSqr(player)<12;
                for(var m:members)if(m!=this && m.bot.level()==bot.level() && bot.distanceToSqr(m.bot)<5) {
                    crowd++;
                    if(m.slot<slot)rank++;
                    if(m.w.bridge.busy())builder=true;
                }
                // Keep the first few fighters at the front. Reserve a different
                // place for everyone backing out through the same opening.
                if(!builder && (crowd<3 || rank<2))return false;
                waitingSpot=findSpace();
                if(waitingSpot==null)return false;
                spaceUntil=t+55;w.nav.reset();
            }
            if(waitingSpot.equals(bot.blockPosition()) || !Terrain.stand(bot.level(),waitingSpot)){
                waitingSpot=null;spaceAt=t+14;return false;
            }
            w.begin();bot.crossing();
            w.action="Making room in the Nether";
            if(!w.nav.go(waitingSpot,.32))waitingSpot=null;
            return true;
        }

        void work() {
            if(session.formation!=null){
                session.formation.move(w);
                return;
            }
            if(session.project!=null) {
                if(session.project.sameWorld(w))session.project.work(w,r);
                else {w.begin();if(!w.escapeHazard() && !r.defend(8))w.action="Build in another dimension";}
                return;
            }
            if(transit() || makeSpace())return;
            Job job=job();
            if(job==Job.SPEEDRUNNER && sharesBuilder(w) && bot.level().dimension()==Level.OVERWORLD &&
                    session.runner.trip.buildingFrame() && currentSite!=null){
                if(currentSite.near(bot.position(),4)){yieldToBuilder(currentSite);return;}
                if(assigned!=null)clearPost();
                w.begin();
                if(w.escapeHazard() || r.defend(6) || bag.eat())return;
                w.hands.stop();w.action="Regrouping at portal";
                w.nav.go(currentSite.face(),5);
                return;
            }
            var site=prioritySite(this);
            if(site!=null) {yieldToBuilder(site);return;}
            if(assigned!=null){clearPost();w.reset();}
            if(portal!=null && bot.level().dimension()==Level.OVERWORLD){
                w.begin();
                if(w.escapeHazard())return;
                if(!bot.level().isLoaded(portal)){
                    w.action="Returning to End portal";
                    if(!w.travel(portal,5,true))w.nav.reset();
                    return;
                }
                if(EndEntry.approach(w,portal))return;
                if(EndEntry.find(bot.level(),portal)==null)portal=null;
                else {w.nav.go(portal,3);return;}
            }
            if(job==Job.SPEEDRUNNER) {
                if(last!=job){w.reset();last=job;AstraPlay.note(bot.getPlainTextName()+" • Speedrunner");}
                portal=null;delivering=false;
                if(session.runner!=null && player.level()==bot.level())r.useStation(session.runner.station());
                w.combat.stance=lead.combat.stance;
                shareSurplus();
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
            if(w.recovery.check(null,session.runner!=null && job==Job.MINER)){delivering=false;miss=bot.tickCount+10;return;}
            if(bag.eat()) {w.action="Eating";return;}
            if(w.gear.nearby())return;
            if(distance>26*26) {follow("Regrouping");return;}
            Predicate<ItemStack> supplies=stack->session.runner!=null && routeItem(stack) ||
                    stack.is(ItemTags.LOGS_THAT_BURN) || OreSupply.iron(stack)
                    || stack.is(Items.IRON_INGOT) || stack.is(ItemTags.COALS) || OreSupply.coalOre(stack) || stack.is(Items.FLINT) ||
                    stack.is(Items.ARROW) || stack.is(Items.STRING) || stack.is(Items.FEATHER) || Bag.edible(stack);
            boolean linked=session.supplies.includes(player) && session.supplies.includes(bot);
            boolean ready=false;
            if(linked)delivering=false;
            else {
                boolean startingMiner=job==Job.MINER && task!=Task.FLINT && !bag.has(Items.STONE_PICKAXE)
                        && !bag.has(Items.IRON_PICKAXE) && !bag.has(Items.DIAMOND_PICKAXE);
                boolean blocks=needStone && !startingMiner && bag.count(ItemTags.STONE_TOOL_MATERIALS)>=(job==Job.MINER?6:1);
                if(blocks)supplies=supplies.or(stack->stack.is(ItemTags.STONE_TOOL_MATERIALS));
                ready=blocks || session.runner!=null && bag.count(Crew::routeItem)>0 || bag.count(OreSupply::iron)>0 || bag.has(Items.IRON_INGOT) || bag.has(Items.FLINT) ||
                        bag.has(ItemTags.COALS) || bag.count(OreSupply::coalOre)>0 || bag.count(Bag::edible)>=(job==Job.FOOD?2:1) || bag.has(Items.ARROW) ||
                        bag.has(Items.STRING) || bag.has(Items.FEATHER) ||
                        !startingMiner && bag.count(ItemTags.LOGS_THAT_BURN)>=(job==Job.WOOD?2:1);
                if(!ready)delivering=false;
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
                    if(!w.travel(player.blockPosition(),1.2,session.runner!=null && job==Job.MINER))w.nav.reset();
                    return;
                }
                delivering=false;miss=bot.tickCount+75;
            }
            if(job==Job.WOOD && (task!=null || lead.bag.count(ItemTags.LOGS_THAT_BURN)<10)) {
                w.gather(Survey.Find.LOG);return;
            }
            if(job==Job.MINER && task==Task.FLINT) {w.gather(Survey.Find.GRAVEL);return;}
            if(job==Job.MINER) {
                // Linked logs belong to the whole team. Prioritize the first
                // pickaxe so several helpers cannot consume its last planks.
                if(linked && task!=null && session.runner.best<2 && !bag.has(ItemTags.PICKAXES)) {
                    if(needWood)w.gather(Survey.Find.LOG);
                    else {w.action="Covering first craft";bot.look(player.getEyePosition());}
                    return;
                }
                if(session.runner!=null)r.useStation(session.runner.station());
                if(!r.starter(true))return;
                if(task!=null){w.gather(task.find);return;}
                int count=OreSupply.ironStock(lead.bag);
                if(count<7 && (session.runner==null || session.runner.best<5) || session.runner!=null && session.runner.best==7 && count<session.runner.ironForArmor()) {w.gather(Survey.Find.IRON);return;}
                if(session.runner!=null && session.runner.best>=7 && session.runner.best<10) {
                    if(player.getArmorValue()<15 && count<8 && lead.gear.mode!=Gear.Mode.MANUAL){w.gather(Survey.Find.IRON);return;}
                    if(lead.bag.count(ItemTags.STONE_TOOL_MATERIALS)<28){w.gather(Survey.Find.STONE);return;}
                }
                if(!lead.bag.has(ItemTags.COALS) && !bag.has(ItemTags.COALS)){w.gather(Survey.Find.COAL);return;}
            }
            if(job==Job.FOOD && (task!=null || lead.bag.count(Bag::edible)<10) && r.forage(false))return;
            // Reserve loose supplies by entity ID, and let guards bring back
            // abandoned drops without stealing the miner's active pickup.
            if(job==Job.GUARD && role==Job.AUTO && session.runner!=null) {
                if(w.collect(stack->SupplyLink.supply(stack) &&
                        (routeItem(stack) || needWood && stack.is(ItemTags.LOGS_THAT_BURN) || needStone && stack.is(ItemTags.STONE_TOOL_MATERIALS)
                        || needCoal && (stack.is(ItemTags.COALS) || OreSupply.coalOre(stack)) || OreSupply.iron(stack) || stack.is(Items.IRON_INGOT)
                        || stack.is(Items.FLINT) || stack.is(Items.ARROW) || stack.is(Items.STRING) || stack.is(Items.FEATHER)
                        || Bag.edible(stack)),4,true))return;
                if(escort!=null && escort.isAlive() && escort.level()==bot.level() && escort.distanceToSqr(player)<22*22 &&
                        escort.distanceToSqr(player)>6*6 && Math.abs(escort.getY()-bot.getY())<4){
                    w.action="Escorting "+escort.getPlainTextName();
                    if(bot.distanceToSqr(escort)>20) {
                        if(w.nav.go(escort.blockPosition(),3.4))return;
                    } else if(bot.distanceToSqr(escort)>5){bot.look(escort.getEyePosition());return;}
                }
            } else if(w.collect(stack->stack.is(Items.ARROW) || stack.is(Items.STRING) || stack.is(Items.FEATHER),5))return;
            if(members.size()>12 && slot>6 && distance<26*26){
                // Keep the inner ring free for deliveries, pickups and crafting.
                double theta=slot*2.39996;
                double radius=3+Math.sqrt(slot)*1.13;
                var goal=player.blockPosition().offset((int)Math.round(Math.cos(theta)*radius),0,(int)Math.round(Math.sin(theta)*radius));
                var post=Terrain.landing(bot.level(),goal,3);
                if(post==null)post=Terrain.landing(bot.level(),goal.above(3),3);
                if(post!=null && bot.level().getFluidState(post).isEmpty()){
                    if(bot.blockPosition().distSqr(post)>3.5) {
                        w.action="Covering team";
                        if(w.nav.go(post,1.25))return;
                    }else{w.action="Guarding";bot.look(player.getEyePosition());return;}
                }
                // If the assigned post falls in a tree or over a ravine,
                // keep an existing safe post rather than piling onto the lead.
                if(distance>=25 && distance<17*17 && bot.onGround() && Math.abs(bot.getY()-player.getY())<5){
                    w.action="Guarding";bot.look(player.getEyePosition());return;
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
            if(!w.travel(player.blockPosition(),2.4,false)) {
                if(session.runner!=null && job()==Job.MINER && Math.abs(bot.getY()-player.getY())>2)w.excavate(player.blockPosition());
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

        // Explicit runners remain on their own routes. Pass only plain excess
        // supplies when within reach, without emptying a runner's toolkit.
        void shareSurplus(){
            if(bot.tickCount<aidAt || session.runner==null || bot.level()!=player.level() ||
                bot.isUsingItem() || r.fire.busy() || r.trip.casting() || bot.distanceToSqr(player)>10 ||
                session.supplies.includes(bot) && session.supplies.includes(player))return;
            aidAt=bot.tickCount+32;
            if(!bot.hasLineOfSight(player))return;
            if(needWood && lead.bag.count(ItemTags.LOGS_THAT_BURN)<6)
                donate(s->s.is(ItemTags.LOGS_THAT_BURN),4,2);
            if(needStone && lead.bag.count(ItemTags.STONE_TOOL_MATERIALS)<20)
                donate(s->s.is(ItemTags.STONE_TOOL_MATERIALS),8,8);
            if(needCoal && lead.bag.count(ItemTags.COALS)<2)donate(s->s.is(ItemTags.COALS),2,1);
            if(lead.bag.count(Bag::edible)<4)donate(Bag::edible,4,2);
        }
        void donate(Predicate<ItemStack> type,int keep,int limit){
            Predicate<ItemStack> eligible=s->SupplyLink.supply(s) && type.test(s);
            int left=Math.min(limit,bag.count(eligible)-keep);
            if(left<=0)return;
            for(var item:bag.inv.getNonEquipmentItems()){
                if(!eligible.test(item))continue;
                int n=Math.min(left,item.getCount());
                var gift=item.copyWithCount(n);
                lead.bag.inv.add(gift);
                n-=gift.getCount();
                if(n>0){
                    item.shrink(n);left-=n;total+=n;
                    bag.inv.setChanged();lead.bag.inv.setChanged();session.supplies.dirty();
                    AstraPlay.note(bot.getPlainTextName()+" shared "+n+" spare items");
                }
                if(left<=0)return;
            }
        }
        void pass(Predicate<ItemStack> select) {
            if(bot.shared!=null)return;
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
                session.supplies.dirty();total+=n;w.action="Delivered "+name;
                AstraPlay.note(bot.getPlainTextName()+" handed over "+n+" "+name);
            } else w.action="No room for supplies";
        }
    }
}
