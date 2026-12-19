package dev.astraplay;

import java.util.LinkedHashMap;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class Session implements AutoCloseable {
    enum Mode {
        RUN("Speedrun"), MANHUNT("Manhunt"), DUEL("Duel me"), MATCH("Bot match"), FOLLOW("Follow"), GUARD("Guard"), EXPLORE("Explore"), SPAR("Friend duel");
        final String label;
        Mode(String title) {label=title;}
        boolean duel(){return this==DUEL || this==MATCH || this==SPAR;}
    }

    final int id;
    final int creatorFirst;
    CreatorSkins.Appearance appearance(String alias,int slot){
        return CreatorSkins.allocate(owner.level().getServer(),alias,id,creatorFirst,slot,null);
    }
    ServerPlayer owner;
    String name(String local){return fullName(id,local);}
    static String fullName(int group,String label){return group==1?label:"G"+group+"_"+label;}
    boolean inControl(){return self || mode==Mode.DUEL || hunt!=null;}
    java.util.List<ServerPlayer> actors(){
        if(hunt!=null)return hunt.bots();
        var all=new java.util.ArrayList<ServerPlayer>();
        if(a instanceof Avatar && !a.isRemoved())all.add(a);
        if(b!=null && !b.isRemoved())all.add(b);
        if(team!=null)all.addAll(team.avatars());
        return all;
    }
    boolean hasBot(ServerPlayer bot){return bot!=null && bot instanceof Avatar && actors().contains(bot);}
    ServerPlayer named(String label) {
        var bots=actors();
        for(var bot:bots)if(bot.getPlainTextName().equalsIgnoreCase(label) ||
                bot instanceof Avatar a && a.appearance.alias().equalsIgnoreCase(label))return bot;
        if(creatorFirst!=CreatorSkins.OFF && !label.isBlank())for(var bot:bots)
            if(bot instanceof Avatar a && a.appearance.creator().equalsIgnoreCase(label))return bot;
        return null;
    }
    final Mode mode;
    ServerPlayer a;
    final ServerPlayer friend;
    final Avatar b;
    final boolean self;
    private boolean inScreen,packing;
    boolean creativeHelpers;
    private int overrideUntil;
    private Combat.Stance override;
    private String order="";
    GoalTask task;
    Formation formation;
    private GoalPrompt formationOrder;
    private int formationTicks;
    BuildProject project;
    private Blueprint fallback,waitingForCreative;
    private String pendingBuild;
    private boolean webGoal;
    private java.util.List<GoalPlan.Step> remaining=java.util.List.of();
    Worker first;
    final Worker second;
    Runner runner;
    final Manhunt hunt;
    final Pilot pilot;
    // A Local team can explicitly request one design without starting automatic
    // strategy calls, changing jobs, or sending later orders to the planner.
    private Pilot oneShot;
    private Pilot planner(){return pilot!=null?pilot:oneShot;}
    final Crew team;
    final SupplyLink supplies;
    private String lastBrain="";
    private int ticks,gameTicks,announce,waiting,roundCountdown;
    private boolean closed;
    private PortalTransit followGate;
    private int followUntil;
    private BlockPos ownerPoint;
    private ServerLevel ownerWorld;

    // Allow an ordinary Follow group time to reach the owner's last doorway.
    // A dimension change elsewhere still ends the session as before.
    private boolean followingThrough() {
        if(mode!=Mode.FOLLOW || self)return false;
        if(ownerWorld!=null && ownerWorld!=owner.level() && ownerWorld==a.level()) {
            followGate=PortalTransit.near(ownerWorld,ownerPoint);
            followUntil=gameTicks+1200;
            if(followGate!=null)first.reset();
        }
        ownerWorld=owner.level();ownerPoint=owner.blockPosition();
        if(ownerWorld==a.level())followGate=null;
        return followGate!=null && followGate.world()==a.level() && gameTicks<followUntil &&
                (!a.level().isLoaded(followGate.first()) || PortalTransit.lit(a.level(),followGate.first()));
    }
    boolean paused,ko;
    private boolean hud=true;
    String result="";

    private Session(int group,ServerPlayer owner, Mode mode,ServerPlayer a,Avatar b,ServerPlayer friend,boolean ai,int firstSkin) {
        this(group,owner,mode,a,b,friend,ai,firstSkin,false);
    }

    private Session(int group,ServerPlayer owner,Mode mode,ServerPlayer a,Avatar b,ServerPlayer friend,boolean ai,int firstSkin,boolean restoring) {
        id=group;creatorFirst=firstSkin;
        this.owner=owner;this.mode=mode;this.a=a;this.b=b;this.friend=friend;self=owner==a;
        supplies=new SupplyLink(this);
        first=new Worker(a);first.bag.link=supplies;
        second=b==null?null:new Worker(b);
        runner=mode==Mode.RUN || mode==Mode.MANHUNT?new Runner(first):null;
        hunt=mode==Mode.MANHUNT?new Manhunt(this):null;
        pilot=ai?new Pilot(mode.duel()):null;
        team=mode.duel() || hunt!=null?null:new Crew(this);
        if(restoring)return;
        if(mode.duel()) {
            if(!self)first.bag.practiceKit();
            roundCountdown=60;
        }
        if(b!=null) {
            if(self && owner.getArmorValue()<6)second.bag.lightKit();
            else second.bag.practiceKit();
            second.combat.stance=Combat.Stance.FLANK;
        }
    }

    void keepOnClose() {
        for(var actor:actors())((Avatar)actor).keepInventoryOnClose();
    }

    CompoundTag saveSession() {
        if(closed || mode==Mode.SPAR || ko || b!=null && (!b.isAlive() || b.isRemoved()))return null;
        if(!self && hunt==null && (!a.isAlive() || a.isRemoved()) && (team==null || !team.succeed(false)))return null;
        var data=new CompoundTag();
        data.putInt("id",id);
        data.putString("mode",mode.name());
        data.putInt("skin",creatorFirst);
        data.putBoolean("self",self);
        if(creativeHelpers)data.putBoolean("creativeHelpers",true);
        if(pilot!=null)data.putInt("calls",pilot.callsUsed());
        data.putBoolean("paused",paused);
        data.putBoolean("hud",hud);
        data.putInt("ticks",ticks);
        data.putInt("game",gameTicks);
        data.putInt("announce",announce);
        data.putInt("waiting",waiting);
        data.putInt("countdown",roundCountdown);
        if(override!=null && a.tickCount<overrideUntil) {
            data.putString("stance",override.name());
            data.putString("order",order);
            TaskState.deadline(data,"expires",a.tickCount,overrideUntil);
        }
        if(followGate!=null && followUntil>gameTicks){
            data.put("gate",followGate.saveGate());
            TaskState.deadline(data,"follow",gameTicks,followUntil);
        }
        data.store("lead",UUIDUtil.CODEC,a.getUUID());
        if(b!=null)data.store("rival",UUIDUtil.CODEC,b.getUUID());
        var list=new ListTag();
        var link=supplies.saveLink();
        UUID keeper=link.read("keeper",UUIDUtil.CODEC).orElse(null);
        for(var actor:actors())if(actor.isAlive() && !actor.isRemoved()){
            var bot=(Avatar)actor;
            list.add(bot.saveBot(keeper!=null && !keeper.equals(bot.getUUID())));
        }
        data.put("bots",list);
        if(hunt!=null)data.put("hunt",hunt.saveHunt());
        else {
            data.put("worker",first.saveTask());
            if(runner!=null)data.put("route",runner.saveTask());
            if(team!=null)data.put("crew",team.saveCrew());
            if(second!=null)data.put("second",second.saveTask());
        }
        if(formation!=null){
            var pattern=new CompoundTag();
            var g=formationOrder;
            pattern.putIntArray("args",new int[]{g.x(),g.y(),g.z()});
            pattern.putInt("left",formationTicks);
            pattern.putIntArray("offsets",g.offsets().stream()
                    .flatMapToInt(p->java.util.stream.IntStream.of(p.right(),p.back())).toArray());
            data.put("formation",pattern);
        }
        if(project!=null)data.put("building",project.save());
        else if(waitingForCreative!=null){
            var design=new CompoundTag();
            BuildProject.saveDesign(design,waitingForCreative);
            data.put("waitingDesign",design);
        }
        data.put("supplies",link);
        return data;
    }

    // Decode before registering players. A malformed group must never partially spawn.
    static Session loadSession(ServerPlayer owner,CompoundTag data) {
        var server=owner.level().getServer();
        int id=data.getInt("id").orElseThrow();
        var mode=Mode.valueOf(data.getString("mode").orElseThrow());
        boolean self=data.getBooleanOr("self",false), ai=data.contains("calls");
        var list=data.getListOrEmpty("bots");
        if(id<1 || mode==Mode.SPAR || self && (mode==Mode.MANHUNT || mode==Mode.MATCH) ||
                list.size()>AstraPlay.BOT_LIMIT+1)throw new IllegalArgumentException("Invalid bot group");
        var actors=new LinkedHashMap<UUID,Avatar>();
        for(int i=0;i<list.size();i++){
            var bot=Avatar.loadBot(server,list.getCompound(i).orElseThrow(),mode.duel());
            if(bot.appearance.group()!=id || actors.put(bot.getUUID(),bot)!=null)
                throw new IllegalArgumentException("Invalid bot identity");
        }
        ServerPlayer lead=self?owner:actors.get(data.read("lead",UUIDUtil.CODEC).orElseThrow());
        if(lead==null && mode==Mode.MANHUNT)lead=actors.isEmpty()?
                Manhunt.placeholder(server,data.getCompoundOrEmpty("hunt")):actors.firstEntry().getValue();
        Avatar rival=data.read("rival",UUIDUtil.CODEC).map(actors::get).orElse(null);
        if(lead==null || lead==rival || (rival!=null)!=(mode==Mode.MATCH || mode==Mode.DUEL && self))
            throw new IllegalArgumentException("Missing group leader or rival");
        var s=new Session(id,owner,mode,lead,rival,null,ai,
                Math.clamp(data.getIntOr("skin",CreatorSkins.OFF),CreatorSkins.OFF,CreatorSkins.NAMES.size()-1),true);
        // Never start a CLI process or take the host's controls just by opening a save.
        s.paused=self || ai || data.getBooleanOr("paused",false);
        s.creativeHelpers=s.team!=null && data.getBooleanOr("creativeHelpers",false);
        if(ai)s.pilot.restoreCalls(data.getIntOr("calls",0));
        s.hud=data.getBooleanOr("hud",true);
        s.ticks=TaskState.number(data,"ticks",Integer.MAX_VALUE/2);
        s.gameTicks=TaskState.number(data,"game",s.ticks);
        s.announce=TaskState.number(data,"announce",100);
        s.waiting=TaskState.number(data,"waiting",700);
        s.roundCountdown=TaskState.number(data,"countdown",60);
        s.override=TaskState.choice(data,"stance",Combat.Stance.class,null);
        s.overrideUntil=TaskState.until(data,"expires",lead.tickCount,12000);
        s.order=data.getStringOr("order","");
        s.followGate=PortalTransit.loadGate(server,data.getCompoundOrEmpty("gate"));
        s.followUntil=TaskState.until(data,"follow",s.gameTicks,1200);
        if(s.hunt!=null)s.hunt.loadHunt(data.getCompoundOrEmpty("hunt"),actors);
        else {
            s.first.loadTask(data.getCompoundOrEmpty("worker"));
            if(s.runner!=null)s.runner.loadTask(data.getCompoundOrEmpty("route"));
            if(s.team!=null)s.team.loadCrew(data.getCompoundOrEmpty("crew"),actors);
            if(s.second!=null)s.second.loadTask(data.getCompoundOrEmpty("second"));
        }
        var roster=s.actors();
        if(roster.size()!=actors.size() || !new java.util.HashSet<>(roster).containsAll(actors.values()))
            throw new IllegalArgumentException("Incomplete bot roster");
        s.supplies.loadLink(data.getCompoundOrEmpty("supplies"));
        if(data.contains("building"))s.project=BuildProject.load(s,data.getCompoundOrEmpty("building"));
        else if(s.team!=null && data.contains("waitingDesign")){
            var design=BuildProject.loadDesign(data.getCompoundOrEmpty("waitingDesign"));
            if(design!=null && design.painted())s.waitingForCreative=design;
        }
        else if(s.team!=null && !s.self && data.contains("formation")){
            var pattern=data.getCompoundOrEmpty("formation");
            int[] offsets=pattern.getIntArray("offsets").orElseThrow();
            if(offsets.length>202 || offsets.length%2!=0)throw new IllegalArgumentException("Invalid saved formation");
            var points=new java.util.ArrayList<int[]>();
            for(int i=0;i<offsets.length;i+=2)points.add(new int[]{offsets[i],offsets[i+1]});
            s.formationOrder=GoalPlan.formation(pattern.getIntArray("args").orElseThrow(),points);
            s.formation=new Formation(s.formationOrder);
            s.formationTicks=s.formationOrder.z()==0?0:Math.clamp(pattern.getIntOr("left",1),1,s.formationOrder.z()*20);
        }
        return s;
    }

    static Session start(ServerPlayer p,Mode mode,boolean ai,boolean self,ServerPlayer guest) {
        return start(1,p,mode,ai,self,guest);
    }
    static Session start(int group,ServerPlayer p,Mode mode,boolean ai,boolean self,ServerPlayer guest) {
        if(!p.isAlive() || p.isRemoved())throw new IllegalArgumentException("Respawn before starting.");
        boolean playerFights=mode==Mode.DUEL || mode==Mode.SPAR || mode==Mode.MANHUNT;
        if(mode==Mode.MANHUNT && (p.gameMode.getGameModeForPlayer()!=net.minecraft.world.level.GameType.SURVIVAL || p.isPassenger() || p.isSleeping() || !p.onGround()))
            throw new IllegalArgumentException("Stand on the ground in Survival to start Manhunt.");
        if(self && (p.gameMode.getGameModeForPlayer()!=net.minecraft.world.level.GameType.SURVIVAL || p.isPassenger() || p.isSleeping()))
            throw new IllegalArgumentException("Stand on foot in Survival to use Play as me.");
        if(mode==Mode.DUEL && (p.isCreative() || p.isSpectator()))
            throw new IllegalArgumentException("Use Survival to duel, or choose Bot match to watch.");
        if((mode.duel() || mode==Mode.MANHUNT) && !p.level().isPvpAllowed())
            throw new IllegalArgumentException("PvP is off in this world.");
        if(playerFights && p.getHealth()<=4)throw new IllegalArgumentException("Heal before starting.");
        if(mode==Mode.SPAR && (guest==null || guest==p || !self || !guest.isAlive() || guest.gameMode.getGameModeForPlayer()!=net.minecraft.world.level.GameType.SURVIVAL
                || guest.getHealth()<=4 || p.level()!=guest.level() || guest.distanceToSqr(p)>32*32))
            throw new IllegalArgumentException("Both players need to be nearby, alive and in Survival to spar.");
        Vec3 forward=p.getLookAngle().multiply(1,0,1).normalize();
        if(forward.horizontalDistanceSqr()<0.01)forward=new Vec3(0,0,1);
        Vec3 side=new Vec3(forward.z,0,-forward.x);
        Vec3 center=p.position().add(forward.scale(mode.duel()?5:3));
        Vec3 start=self?p.position():site(p,mode==Mode.MATCH?center.add(side.scale(3)):center,null);
        boolean rival=mode==Mode.MATCH || mode==Mode.DUEL && self;
        Vec3 other=rival?site(p,self?center:center.subtract(side.scale(3)),start):null;
        if(start==null || rival && other==null)
            throw new IllegalArgumentException("Move to open, solid ground with a few clear blocks ahead.");
        int skin=mode==Mode.SPAR?CreatorSkins.OFF:CreatorSkins.selected;
        ServerPlayer a=self?p:new Avatar(p.level(),
                CreatorSkins.allocate(p.level().getServer(),fullName(group,"AstraBot"),group,skin,0,null),start,mode.duel());
        Avatar b=rival?new Avatar(p.level(),
                CreatorSkins.allocate(p.level().getServer(),fullName(group,"RivalBot"),group,skin,self?0:1,
                    a instanceof Avatar bot?bot.appearance:null),other,true):null;
        Session s=new Session(group,p,mode,a,b,guest,ai,skin);
        try {
            if(self)Drive.connect(p);
            if(a instanceof Avatar bot)bot.join();
            if(b!=null)b.join();
            if(!self)Drive.look(a,b==null?p.getEyePosition():b.getEyePosition());
            if(b!=null)b.look(a.getEyePosition());
            return s;
        } catch(RuntimeException e) {s.close();throw e;}
    }

    String label(){return self?"Me / "+(mode==Mode.DUEL?"Duel bot":mode.label):mode.label;}
    ServerPlayer opponent(){return hunt!=null?hunt.targetOf(a):friend!=null?friend:b!=null?b:mode==Mode.DUEL?owner:null;}
    boolean duelPair(ServerPlayer one,ServerPlayer two) {
        return mode.duel() && ((one==a && two==opponent()) || (two==a && one==opponent()));
    }
    private void endTask() {
        if(task==null && project==null && formation==null)return;
        if(formation!=null){
            formation=null;formationOrder=null;formationTicks=0;
            team.idle();team.afterPack();
        }
        if(project!=null){project.land(this);project=null;team.afterPack();}
        task=null;
        first.reset();
        first.recovery.clear();
        first.combat.release();
        Drive.idle(a);
    }
    private void resetOrder(boolean cancelPlanner) {
        remaining=java.util.List.of();fallback=null;waitingForCreative=null;pendingBuild=null;webGoal=false;
        if(cancelPlanner && planner()!=null)planner().clearGoal();
        endTask();
        override=null;overrideUntil=0;order="";
        first.combat.stance=Combat.Stance.BALANCED;
        if(runner!=null)runner.goal(Runner.Goal.PROGRESS,0);
    }
    private boolean reject(String reason){message(reason);return false;}

    private boolean build(Blueprint plan){return build(plan,null);}
    private boolean build(Blueprint plan,String style) {
        if(team==null)return reject("Use Follow or Speedrun for a team build. A duel or hunt must keep its rules.");
        boolean creative=creativeBuilder();
        if(plan.painted() && !creative){
            resetOrder(true);
            waitingForCreative=plan;
            message("Color design ready • Waiting for Creative • /astra gamemode creative or J → Edit bots → Mode");
            return true;
        }
        if(creative && !plan.painted())plan=switch(plan.kind){
            case HOUSE -> Sculptures.house(plan);
            case CASTLE,TOWER -> Fort.design(plan,plan.defaultSize);
            default -> CreativePalette.decorate(plan,style);
        };
        var found=BuildProject.find(this,plan);
        if(found==null)return reject("No clear plot nearby. Try flat ground with "+(plan.width+2)+" × "+(plan.depth+2)+" empty spaces and "+Math.max(6,plan.height+(plan.painted()?2:1))+" blocks of headroom.");
        resetOrder(true);
        first.reset();team.afterPack();
        project=found;
        String supply=plan.painted()?"Color design • "+plan.blocks.stream().mapToInt(plan::paint).distinct().count()+" materials":
                creative?"Creative builders ready":
                BuildSupply.availableCount(first.bag,plan.material)+" blocks ready in leader’s pack";
        message("Team build • "+project.status()+" • "+supply);
        return true;
    }

    private boolean creativeBuilder(){
        return team!=null && actors().stream().anyMatch(bot->bot.isCreative() && bot.level()==a.level());
    }
    boolean prompt(String text){return prompt(text,false);}
    boolean prompt(String text,boolean fromHost) {
        String line=text.strip();
        boolean localOnly=line.regionMatches(true,0,"local ",0,6);
        if(localOnly)line=line.substring(6).strip();
        if(localOnly && !GoalPlan.supportsLocal(line))return reject("Unknown Local goal • edit it in J → Goal");
        boolean web=line.equalsIgnoreCase("web") || line.regionMatches(true,0,"web ",0,4);
        if(web && (!fromHost || team==null))return reject("Use Web build from a Follow or Speedrun group you host.");
        if(web && line.length()<=4)return reject("Add a public subject after web, for example /astra goal web build a puffin");
        boolean forced=web || line.equalsIgnoreCase("ai") || line.regionMatches(true,0,"ai ",0,3);
        if(forced && pilot==null && !fromHost)return reject("Send custom goals from J → Goal.");
        if(forced && line.length()<=3)return reject("Add your request after ai. Your words go to Astra with the game summary.");
        if(forced)line=line.substring(web?4:3).strip();
        GoalPrompt g=GoalPrompt.parse(line);
        if(!forced && g!=null)return action(g,line);
        Blueprint preset=creativeBuilder()?Sculptures.parse(line):null;
        if(preset==null)preset=Blueprint.parse(line);
        if(preset==null && team!=null)preset=Sculptures.parse(line);
        if(preset!=null && team==null)return reject("Start a Follow or Speedrun group to build together.");
        if(localOnly || pilot==null && !forced){
            if(preset!=null)return build(preset);
            var local=GoalPlan.local(line,creativeBuilder());
            if(local!=null)return startPlan(local,"Local");
            if(fromHost)AstraPlay.offerGoal(this,line);
            return false;
        }
        if(planner()==null)oneShot=new Pilot(mode.duel());
        String error=planner().requestGoal(line,web);
        if(error!=null){
            if(preset==null || forced)return reject(error);
            message(error+" • using the local pattern");
            return build(preset);
        }
        fallback=web?null:preset;
        waitingForCreative=null;
        pendingBuild=fromHost && team!=null && !web?line:null;
        webGoal=web;
        message(web?"Looking up a public build reference • /astra goal clear cancels":
                "Astra is planning your request • J → Activity → Astra plans • /astra goal clear cancels");
        return true;
    }

    private void plannerResult() {
        GoalPlan reply=planner().takePlan();
        String error=planner().goalError();
        if(reply==null && error.isEmpty())return;
        var local=fallback;fallback=null;
        var retry=pendingBuild;pendingBuild=null;
        boolean web=webGoal;webGoal=false;
        if(reply==null || reply.steps.isEmpty()){
            String why=reply==null?"Planner unavailable • "+error:"Astra cannot do that with the available actions";
            if(local!=null){message(why+" • using the local pattern");build(local);}
            else if(web)message(why+" • Try a clearer public name or describe the shape and colors.");
            else if(reply!=null && retry!=null && retry.matches("(?i).*(build|make|create|sculpt|construct) .*")){
                message("No design returned • try Web build to look up a public reference.");
                AstraPlay.offerGoal(this,retry);
            }
            else message(why+(creativeBuilder()?". Check J → Activity → Astra plans.":
                    ". For colored designs use J → Edit bots → Mode → Creative."));
            return;
        }
        startPlan(reply,"Astra");
    }
    boolean startPlan(GoalPlan reply,String source) {
        for(var step:reply.steps) {
            if(step.build()!=null) {
                if(team==null)return reject("Use Follow or Speedrun for a team build.");
            } else {
                boolean valid=switch(step.goal().kind()) {
                    case PROGRESS -> runner!=null;
                    case FORMATION -> team!=null && !self;
                    case RUSH,FLANK,COUNTER,RETREAT,BALANCED -> true;
                    case CLEAR,STATUS -> false;
                    default -> team!=null;
                };
                if(!valid)return reject("This plan needs another game mode.");
            }
        }
        var summary=reply.steps.stream().limit(8).map(step->step.build()!=null?step.build().kind.name():step.goal().kind().name())
            .collect(java.util.stream.Collectors.joining(" → ")).toLowerCase(Locale.ROOT);
        if(reply.steps.size()>8)summary+=" … ("+reply.steps.size()+" steps)";
        if(source.equals("Astra"))AstraPlay.plan("Plan • "+summary);
        message(source+" plan • "+summary);
        return runStep(reply.steps);
    }
    private boolean runStep(java.util.List<GoalPlan.Step> steps) {
        var next=steps.getFirst();
        boolean ok=next.build()!=null?build(next.build(),next.style()):action(next.goal(),"");
        // The list is immutable. Advance one slot without copying the entire
        // tail every tick. Failure of a later step ends that sequence.
        if(ok)remaining=steps.size()==1?java.util.List.of():steps.subList(1,steps.size());
        else if(steps==remaining)remaining=java.util.List.of();
        return ok;
    }
    private boolean action(GoalPrompt g,String line) {
        switch(g.kind()) {
            case STATUS -> {message(label()+" • "+brain()+" • "+activity()+
                (remaining.isEmpty()?"":" • "+remaining.size()+" more steps"));return true;}
            case CLEAR -> {resetOrder(true);message("Goal cleared • "+label());return true;}
            case RUSH,COUNTER,FLANK,BALANCED,RETREAT -> {tactic(Combat.Stance.valueOf(g.kind().name()));return true;}
            default -> {}
        }
        if(mode.duel())return reject("Try a duel stance like rush, flank or counter.");
        if(g.kind()==GoalPrompt.Kind.PROGRESS && runner==null)
            return reject("Start Speedrun or Manhunt to beat the game.");
        // Keep the five original speedrun shortcuts, including Manhunt's
        // chase priority. Custom actions never replace a chase or a duel.
        if(runner!=null) {
            Runner.Goal legacy=switch(line.toLowerCase(Locale.ROOT)) {
                case "stock_wood" -> Runner.Goal.STOCK_WOOD;
                case "forage" -> Runner.Goal.FORAGE;
                case "scout" -> Runner.Goal.SCOUT;
                case "defend" -> Runner.Goal.DEFEND;
                default -> g.kind()==GoalPrompt.Kind.PROGRESS?Runner.Goal.PROGRESS:null;
            };
            if(legacy!=null) {
                resetOrder(true);
                runner.goal(legacy,600);order=legacy.name().toLowerCase(Locale.ROOT).replace('_',' ');
                overrideUntil=a.tickCount+600;
                message("Run goal • "+order);return true;
            }
        }
        if(hunt!=null)return reject("In Manhunt use progress, stock_wood, scout, forage, defend or a stance.");
        if(g.kind()==GoalPrompt.Kind.FORMATION){
            if(team==null || self)return reject("Start a group of separate bots to follow you.");
            resetOrder(true);
            first.reset();team.afterPack();
            formationOrder=g;
            formationTicks=g.z()*20;
            formation=new Formation(g);
            message("Team • "+formation.label()+" • /astra goal clear to cancel");
            return true;
        }
        String error=GoalTask.problem(this,g);
        if(error!=null)return reject(error);
        resetOrder(true);
        first.reset();first.recovery.clear();
        task=new GoalTask(this,g);
        message((self?"Your goal":"Leader goal")+" • "+task.label()+(paused?" • paused":"")+" • /astra goal clear to cancel");
        return true;
    }
    void tactic(Combat.Stance value) {
        resetOrder(true);
        override=value;overrideUntil=a.tickCount+600;
        order=value.name().toLowerCase(Locale.ROOT);
        message("Combat stance • "+order);
    }

    static Vec3 site(ServerPlayer p,Vec3 at,Vec3 avoid) {
        ServerLevel world=p.level();
        BlockPos origin=BlockPos.containing(at);
        // A new Survival world can put the owner on a tall tree. Try the
        // forest floor below the canopy, but never hop out of a cave.
        boolean flying=p.isSpectator() || p.isCreative();
        boolean canopy=world.getBlockState(p.blockPosition().below()).is(net.minecraft.tags.BlockTags.LEAVES);
        Vec3 answer=null;
        double best=Double.MAX_VALUE;
        for(int x=-5;x<=5;x++)for(int z=-5;z<=5;z++) {
            BlockPos c=origin.offset(x,0,z);
            if(!world.isLoaded(c))continue;
            for(int dy:new int[]{0,1,-1,2,-2,3,-3,4,-4,1000}) {
                BlockPos q;
                if(dy==1000) {
                    if(!flying && !canopy)continue;
                    q=new BlockPos(c.getX(),world.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,c.getX(),c.getZ()),c.getZ());
                    if(!flying && (q.getY()>origin.getY() || q.getY()<origin.getY()-18))continue;
                } else q=c.above(dy);
                if(!Terrain.stand(world,q)||!world.getFluidState(q.below()).isEmpty() || !world.getFluidState(q).isEmpty()) continue;
                Vec3 loc=Vec3.atBottomCenterOf(q);
                if (loc.distanceToSqr(p.position())<3.6 || avoid!=null && loc.distanceToSqr(avoid)<16)continue;
                if (!world.noCollision(new AABB(loc.x-0.31,loc.y,loc.z-0.31,loc.x+0.31,loc.y+1.81,loc.z+0.31))) continue;
                double cost=loc.distanceToSqr(at);
                if(cost<best) {answer=loc;best=cost;}
                break;
            }
        }
        return answer;
    }

    void message(String text) {
        AstraPlay.note(text);
        owner.sendSystemMessage(AstraPlay.prefix().append(Component.literal(text).withStyle(ChatFormatting.WHITE)));
    }
    String brain() {
        String status=pilot==null?"Local":pilot.status();
        if(planner()!=null && planner().hasGoal())return "Astra planning your goal";
        if(waitingForCreative!=null)return "Waiting for Creative • /astra gamemode creative";
        if(formation!=null)return "Team • "+formation.label();
        if(project!=null)return project.status();
        if(task!=null)return "Goal • "+task.label();
        return a.tickCount<overrideUntil?"Order • "+order+" / "+status:status;
    }
    String clock() {return String.format(Locale.ROOT,"%02d:%02d",gameTicks/1200,gameTicks/20%60);}
    String activity() {
        if(!result.isEmpty())return result;
        if(packing)return "Editing inventory";
        if(paused)return "Paused";
        if(inScreen)return "Waiting for menu";
        if(hunt!=null)return hunt.activity();
        if(team!=null && team.pending()>0)return "Adding helpers • "+team.size()+" / "+(team.size()+team.pending());
        if(mode.duel() && pilot!=null && pilot.waitingFirst() && waiting<700)return "Waiting for strategy";
        if(roundCountdown>0)return "Starting in "+((roundCountdown+19)/20);
        return first.action;
    }
    String stats() {
        if(hunt!=null)return hunt.stats();
        return clock()+" • "+(int)Math.ceil(a.getHealth())+" HP"+(b!=null?" vs "+(int)Math.ceil(b.getHealth())+" HP":
                friend!=null?" vs "+(int)Math.ceil(friend.getHealth())+" HP":mode==Mode.DUEL?" • "+first.combat.hits+" hits":mode==Mode.RUN?" • "+first.hands.mined+" blocks":"");
    }

    Gear gear(ServerPlayer actor) {
        if(hunt!=null)return hunt.gear(actor);
        if(actor==a)return first.gear;
        if(b!=null && b==actor)return second.gear;
        return team==null?null:team.gear(actor);
    }
    void armor(Gear.Mode mode,ServerPlayer actor) {
        Gear gear=gear(actor);
        if(gear==null || actor!=a && !hasBot(actor) || mode==Gear.Mode.FULL && !(actor==a && runner!=null || team!=null && team.runner(actor))) {
            message("Full gear is for the speedrunner.");return;
        }
        if(supplies.mode()==SupplyLink.Mode.FULL && actor instanceof Avatar){
            supplies.gear(mode);
            message("One inventory • Armor "+mode.name().toLowerCase(Locale.ROOT));return;
        }
        gear.mode=mode;
        message((actor==owner?"You":actor.getPlainTextName())+" • Armor "+mode.name().toLowerCase(Locale.ROOT));
    }
    // The host may lead a group in Play as me. Only synthetic players can be targets.
    boolean setCreative(boolean creative,String name) {
        if(team==null)return reject("Bot game modes are for co-op groups. Duels and Manhunt keep their rules.");
        boolean hadCreative=creativeBuilder();
        String target;
        if(name==null){
            var group=actors();
            if(group.isEmpty() && team.pending()==0)return reject("Add a bot to this group first.");
            creativeHelpers=creative;
            for(var member:group)if(member instanceof Avatar bot)bot.creative(creative);
            target="All bots in this group and new helpers";
        } else {
            if(!(named(name) instanceof Avatar bot))return reject("No bot named "+name+" in this group.");
            bot.creative(creative);
            target=bot.getPlainTextName();
        }
        message(target+" • "+(creative?"Creative":"Survival"));
        if(creative && !hadCreative && project!=null && !project.plan.painted() && creativeBuilder()){
            if(project.started() || planner()!=null && planner().hasGoal()){
                project.colorRemaining();
            }else{
                var rest=remaining;
                var old=project;
                if(build(old.plan))remaining=rest;
                else old.colorRemaining();
            }
        }
        return true;
    }
    private AstraPlay.BotTarget target(ServerPlayer p,int n) {
        return new AstraPlay.BotTarget(p.getPlainTextName(),p.getUUID(),n,p.getArmorValue(),gear(p).mode.name(),p==a && runner!=null || team!=null && team.runner(p),team==null?"":team.job(p),p.isCreative());
    }
    private java.util.List<AstraPlay.BotTarget> targets() {
        var list=new java.util.ArrayList<AstraPlay.BotTarget>();
        if(hunt!=null)return hunt.bots().stream().map(p->target(p,0)).toList();
        if(!self)list.add(target(a,0));
        if(b!=null)list.add(target(b,0));
        if(team!=null)for(var p:team.avatars()) {
            list.add(target(p,team.slot(p)));
        }
        return java.util.List.copyOf(list);
    }
    AstraPlay.View view() {
        return new AstraPlay.View(true,label(),activity(),stats(),brain(),a.getUUID(),paused,
                !self && owner.isSpectator(),pilot!=null,hud,a.blockPosition().toShortString(),runner==null?"":runner.milestone,self,
                team!=null,hunt!=null?hunt.lines():team==null?java.util.List.of():team.lines(),team==null?0:team.delivered(),team==null?0:team.pending(),mode.duel()?"":supplies.mode().verb,supplies.spent(),targets(),creatorFirst);
    }

    void pause() {
        paused=!paused;
        if(!paused && self)Drive.connect(owner);
        if(paused){rest();if(self)Drive.publish(false);}
        message(paused?"Actions paused. The world is still running.":"Resumed.");
    }

    void hud() {
        hud=!hud;
        message(hud?"HUD on.":"HUD hidden.");
    }

    void watch() {
        if(self || !owner.isSpectator()) {message("Spectator mode is required for a moving camera. You can also watch from nearby.");return;}
        if(owner.getCamera()==a)owner.setCamera(owner);
        else owner.setCamera(a);
    }

    void preparePack() {rest();if(self)Drive.publish(false);}
    void afterPack() {
        supplies.dirty();packing=false;
        first.reset();
        if(hunt!=null)hunt.reset();
        if(team!=null)team.afterPack();
    }

    private void rest() {
        first.hands.stop();first.boat.stop();
        Drive.idle(a);a.stopUsingItem();
        if(self){a.setSprinting(false);a.setShiftKeyDown(false);}
        if(b!=null){b.idle();b.stopUsingItem();}
        if(hunt!=null)hunt.idle();
        if(team!=null)team.idle();
    }

    void changeLead(Worker worker,Runner route) {
        if(planner()!=null && planner().hasGoal())planner().clearGoal();
        task=null;fallback=null;pendingBuild=null;webGoal=false;remaining=java.util.List.of();
        a=worker.bot;first=worker;runner=route;
        first.bag.link=supplies;supplies.dirty();
        announce=route==null?0:route.best;
        overrideUntil=0;override=null;order="";
    }
    private boolean ended() {
        if(hunt!=null){result=hunt.outcome();return !result.isEmpty();}
        if(!owner.isAlive() || owner.isRemoved()) {result="Player left the world";return true;}
        if(self && (owner.gameMode.getGameModeForPlayer()!=net.minecraft.world.level.GameType.SURVIVAL || owner.isPassenger() || owner.isSleeping())) {result="Handed control back";return true;}
        if(friend!=null && (!friend.isAlive() || friend.isRemoved() || friend.gameMode.getGameModeForPlayer()!=net.minecraft.world.level.GameType.SURVIVAL ||
                friend.level()!=owner.level() || friend.distanceToSqr(owner)>48*48)) {result="Friend duel ended";return true;}
        if((mode==Mode.DUEL || friend!=null) && (ko || owner.getHealth()<=4 || friend!=null && friend.getHealth()<=4)) {
            result=friend!=null?(owner.getHealth()<=4?"Challenger won":"Host won"):self?"Rival won the duel":"Astra won the duel";return true;
        }
        if((!a.isAlive() || a.isRemoved()) && (team==null || !team.succeed(false))) {
            result=switch(mode) {
                case DUEL -> "You won the duel";
                case MATCH -> "Rival won the match";
                default -> "Astra fell";
            };
            return true;
        }
        if (b!=null && (!b.isAlive() || b.isRemoved())) {result=self?"You won the duel":"Astra won the match";return true;}
        if (mode==Mode.DUEL && (owner.isSpectator() || owner.isCreative())) {result="Duel ended";return true;}
        if (mode!=Mode.RUN && mode!=Mode.MATCH && !followingThrough() &&
                (a.level()!=owner.level() || a.distanceToSqr(owner)>128*128) ||
                b!=null && (b.level()!=a.level() || b.distanceToSqr(a)>72*72)) {result="Too far away";return true;}
        if(mode.duel() && gameTicks>2400) {result="Time up • draw";return true;}
        if(team!=null && !team.victory().isEmpty()){result=team.victory();return true;}
        if(runner!=null && runner.trip.finished) {result="Dragon defeated";return true;}
        return false;
    }

    boolean tick() {
        ++ticks;
        if(ended())return false;
        packing=owner.containerMenu instanceof PackWindow pack && pack.belongs(this) && !owner.isSpectator();
        boolean open=packing || self && Drive.suspended();
        if(open && !inScreen && !paused)rest();
        inScreen=open;
        if(paused || open) {
            if(!self)Drive.idle(a);
            if(b!=null)b.idle();
            if(self)Drive.publish(false);
            return true;
        }
        if(hunt!=null && !hunt.ready())return true;
        if(self)Drive.idle(a);
        LivingEntity opponent=opponent();
        if(override!=null && a.tickCount>=overrideUntil){override=null;first.combat.stance=Combat.Stance.BALANCED;}
        if(waitingForCreative!=null && creativeBuilder() && (planner()==null || !planner().hasGoal())){
            var next=waitingForCreative;
            var rest=remaining;
            waitingForCreative=null;
            remaining=java.util.List.of();
            if(build(next))remaining=rest;
        }
        if(waitingForCreative==null && !remaining.isEmpty() && task==null && project==null && formation==null && a.tickCount>=overrideUntil && (planner()==null || !planner().hasGoal()))
            runStep(remaining);
        var active=planner();
        if(active!=null && a.isAlive() && (active.hasGoal() || pilot!=null && waitingForCreative==null && task==null && project==null && formation==null && a.tickCount>=overrideUntil)){
            active.tick(mode.name(),first,runner,opponent!=null && a.level()==opponent.level()?opponent:null);
            plannerResult();
        }
        if(pilot!=null && !pilot.status().equals(lastBrain)) {
            lastBrain=pilot.status();
            if(lastBrain.startsWith("Local"))message("Astra unavailable • "+lastBrain+" • using local play");
            else if(!lastBrain.contains("thinking"))message("Strategy • "+lastBrain);
        }
        if(override!=null)first.combat.stance=override;
        if(hunt!=null) {
            gameTicks++;hunt.tick();
            if(runner.best>announce) {announce=runner.best;message(clock()+"  Hunters • "+runner.milestone);}
            return !ended();
        }
        if(mode.duel() && pilot!=null && pilot.waitingFirst() && waiting++<700) {
            Drive.idle(a);if(b!=null)b.idle();
        } else if(roundCountdown>0) {
            Drive.idle(a);Drive.look(a,opponent.getEyePosition());
            if(b!=null){b.idle();b.look(a.getEyePosition());}
            roundCountdown--;
        } else {
            gameTicks++;
            if(formation!=null){
                if(a.level()!=owner.level() || followGate!=null){
                    remaining=java.util.List.of();endTask();message("Formation stopped • changing dimension");
                }else if(formationTicks>0 && --formationTicks==0){
                    endTask();message("Formation finished");
                }else{
                    formation.update(this);
                    formation.move(first);
                }
            }else if(project!=null){
                String result=followGate!=null?"Build stopped • following you through the portal":project.tick(this);
                if(result!=null){
                    if(!project.done())remaining=java.util.List.of();
                    endTask();message(result);
                }
            } else if(task!=null) {
                String result=followGate!=null?"Goal stopped • following you through the portal":task.tick(this);
                if(result!=null){
                    if(followGate!=null || task.failed())remaining=java.util.List.of();
                    endTask();message(result+" • "+label());
                }
            } else if(mode.duel()) {
                first.begin();
                if(!first.swimToward(opponent.blockPosition())){
                    first.combat.fight(opponent);first.action=first.combat.action;
                }
                if(second!=null && b.isAlive()){
                    second.begin();
                    if(!second.swimToward(a.blockPosition()))second.combat.fight(a);
                }
            } else if(mode==Mode.RUN) {
                runner.tick();
                if(runner.best>announce) {announce=runner.best;message(clock()+"  "+runner.milestone);}
            } else follow();
        }
        if(team!=null)team.tick();
        if(self)Drive.publish(true);
        return !ended();
    }

    boolean guardOwner() {
        Mob target=owner.level().getEntitiesOfClass(Mob.class,owner.getBoundingBox().inflate(10),
            m->m.isAlive() && m instanceof Enemy && (m.getTarget()==owner || m.getTarget()==a) && a.hasLineOfSight(m))
                .stream().min(java.util.Comparator.comparingDouble(m->a.distanceToSqr(m))).orElse(null);
        if(target!=null) {first.combat.fight(target);first.action="Guarding";return true;}
        return false;
    }

    private void follow() {
        first.begin();
        if(first.swimToward(followGate!=null?followGate.first():self?null:owner.blockPosition()))return;
        if(followGate!=null) {
            team.crossTogether(first,followGate);
            PortalTransit.approach(first,followGate.first(),false);
            return;
        }
        if(guardOwner())return;
        first.combat.release();
        if(first.gear.nearby())return;
        if(first.bag.eat()) {first.action="Eating";return;}
        if(self) {
            if(mode==Mode.EXPLORE) {first.action="Exploring";first.explore();}
            else first.action="Watching for hostile mobs";
            return;
        }
        if(first.recovery.check(null,false))return;
        if(a.distanceToSqr(owner)>8) {first.action="Following";first.travel(owner.blockPosition(),2,false);}
        else {Drive.look(a,owner.getEyePosition());first.action="Standing by";}
    }

    @Override public void close() {
        if(closed)return;
        closed=true;
        if(owner.containerMenu instanceof PackWindow pack && pack.belongs(this) && !owner.isRemoved())owner.closeContainer();
        if(planner()!=null)planner().close();
        Lessons.save();
        if(self)Drive.disconnect();
        if(hunt!=null)hunt.close();
        if(team!=null)team.close();
        if(!self && (owner.getCamera()==a || b!=null && owner.getCamera()==b))owner.setCamera(owner);
        first.hands.stop();
        if(self && !owner.isRemoved() && !paused) {
            owner.stopUsingItem();owner.setShiftKeyDown(false);owner.setSprinting(false);
        }
        try {if(a instanceof Avatar bot)bot.retire();} finally {if(b!=null)b.retire();}
    }
}
