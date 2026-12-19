package dev.astraplay;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class AstraPlay implements ModInitializer {
    static final int BOT_LIMIT=100;
    static final Logger LOG=LoggerFactory.getLogger("AstraPlay");
    public record BotTarget(String name,UUID id,int number,int armor,String gear,boolean runner,String job,boolean creative) {}
    public record View(boolean active,String mode,String activity,String stats,String control,UUID player,
                       boolean paused,boolean canWatch,boolean ai,boolean hud,String where,String stage,boolean self,boolean canTeam,List<String> helpers,int delivered,int pending,String sharingMode,int sharedItems,List<BotTarget> bots,int creatorFirst) {}
    private record Intent(MinecraftServer server,String line,long created) {}
    private record HuntOptions(int hunters,boolean lethal,SupplyLink.Mode link) {}
    private record Invitation(ServerPlayer host,List<ServerPlayer> waiting,List<ServerPlayer> accepted,
                              boolean ai,int expiry,HuntOptions hunt) {
        boolean includes(ServerPlayer p){return waiting.contains(p) || accepted.contains(p);}
        String label(){return hunt==null?"Duel":"Manhunt";}
    }
    private static volatile List<String> huntFriends=List.of();
    public static List<String> huntFriends(){return huntFriends;}
    private static final View IDLE=new View(false,"","","","",null,false,false,false,false,"","",false,false,List.of(),0,0,"",0,List.of(),CreatorSkins.OFF);
    private static volatile View display=IDLE;
    private static volatile Intent intent;
    record GoalDraft(UUID leader,String text,long when) {}
    private static final java.util.concurrent.atomic.AtomicReference<GoalDraft> draft=new java.util.concurrent.atomic.AtomicReference<>();
    static void offerGoal(Session group,String text){
        if(current==group)draft.set(new GoalDraft(group.a.getUUID(),text,System.nanoTime()));
    }
    static GoalDraft takeDraft(){
        var d=draft.getAndSet(null);
        return d!=null && d.leader().equals(view().player()) && System.nanoTime()-d.when()<8_000_000_000L?d:null;
    }
    private static volatile boolean sharing,hasGuests;
    public record Group(int id,String label,String status,int size,boolean selected,boolean paused,boolean ai) {}
    private static final java.util.LinkedHashMap<Integer,Session> games=new java.util.LinkedHashMap<>();
    private static Session current,running;
    private static WorldBots saved;
    private static volatile List<Group> roster=List.of();
    public static List<Group> groups(){return roster;}
    public static View blank(){return IDLE;}
    static boolean otherPack(Session selected) {
        return games.values().stream().anyMatch(s->s!=selected && s.owner==selected.owner && s.supplies.mode()==SupplyLink.Mode.ALL);
    }
    static View runningView(){return running==null?display:running.view();}
    private static String stamp() {
        Session group=running!=null?running:current;
        if(group==null)return "";
        return (games.size()>1?"G"+group.id+"  ":"")+group.clock()+"  ";
    }
    private static void refresh(){
        display=current==null?IDLE:current.view();
        roster=games.values().stream().map(s->new Group(s.id,s.label(),s.activity(),
            s.actors().size(),s==current,s.paused,s.pilot!=null)).toList();
    }
    private static Invitation invitation;
    private static volatile List<String> events=List.of();
    private static volatile List<String> plans=List.of();
    public static List<String> plans(){return plans;}
    static void plan(String line) {
        var list=new java.util.ArrayList<String>();
        list.add(stamp()+line);
        list.addAll(plans.subList(0,Math.min(39,plans.size())));
        plans=List.copyOf(list);
    }
    public static List<String> history(){return events;}
    static void note(String message) {
        java.util.ArrayList<String> list=new java.util.ArrayList<>();
        list.add(stamp()+message);
        list.addAll(events.subList(0,Math.min(29,events.size())));
        events=List.copyOf(list);
    }

    /** Build a temporary selector list without registering avatars as connected accounts. */
    public static List<ServerPlayer> selectorPlayers(MinecraftServer server,List<ServerPlayer> online) {
        java.util.LinkedHashMap<UUID,ServerPlayer> players=null;
        for(var level:server.getAllLevels()) {
            for(ServerPlayer player:level.players()) {
                if(!(player instanceof Avatar) || player.isRemoved() || !player.isAlive())continue;
                if(players==null) {
                    players=new java.util.LinkedHashMap<>();
                    for(ServerPlayer real:online)players.put(real.getUUID(),real);
                }
                players.putIfAbsent(player.getUUID(),player);
            }
        }
        return players==null ? online : List.copyOf(players.values());
    }

    static void reserveReturningHunters(MinecraftServer server,Consumer<CreatorSkins.Appearance> reserve) {
        for(var group:games.values())if(group.hunt!=null && group.owner.level().getServer()==server)
            group.hunt.reserveReturning(reserve);
    }
    public static ServerPlayer namedBot(MinecraftServer server,String name) {
        if(!local(server))return null;
        for(Session s:games.values()) {
            if(s.owner.level().getServer()!=server)continue;
            var p=s.named(name);
            if(p!=null)return p;
        }
        return null;
    }

    public static boolean leaveSurplus(net.minecraft.world.entity.player.Player player,
                                       net.minecraft.world.entity.item.ItemEntity item) {
        return player instanceof Avatar && PackSpace.left(item);
    }

    public static boolean compact(ServerPlayer player) {
        return player instanceof Avatar bot && bot.limited();
    }
    public static View view(){return display;}
    public static int learned(){return Lessons.exchanges();}
    public static boolean local(MinecraftServer server) {
        return server!=null && !server.isDedicatedServer() && server.getSingleplayerProfile()!=null;
    }
    public static boolean sharedWorld(MinecraftServer server) {
        return local(server) && (server.isPublished() || hasGuests);
    }
    public static boolean sharing(){return sharing;}
    public static boolean needsPermission(MinecraftServer server) {return sharedWorld(server) && !sharing;}
    static boolean host(CommandSourceStack src) {
        ServerPlayer p=src.getPlayer();
        MinecraftServer server=src.getServer();
        return p!=null && local(server) && server.isSingleplayerOwner(p.nameAndId())
                && server.getSingleplayerProfile().id().equals(p.getUUID());
    }

    // Starts must also originate on the integrated host's own client. A function, command
    // block, or operator using execute-as cannot acquire control or launch Codex.
    public static void clientIntent(MinecraftServer server,String command) {
        if(local(server) && command.startsWith("astra "))intent=new Intent(server,command.strip(),System.nanoTime());
    }
    static boolean fromHost(CommandContext<CommandSourceStack> c) {
        if(!host(c.getSource()))return false;
        Intent i=intent;
        if(i==null || i.server()!=c.getSource().getServer() || System.nanoTime()-i.created()>8_000_000_000L
                || !i.line().equals(c.getInput().strip())) {
            error(c.getSource(),"Use J or type this command on the host's own Minecraft client.");return false;
        }
        intent=null;return true;
    }
    private static int error(CommandSourceStack src,String msg){src.sendFailure(Component.literal(msg));return 0;}

    @Override public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher,registry,env)->{
            var root=Commands.literal("astra").requires(src->local(src.getServer()) && src.getPlayer()!=null)
                .executes(c->menu(c.getSource()));
            var ai=Commands.literal("ai").requires(AstraPlay::host);
            modes(root,false);modes(ai,true);
            teamCommands(root);
            BotEdits.register(root);
            var gameMode=Commands.literal("gamemode").requires(AstraPlay::host);
            for(String choice:List.of("survival","creative")) {
                boolean creative=choice.equals("creative");
                gameMode.then(Commands.literal(choice)
                    .executes(c->botMode(c,creative,null))
                    .then(Commands.argument("bot",StringArgumentType.word())
                        .suggests((c,b)->net.minecraft.commands.SharedSuggestionProvider.suggest(
                            view().bots().stream().map(BotTarget::name),b))
                        .executes(c->botMode(c,creative,StringArgumentType.getString(c,"bot")))));
            }
            root.then(gameMode);
            root.then(Commands.literal("log").requires(AstraPlay::host).executes(c->{
                var list=history();
                if(list.isEmpty())c.getSource().sendSystemMessage(prefix().append("No activity in this world yet."));
                for(int i=Math.min(list.size(),10)-1;i>=0;i--)
                    c.getSource().sendSystemMessage(Component.literal(list.get(i)).withStyle(ChatFormatting.GRAY));
                return 1;
            }));
            root.then(ai);
            root.then(Commands.literal("speedrun").requires(AstraPlay::host).executes(c->start(c,Session.Mode.RUN,false,false)));
            root.then(Commands.literal("pvp").requires(AstraPlay::host).executes(c->start(c,Session.Mode.DUEL,false,false)));
            root.then(Commands.literal("share").requires(AstraPlay::host)
                .then(Commands.literal("on").executes(c->share(c,true)))
                .then(Commands.literal("off").executes(c->share(c,false))));
            root.then(Commands.literal("accept").executes(c->respond(c.getSource(),true)));
            root.then(Commands.literal("decline").executes(c->respond(c.getSource(),false)));
            root.then(Commands.literal("stop").executes(c->stop(c.getSource()))
                .then(Commands.literal("all").requires(AstraPlay::host).executes(c->{
                    if(!fromHost(c))return 0;
                    finish("Stopped",false);cancel("Cancelled.");c.getSource().sendSystemMessage(prefix().append("All groups stopped."));return 1;
                })));
            root.then(Commands.literal("group").requires(AstraPlay::host).then(Commands.argument("id",IntegerArgumentType.integer(1))
                .executes(c->{
                    if(!fromHost(c))return 0;
                    var next=games.get(IntegerArgumentType.getInteger(c,"id"));
                    if(next==null)return error(c.getSource(),"That group has finished.");
                    current=next;refresh();return 1;
                })));
            root.then(Commands.literal("pause").requires(AstraPlay::host)
                .executes(c->fromHost(c)?control(c.getSource(),Session::pause):0));
            root.then(Commands.literal("watch").requires(AstraPlay::host).executes(c->control(c.getSource(),Session::watch)));
            root.then(Commands.literal("hud").requires(AstraPlay::host).executes(c->control(c.getSource(),Session::hud)));
            root.then(Commands.literal("status").requires(AstraPlay::host).executes(c->control(c.getSource(),s->{
                s.message(s.label()+" • "+s.activity()+" • "+s.stats());
                s.message(s.brain()+" • "+s.a.level().dimension().identifier().getPath()+" • "+s.a.blockPosition().toShortString());
            })));
            root.then(Commands.literal("goal").requires(AstraPlay::host)
                .executes(c->{
                    if(!fromHost(c))return 0;
                    if(current==null)return error(c.getSource(),"Start a group with J first.");
                    offerGoal(current,"");
                    return 1;
                })
                .then(Commands.argument("prompt",StringArgumentType.greedyString())
                    .executes(c->{
                        if(!fromHost(c))return 0;
                        if(current==null)return error(c.getSource(),"Start a group with J first.");
                        draft.set(null);
                        boolean ok=current.prompt(StringArgumentType.getString(c,"prompt"),true);
                        refresh();
                        return ok?1:0;
                    })));
            var stance=Commands.literal("stance").requires(AstraPlay::host);
            for(Combat.Stance st:Combat.Stance.values())stance.then(Commands.literal(st.name().toLowerCase(Locale.ROOT))
                    .executes(c->fromHost(c)?control(c.getSource(),s->s.tactic(st)):0));
            root.then(stance);
            var armor=Commands.literal("armor").requires(AstraPlay::host);
            for(Gear.Mode mode:Gear.Mode.values()) {
                armor.then(Commands.literal(mode.name().toLowerCase(Locale.ROOT))
                    .executes(c->fromHost(c)?control(c.getSource(),s->s.armor(mode,s.a)):0)
                    .then(Commands.argument("bot",StringArgumentType.word()).executes(c->fromHost(c)?
                        control(c.getSource(),s->s.armor(mode,namedBot(c.getSource().getServer(),StringArgumentType.getString(c,"bot")))):0)));
            }
            root.then(armor);
            dispatcher.register(root);
        });
        ServerLifecycleEvents.SERVER_STARTED.register(server->{
            if(local(server)){Lessons.load();saved=new WorldBots(server);}
        });
        ServerLifecycleEvents.BEFORE_SAVE.register((server,flush,force)->{
            if(saved!=null && local(server))saved.checkpoint(games,current);
        });
        ServerTickEvents.START_SERVER_TICK.register(AstraPlay::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{
            if(saved!=null)saved.leave(games,current);
            saved=null;
            finish("World closed",false);CreatorSkins.clear();sharing=hasGuests=false;huntFriends=List.of();intent=null;draft.set(null);invitation=null;events=List.of();plans=List.of();
        });
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->guestJoined(handler.player,server));
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->{
            // Network disconnect can arrive while the server is iterating its tracked entities.
            ServerPlayer left=handler.player;
            if(saved!=null && saved.owns(left)) {
                saved.leave(games,current);
                return;
            }
            server.execute(()->{
                if(saved==null || saved.closing())return;
                if(invitation!=null && left==invitation.host)cancel("Host left.");
                else if(invitation!=null && invitation.includes(left))withdraw(left);
                for(var group:List.copyOf(games.values())) {
                    if(left==group.owner || left==group.friend)end(group,"Player disconnected",false);
                    else if(group.hunt!=null)group.hunt.left(left);
                }
            });
        });
        // A Survival death replaces the ServerPlayer. Keep the remaining runner's hunt
        // alive and the respawned player's controls bound to their new player object.
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register((before,after,alive)->{
            for(var group:games.values())if(group.hunt!=null)
                group.hunt.respawned(before,after,alive);
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity,source,amount)->{
            if(!(source.getEntity() instanceof ServerPlayer src) || !(entity instanceof ServerPlayer target))return true;
            if(src instanceof Avatar) {
                for(var s:games.values())if(!s.paused && !s.ko && (s.duelPair(src,target) || s.hunt!=null && s.hunt.attacks(src,target)))return true;
                return false;
            }
            for(var s:games.values()){
                if(s.hunt!=null && s.hunt.member(target)) {
                    if(!s.hunt.running(src) || s.paused)return false;
                    if(amount>0)s.hunt.hit(src,target);
                    return true;
                }
                if(s.self && !s.paused && src==s.owner)return !s.ko && s.duelPair(src,target);
            }
            return true;
        });
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity,source,damage)->{
            for(Session s:games.values()){
                if(s.hunt!=null) {
                    if(entity instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon d)s.hunt.dragonDown(d);
                    if(entity instanceof ServerPlayer player && source.getEntity() instanceof ServerPlayer h
                            && s.hunt.knockout(player,h))return false;
                }
                if(entity instanceof ServerPlayer target && !(target instanceof Avatar)
                        && source.getEntity() instanceof ServerPlayer other && s.duelPair(target,other)) {
                    target.setHealth(2);s.ko=true;return false;
                }
            }
            return true;
        });
        LOG.info("AstraPlay ready for Minecraft 1.21.11");
    }

    private static int team(CommandContext<CommandSourceStack> c,Consumer<Crew> work) {
        if(!fromHost(c))return 0;
        if(current==null || current.team==null)return error(c.getSource(),"Start Speedrun, Explore, Guard or Follow first. Duels stay one on one.");
        work.accept(current.team);
        refresh();return 1;
    }
    private static void teamCommands(LiteralArgumentBuilder<CommandSourceStack> root) {
        var linkMode=Commands.literal("link").requires(AstraPlay::host);
        for(var choice:SupplyLink.Mode.values())linkMode.then(Commands.literal(choice.verb)
            .executes(c->fromHost(c)?control(c.getSource(),s->s.supplies.set(choice)):0));
        root.then(linkMode);
        var plus=Commands.literal("add").requires(AstraPlay::host).executes(c->team(c,t->t.add(t.initial())));
        var all=Commands.literal("all");
        var size=Commands.argument("helpers",IntegerArgumentType.integer(0,Crew.LIMIT))
            .executes(c->team(c,t->t.resize(IntegerArgumentType.getInteger(c,"helpers"))));
        var role=Commands.argument("number",IntegerArgumentType.integer(1,Crew.LIMIT));
        for(var job:Crew.Job.values()) {
            var key=job.name().toLowerCase(Locale.ROOT);
            all.then(Commands.literal(key).executes(c->team(c,t->t.all(job))));
            size.then(Commands.literal(key).executes(c->team(c,t->t.resize(IntegerArgumentType.getInteger(c,"helpers"),job))));
            plus.then(Commands.literal(key).executes(c->team(c,t->t.add(job))));
            role.then(Commands.literal(key).executes(c->team(c,t->t.assign(IntegerArgumentType.getInteger(c,"number"),job))));
        }
        for(String key:List.of("inv","inventory")) {
            root.then(Commands.literal(key).requires(AstraPlay::host)
                .executes(c->fromHost(c)?control(c.getSource(),s->{
                    var targets=s.view().bots();
                    if(targets.isEmpty())s.message("Use your normal inventory or add a helper.");
                    else if(!s.mode.duel())TeamPack.open(s);
                    else BotPack.open(s,targets.getFirst().name());
                }):0)
                .then(Commands.argument("bot",StringArgumentType.word())
                    .suggests((c,b)->net.minecraft.commands.SharedSuggestionProvider.suggest(view().bots().stream().map(BotTarget::name),b))
                    .executes(c->fromHost(c)?control(c.getSource(),s->{
                        String name=StringArgumentType.getString(c,"bot");
                        if(name.equalsIgnoreCase("all")){TeamPack.open(s);return;}
                        BotPack.open(s,s.team!=null && name.matches("[1-9][0-9]{0,2}")?s.team.slotName(Integer.parseInt(name)):name);
                    }):0)));
        }
        root.then(plus);
        root.then(Commands.literal("role").requires(AstraPlay::host).then(role).then(all));
        root.then(Commands.literal("remove").requires(AstraPlay::host).executes(c->team(c,t->t.remove(0)))
            .then(Commands.literal("leader").executes(c->fromHost(c)?control(c.getSource(),s->{
                if(s.team==null || !s.team.succeed(true))s.message("You need a living helper to take over.");
            }):0))
            .then(Commands.argument("number",IntegerArgumentType.integer(1,Crew.LIMIT))
                .executes(c->team(c,t->t.remove(IntegerArgumentType.getInteger(c,"number"))))));
        root.then(Commands.literal("team").requires(AstraPlay::host).executes(c->control(c.getSource(),s->{
            if(s.team==null){s.message("Duels stay one on one.");return;}
            s.message(s.team.size()+" helpers • "+s.team.delivered()+" items delivered • /astra add");
            for(String line:s.team.lines())s.owner.sendSystemMessage(Component.literal(line));
        })).then(size));
    }
    private static com.mojang.brigadier.Command<CommandSourceStack> groupLaunch(Session.Mode mode,
            boolean ai,boolean self,boolean lethal,Crew.Job job,SupplyLink.Mode sharing) {
        return c->{
            if(!ready(c))return 0;
            int count=IntegerArgumentType.getInteger(c,mode==Session.Mode.MANHUNT?"hunters":"helpers");
            return launch(c.getSource().getPlayer(),mode,ai,self,null,count,lethal,job,List.of(),sharing);
        };
    }
    private static void linkOptions(com.mojang.brigadier.builder.ArgumentBuilder<CommandSourceStack,?> arg,
            Session.Mode mode,boolean ai,boolean self,boolean lethal,Crew.Job job) {
        arg.executes(groupLaunch(mode,ai,self,lethal,job,SupplyLink.DEFAULT));
        for(var choice:SupplyLink.Mode.values())
            arg.then(Commands.literal(choice.verb).executes(groupLaunch(mode,ai,self,lethal,job,choice)));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> launchMode(Session.Mode mode,boolean ai,boolean self) {
        var literal=Commands.literal(mode.name().toLowerCase(Locale.ROOT)).requires(AstraPlay::host)
                .executes(c->start(c,mode,ai,self));
        if(!mode.duel()){
            var count=Commands.argument("helpers",IntegerArgumentType.integer(0,Crew.LIMIT));
            var runners=Commands.literal("speedrunner");
            linkOptions(count,mode,ai,self,false,null);
            linkOptions(runners,mode,ai,self,false,Crew.Job.SPEEDRUNNER);
            literal.then(count.then(runners));
        }
        return literal;
    }

    private static int inviteRunners(CommandContext<CommandSourceStack> c,boolean ai) {
        String[] args=StringArgumentType.getString(c,"runners").strip().split("\\s+");
        int next=1;
        boolean lethal=next<args.length && args[next].equals("survival");
        if(lethal)next++;
        SupplyLink.Mode link=SupplyLink.DEFAULT;
        for(var option:SupplyLink.Mode.values())
            if(next<args.length && args[next].equals(option.verb)){link=option;next++;break;}
        if(next!=args.length)return error(c.getSource(),"Use /astra manhunt 4 with Alex,Steve [survival] [off|bots|all|full]");
        return invite(c,ai,args[0],new HuntOptions(IntegerArgumentType.getInteger(c,"hunters"),lethal,link));
    }
    private static void modes(LiteralArgumentBuilder<CommandSourceStack> root,boolean ai) {
        var number=Commands.argument("hunters",IntegerArgumentType.integer(1,Manhunt.LIMIT));
        var lethal=Commands.literal("survival");
        linkOptions(number,Session.Mode.MANHUNT,ai,false,false,null);
        linkOptions(lethal,Session.Mode.MANHUNT,ai,false,true,null);
        var partner=Commands.argument("runners",StringArgumentType.greedyString())
            .suggests((c,b)->net.minecraft.commands.SharedSuggestionProvider.suggest(huntFriends(),
                b.createOffset(b.getStart()+b.getRemaining().lastIndexOf(',')+1)))
            .executes(c->inviteRunners(c,ai));
        number.then(Commands.literal("with").then(partner));
        root.then(Commands.literal("manhunt").requires(AstraPlay::host)
            .executes(c->start(c,Session.Mode.MANHUNT,ai,false,1)).then(number.then(lethal)));
        for(var mode:List.of(Session.Mode.RUN,Session.Mode.DUEL,Session.Mode.MATCH,Session.Mode.FOLLOW))
            root.then(launchMode(mode,ai,false));
        var me=Commands.literal("me").requires(AstraPlay::host);
        for(var mode:List.of(Session.Mode.RUN,Session.Mode.DUEL,Session.Mode.GUARD,Session.Mode.EXPLORE))
            me.then(launchMode(mode,ai,true));
        me.then(Commands.literal("spar").then(Commands.argument("friend",StringArgumentType.word())
                .suggests((c,b)->net.minecraft.commands.SharedSuggestionProvider.suggest(
                    c.getSource().getServer().getPlayerList().getPlayers().stream()
                    .filter(p->p!=c.getSource().getPlayer()).map(ServerPlayer::getPlainTextName),b))
                .executes(c->invite(c,ai,StringArgumentType.getString(c,"friend"),null))));
        root.then(me);
    }

    static MutableComponent prefix() {return Component.literal("Astra  ").withStyle(ChatFormatting.AQUA);}
    private static MutableComponent link(String label,String command,String hint,ChatFormatting color) {
        return Component.literal("["+label+"] ").withStyle(style->style.withColor(color)
                .withClickEvent(new ClickEvent.RunCommand("/astra "+command))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(hint))));
    }
    private static int menu(CommandSourceStack source) {
        if(!host(source)) {
            source.sendSystemMessage(prefix().append("Host controls only • /astra accept, /astra decline or /astra stop for your duel or Manhunt."));
            return 1;
        }
        if(needsPermission(source.getServer())) {
            source.sendSystemMessage(prefix().append("Shared world • ").append(link("Enable here","share on","Until you leave the world",ChatFormatting.GREEN)));
            return 1;
        }
        source.sendSystemMessage(prefix().append(Component.literal("J for controls • K for stop confirmation").withStyle(ChatFormatting.GRAY)));
        if(current==null) {
            for(boolean ai:new boolean[]{false,true}) {
                MutableComponent row=Component.literal(ai?"Astra  ":"Local  ").withStyle(ChatFormatting.WHITE);
                for(String verb:List.of("run","duel","match","follow","me run","me duel"))
                    row.append(link(verb,(ai?"ai ":"")+verb,verb+(ai?" using your Codex allowance":" offline"),
                            ai?ChatFormatting.LIGHT_PURPLE:ChatFormatting.GREEN));
                source.sendSystemMessage(row);
            }
            source.sendSystemMessage(Component.literal("Me uses your character. Real terrain, inventory and health.").withStyle(ChatFormatting.YELLOW));
            source.sendSystemMessage(Component.literal("Astra uses Codex • Auto strategy gets 12 calls per team or 1 per duel. Your goals are separate.").withStyle(ChatFormatting.GRAY));
            source.sendSystemMessage(Component.literal("J → Manhunt for 1–"+Manhunt.LIMIT+" hunters. Use /astra run 2 for a runner and two helpers.").withStyle(ChatFormatting.GRAY));
            if(sharing)source.sendSystemMessage(Component.literal("Team hunt • /astra manhunt 4 with <name> • Duel • /astra me spar <name>").withStyle(ChatFormatting.GRAY));
        } else {
            source.sendSystemMessage(Component.literal(current.label()+" • "+current.activity()+" • "+current.brain()));
            if(current.team!=null)source.sendSystemMessage(link("Add","add","Bring a helper",ChatFormatting.GREEN)
                .append(link("Team","team","Show the current team",ChatFormatting.AQUA))
                .append(link("Remove","remove","Dismiss the last helper",ChatFormatting.YELLOW))
                .append(link("Activity","log","Show recent activity",ChatFormatting.GRAY)));
            source.sendSystemMessage(link("Status","status","Details and coordinates",ChatFormatting.AQUA)
                .append(link(current.paused?"Resume":"Pause","pause","Toggle actions",ChatFormatting.YELLOW))
                .append(link("Watch","watch","Spectator camera",ChatFormatting.AQUA))
                .append(link("HUD","hud","Toggle status",ChatFormatting.GRAY))
                .append(link("Stop","stop","Return control",ChatFormatting.RED)));
        }
        return 1;
    }
    private static int share(CommandContext<CommandSourceStack> c,boolean enable) {
        if(!fromHost(c))return 0;
        var src=c.getSource();
        if(enable && !sharedWorld(src.getServer()))return error(src,"Open this world to friends first.");
        sharing=enable;
        if(!enable){cancel("Shared play disabled.");finish("Shared play disabled",false);}
        src.sendSystemMessage(prefix().append(enable?"Enabled for this hosted world • /astra share off":"Sharing off"));
        return 1;
    }
    private static int botMode(CommandContext<CommandSourceStack> c,boolean creative,String name) {
        if(!fromHost(c))return 0;
        var source=c.getSource();
        if(current==null || current.owner!=source.getPlayer())return error(source,"Select a bot group with J first.");
        if(!BotEdits.allowed(source,"gamemode"))return error(source,"Enable commands in this world to change bot game modes.");
        if(!current.setCreative(creative,name))return 0;
        refresh();
        return 1;
    }
    static int control(CommandSourceStack source,Consumer<Session> action) {
        if(!host(source))return 0;
        if(current==null || current.owner!=source.getPlayer())return error(source,"No active player. Use J or /astra.");
        action.accept(current);if(current!=null)refresh();return 1;
    }
    private static int stop(CommandSourceStack src) {
        ServerPlayer p=src.getPlayer();
        if(invitation!=null && invitation.host==p){cancel(invitation.label()+" invitation cancelled.");return 1;}
        if(invitation!=null && invitation.includes(p)){withdraw(p);return 1;}
        if(current!=null && p==current.owner){end(current,"Stopped",true);return 1;}
        for(var group:List.copyOf(games.values()))if(p==group.friend || group.hunt!=null && group.hunt.participant(p)){
            end(group,"Stopped",true);return 1;
        }
        return error(src,"You have no active session.");
    }
    private static boolean ready(CommandContext<CommandSourceStack> c) {
        if(!fromHost(c))return false;
        var src=c.getSource();
        if(needsPermission(src.getServer())){error(src,"Enable hosted play with J or /astra share on first.");return false;}
        if(invitation!=null){error(src,"Finish the pending invitation first.");return false;}
        return true;
    }
    private static int invite(CommandContext<CommandSourceStack> c,boolean ai,String name,HuntOptions hunt) {
        if(!ready(c))return 0;
        var src=c.getSource();
        var owner=src.getPlayer();
        if(games.values().stream().anyMatch(Session::inControl))return error(src,"End the group using your character first.");
        if(!sharing)return error(src,"Enable this world for friends first.");
        var guests=new java.util.ArrayList<ServerPlayer>();
        for(String label:name.split(",",-1)) {
            var guest=src.getServer().getPlayerList().getPlayerByName(label);
            if(guest==null || guest==owner || guest.isRemoved() || hunt!=null && guest instanceof Avatar)
                return error(src,"Choose an online friend. Check the name "+label+".");
            if(!guests.contains(guest))guests.add(guest);
        }
        invitation=new Invitation(owner,guests,new java.util.ArrayList<>(),ai,src.getServer().getTickCount()+600,hunt);
        owner.sendSystemMessage(prefix().append("Waiting up to 30 seconds for "+name+" • /astra stop cancels"));
        for(var guest:guests) {
            if(hunt!=null) {
                String rules=hunt.lethal?"Survival death":"Hunter knockouts leave one heart";
                guest.sendSystemMessage(prefix().append(owner.getPlainTextName()+" invited you to run together against "+
                    hunt.hunters+(hunt.hunters==1?" hunter":" hunters")+". "+rules+". /astra stop ends the hunt. ")
                    .append(link("Accept","accept","Join Manhunt",ChatFormatting.GREEN))
                    .append(link("Decline","decline","Decline Manhunt",ChatFormatting.RED)));
            } else guest.sendSystemMessage(prefix().append("The host offers a duel against their "+(ai?"Astra":"local")+" autopilot. Real HP and durability. /astra stop ends it. ")
                .append(link("Accept","accept","Start a duel",ChatFormatting.GREEN)).append(link("Decline","decline","Decline the duel",ChatFormatting.RED)));
        }
        return 1;
    }
    private static void cancel(String why) {
        Invitation i=invitation;invitation=null;
        if(i==null)return;
        i.host.sendSystemMessage(prefix().append(why));
        for(var guest:i.waiting)guest.sendSystemMessage(prefix().append(why));
        for(var guest:i.accepted)guest.sendSystemMessage(prefix().append(why));
    }
    private static void withdraw(ServerPlayer player) {
        var i=invitation;
        i.waiting.remove(player);i.accepted.remove(player);
        i.host.sendSystemMessage(prefix().append(player.getPlainTextName()+" declined "+i.label()+"."));
        if(i.waiting.isEmpty())resolve(i);
    }
    private static int respond(CommandSourceStack src,boolean yes) {
        Invitation i=invitation;
        var guest=src.getPlayer();
        if(i==null || !i.waiting.contains(guest) || !sharing)return error(src,"No pending invitation.");
        if(src.getServer().getTickCount()>=i.expiry)return resolve(i);
        if(!yes){withdraw(guest);return 1;}
        i.waiting.remove(guest);i.accepted.add(guest);
        if(i.waiting.isEmpty())return resolve(i);
        guest.sendSystemMessage(prefix().append("Joined. Waiting for the other runners."));
        i.host.sendSystemMessage(prefix().append(guest.getPlainTextName()+" joined • waiting for "+i.waiting.size()));
        return 1;
    }
    private static int resolve(Invitation i) {
        var server=i.host.level().getServer();
        var online=server.getPlayerList().getPlayers();
        if(!sharing || !sharedWorld(server) || !online.contains(i.host) || i.host.isRemoved()) {
            cancel("Hosting ended.");return 0;
        }
        invitation=null;
        for(var p:i.waiting)p.sendSystemMessage(prefix().append(i.label()+" invitation expired."));
        i.accepted.retainAll(online);
        if(i.accepted.isEmpty()){
            i.host.sendSystemMessage(prefix().append(i.label()+" cancelled • no friends joined."));return 0;
        }
        if(i.hunt==null)return launch(i.host,Session.Mode.SPAR,i.ai,true,i.accepted.getFirst(),0);
        return launch(i.host,Session.Mode.MANHUNT,i.ai,false,null,i.hunt.hunters,i.hunt.lethal,null,i.accepted,i.hunt.link);
    }
    private static int start(CommandContext<CommandSourceStack> c,Session.Mode mode,boolean ai,boolean self) {
        return start(c,mode,ai,self,0);
    }
    private static int start(CommandContext<CommandSourceStack> c,Session.Mode mode,boolean ai,boolean self,int count) {
        if(!ready(c))return 0;
        return launch(c.getSource().getPlayer(),mode,ai,self,null,count);
    }
    private static int launch(ServerPlayer owner,Session.Mode mode,boolean ai,boolean self,ServerPlayer friend,int count) {
        return launch(owner,mode,ai,self,friend,count,false,null,List.of(),SupplyLink.DEFAULT);
    }
    private static int launch(ServerPlayer owner,Session.Mode mode,boolean ai,boolean self,ServerPlayer friend,
            int count,boolean lethal,Crew.Job job,List<ServerPlayer> teammates,SupplyLink.Mode link) {
        Session created=null;
        try {
            if((self || mode==Session.Mode.DUEL || mode==Session.Mode.MANHUNT) && games.values().stream().anyMatch(Session::inControl)){
                owner.sendSystemMessage(prefix().append("End the current player-controlled group first."));return 0;
            }
            int number=1;while(games.containsKey(number))number++;
            created=Session.start(number,owner,mode,ai,self,friend);
            current=created;games.put(number,created);
            if(current.hunt!=null)current.hunt.create(count,lethal,teammates);
            if(current.team!=null && count>0)current.team.resize(count,job);
            if(!mode.duel() && link!=SupplyLink.Mode.OFF)current.supplies.set(link);
            refresh();
            if(ai)plan(current.label()+" • GPT-6.3 Astra");
            current.message(current.label()+" • "+(ai?"GPT-6.3 Astra • uses Codex":"Local play")+" • K for stop confirmation");
            if(sharing)for(ServerPlayer p:owner.level().getServer().getPlayerList().getPlayers())
                if(p!=owner)p.sendSystemMessage(prefix().append("Host started "+current.label()+(teammates.contains(p)?
                    " • Any runner can move 2 blocks or hit a hunter. /astra stop ends the hunt.":p==friend?" • /astra stop to end the duel":"")));
            return 1;
        } catch(IllegalArgumentException e) {
            if(created!=null)end(created,"Unable to start",false);
            owner.sendSystemMessage(prefix().append(e.getMessage()));
            if(friend!=null)friend.sendSystemMessage(prefix().append(e.getMessage()));
            for(var p:teammates)p.sendSystemMessage(prefix().append(e.getMessage()));
        } catch(RuntimeException e) {if(created!=null)end(created,"Launch failed",false);LOG.error("Unable to start player",e);owner.sendSystemMessage(prefix().append("Could not start. Check latest.log."));}
        return 0;
    }

    // Opening an integrated world keeps the same server and the same players.
    // Only starting new groups and sending invitations needs a hosting opt-in.
    static void guestJoined(ServerPlayer guest,MinecraftServer server) {
        if(!local(server) || guest instanceof Avatar || server.isSingleplayerOwner(guest.nameAndId()))return;
        hasGuests=true;
        if(games.isEmpty())return;
        for(var s:games.values()){
            var active=s.actors();
            if(!active.isEmpty())guest.connection.send(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(active));
        }
        guest.sendSystemMessage(prefix().append("Host is using AstraPlay • "+games.size()+" groups"));
    }

    private static void tick(MinecraftServer server) {
        if(!local(server) || saved==null || saved.closing())return;
        if(saved.waiting()) {
            ServerPlayer owner=saved.owner();
            if(owner==null || owner.isRemoved() || !owner.isAlive() || !owner.connection.hasClientLoaded())return;
            current=saved.open(owner,games);
            refresh();
        }
        if(!games.isEmpty() && saved.owner()==null){saved.leave(games,current);return;}
        hasGuests=server.getPlayerList().getPlayerCount()>1;
        if(!hasGuests)huntFriends=List.of();
        else if(server.getTickCount()%5==0)huntFriends=server.getPlayerList().getPlayers().stream()
            .filter(p->!(p instanceof Avatar) && !p.isRemoved() && !server.isSingleplayerOwner(p.nameAndId()))
            .map(ServerPlayer::getPlainTextName).sorted(String.CASE_INSENSITIVE_ORDER).toList();
        if(sharing && !sharedWorld(server)){sharing=false;cancel("Hosting ended.");}
        if(invitation!=null && server.getTickCount()>=invitation.expiry)resolve(invitation);
        if(games.isEmpty())return;
        if(Drive.stopped()){finish("Stopped",true);return;}
        for(var s:List.copyOf(games.values())) {
            if(server.getPlayerList().getPlayer(s.owner.getUUID())!=s.owner){end(s,"Player respawned",false);continue;}
            if(s.self && Drive.released()){end(s,"Handed control back",true);continue;}
            running=s;
            try {
                if(!s.tick())end(s,s.result,true);
            } catch(RuntimeException e) {
                LOG.error("Stopping group {} after an action failed",s.id,e);
                end(s,"Stopped after a game error. See latest.log.",true);
            } finally {running=null;}
        }
        if(server.getTickCount()%5==0)refresh();
    }
    private static void finish(String why,boolean tell) {
        for(var s:List.copyOf(games.values()))end(s,why,tell);
        Drive.disconnect();refresh();
    }
    private static void end(Session s,String why,boolean tell) {
        if(games.get(s.id)!=s)return;
        boolean several=games.size()>1;
        games.remove(s.id);
        if(current==s)current=games.values().stream().findFirst().orElse(null);
        try {
            if(tell && !s.owner.isRemoved())s.message((several?"Group "+s.id+" • ":"")+why+" • "+s.stats()+" • "+s.a.blockPosition().toShortString());
            if(tell && s.hunt!=null)s.hunt.notifyGuests(why+" • "+s.stats());
            if(s.friend!=null && !s.friend.isRemoved())s.friend.sendSystemMessage(prefix().append(why+" • "+s.stats()));
        } finally {
            try {s.close();} catch(RuntimeException e) {LOG.error("Player cleanup failed",e);}
            if(games.isEmpty())Drive.disconnect();
            refresh();
        }
    }
}
