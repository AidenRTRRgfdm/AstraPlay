package dev.astraplay;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;
import dev.astraplay.BotEdits.Stat;
import static dev.astraplay.BotEdits.STATS;
import static dev.astraplay.BotEdits.EFFECTS;

public final class AstraClient implements ClientModInitializer {
    private static KeyMapping key,stop;
    private static void prompt(Minecraft mc) {
        mc.setScreen(new Panel("",false));
    }

    @Override public void onInitializeClient() {
        key=KeyBindingHelper.registerKeyBinding(new KeyMapping("key.astraplay.panel",InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_J, KeyMapping.Category.MISC));
        stop=KeyBindingHelper.registerKeyBinding(new KeyMapping("key.astraplay.stop",InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_K,KeyMapping.Category.MISC));
        net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents.COMMAND.register(line->
            AstraPlay.clientIntent(Minecraft.getInstance().getSingleplayerServer(),line));
        // Reopen chat after Enter has dismissed the original input box.
        net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents.ALLOW_COMMAND.register(line->{
            if(!line.strip().equals("astra goal"))return true;
            Minecraft mc=Minecraft.getInstance();
            var server=mc.getSingleplayerServer();
            if(!AstraPlay.local(server) || !AstraPlay.view().active())return true;
            mc.schedule(()->{
                if(mc.screen==null && mc.player!=null && mc.getSingleplayerServer()==server && AstraPlay.view().active())
                    prompt(mc);
            });
            return false;
        });
        ClientTickEvents.START_CLIENT_TICK.register(mc->{
            while(stop.consumeClick()) {
                if(mc.screen==null && mc.player!=null && AstraPlay.local(mc.getSingleplayerServer()) && AstraPlay.view().active())
                    mc.setScreen(new Panel(null));
            }
            PlayerControls.update(mc);
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("astraplay","status"),(g,dt)->{
            Minecraft mc=Minecraft.getInstance();
            var v=AstraPlay.view();
            if(!v.active() || !v.hud() || mc.options.hideGui || mc.screen!=null || !mc.hasSingleplayerServer())return;
            String line1=v.mode()+(v.helpers().isEmpty() || !v.canTeam()?"":" +"+v.helpers().size())+"   "+v.stats()+(v.self()?"   ["+stop.getTranslatedKeyMessage().getString()+"] Stop":"");
            String line2=v.activity()+"   /   "+v.control();
            int max=Math.min(g.guiWidth()-30,265);
            if(mc.font.width(line2)>max)line2=mc.font.plainSubstrByWidth(line2,max-9)+"...";
            if(mc.font.width(line1)>max)line1=mc.font.plainSubstrByWidth(line1,max-9)+"...";
            int width=Math.max(mc.font.width(line1),mc.font.width(line2))+18;
            int x=7, y=7;
            g.fill(x,y,x+width,y+30,0xd8101726);
            g.fill(x,y,x+2,y+30,v.paused()?0xffffc565:0xff66e5d1);
            g.drawString(mc.font,line1,x+9,y+5,0xffe1f7ff,false);
            g.drawString(mc.font,line2,x+9,y+17,v.ai()?0xffd8bdff:0xff90dfd6,false);
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc->{
            if(mc.screen==null && mc.player!=null && AstraPlay.local(mc.getSingleplayerServer())){
                var draft=AstraPlay.takeDraft();
                if(draft!=null)mc.setScreen(new Panel(draft.text(),!draft.text().isEmpty()));
            }
            PlayerControls.afterTick(mc);
            while(key.consumeClick()) {
                if (mc.player==null || mc.screen!=null) continue;
                if(AstraPlay.local(mc.getSingleplayerServer())) mc.setScreen(new Panel());
                else mc.player.displayClientMessage(Component.literal("Open your own world or host with Essential to use AstraPlay."),true);
            }
        });
    }

    static final class Panel extends Screen {
        private static final int WHITE=0xfff0f6ff, MUTED=0xffa9bad2, CYAN=0xff68e1d3,
            LILAC=0xffcca6ff, CORAL=0xffff9282, BG=0xff111623;
        private int x,y;
        private boolean ai,self,enable,friends,hosted,log;
        private int count,scroll;
        private boolean edit,hunt,lethal,crew,runAll,crewChanged,plans,teamLog,allBots,packs,groups,adding;
        private static final int MAX=AstraPlay.BOT_LIMIT,PER_PAGE=18;
        private int page,botPage;
        private java.util.List<AstraPlay.Group> games=java.util.List.of();
        private int hunters=2;
        private java.util.List<String> huntFriends=java.util.List.of();
        private java.util.List<String> runners=java.util.List.of();
        private java.util.Set<String> pendingRunners;
        private int runnerPage,runnerPages;
        private String inviteIssue;
        private boolean links,skins;
        private int firstSkin,skinPage,awaitFirst,awaitCount;
        private String awaiting;
        private long deadline;
        private java.util.UUID leaderBeforeLoad;
        private SupplyLink.Mode selected=SupplyLink.Mode.OFF,pendingLink=SupplyLink.DEFAULT,savedLink=SupplyLink.DEFAULT;
        private int tab,target,stat,level=1,duration=1;
        private String modeStatus;
        private double value=0.1;
        private static final String[] DURATIONS={"60","300","1800","infinite"};
        private static final String[] TIMES={"1 min","5 min","30 min","Infinite"};
        private java.util.List<String> entries=java.util.List.of();
        private AstraPlay.View view;
        private static final int W=300,H=228;

        private static final int CONFIRM_H=126;
        private boolean confirming;
        private Panel returnTo;
        private String draft;
        private boolean offer,unknownLocal;
        private EditBox input;
        private java.util.UUID recipient;
        Panel(String text,boolean offer){
            this();
            draft=text;
            this.offer=offer;
            recipient=AstraPlay.view().player();
        }
        private void submitGoal(String route){
            if(draft.isBlank() || !recipient.equals(AstraPlay.view().player()))return;
            String line=draft.strip();
            if(route.equals("local ")){
                if(!GoalPlan.supportsLocal(line)){
                    unknownLocal=true;
                    setFocused(input);
                    return;
                }
            }else if(!route.isEmpty()){
                if(line.regionMatches(true,0,"ai ",0,3))line=line.substring(3).strip();
                if(line.regionMatches(true,0,"web ",0,4))line=line.substring(4).strip();
            }
            if(!line.isEmpty())send("goal "+route+line);
        }
        private void goalInput(){
            input=addRenderableWidget(new EditBox(font,x+13,y+60,W-26,23,Component.literal("Goal")));
            input.setMaxLength(240);
            input.setValue(draft);
            setInitialFocus(input);
            add(12,150,45,21,"Cancel","",null,MUTED,this::onClose);
            var local=add(60,150,70,21,"Run locally","",null,CYAN,()->submitGoal("local "));
            var ask=add(133,150,84,21,"Send to Astra","",null,LILAC,()->submitGoal("ai "));
            var web=add(220,150,68,21,"Web build","",null,CYAN,()->submitGoal("web "));
            input.setResponder(text->{
                draft=text;
                unknownLocal=false;
                local.active=web.active=ask.active=!text.isBlank();
            });
            local.active=web.active=ask.active=!draft.isBlank();
        }
        Panel() { super(Component.literal("AstraPlay")); }
        Panel(Panel previous) {
            this();
            confirming=true;
            returnTo=previous;
        }
        private void cancelStop() {
            minecraft.setScreen(AstraPlay.view().active()?returnTo:null);
        }
        private void confirmStop() {
            if(AstraPlay.view().active() && AstraPlay.local(minecraft.getSingleplayerServer())) {
                Drive.takeBack();
                PlayerControls.release(minecraft);
            }
            onClose();
        }

        @Override protected void init() {
            x=(width-W)/2; y=(height-(confirming?CONFIRM_H:draft!=null?184:H))/2;
            if(confirming) {
                add(12,91,135,23,"Cancel","",null,WHITE,this::cancelStop);
                add(153,91,135,23,"Stop all","",null,CORAL,this::confirmStop);
                return;
            }
            games=AstraPlay.groups();
            if(games.isEmpty())groups=adding=false;
            view=adding?AstraPlay.blank():AstraPlay.view();
            if(draft!=null){goalInput();return;}
            var server=minecraft.getSingleplayerServer();
            hosted=AstraPlay.sharedWorld(server);
            enable=AstraPlay.needsPermission(server);
            if(awaiting!=null){
                add(12,192,135,25,"Start now","",null,CYAN,()->send(awaiting));
                add(153,192,135,25,"Cancel","",null,WHITE,()->{awaiting=null;rebuildWidgets();});
                return;
            }
            if(skins && !view.active() && !enable){skinPanel();return;}
            skins=false;
            if(groups && view.active()){
                page=Math.clamp(page,0,Math.max(0,(games.size()-1)/4));
                add(12,34,135,22,"New group","",null,CYAN,()->{
                    groups=false;adding=true;pendingLink=SupplyLink.DEFAULT;
                    ai=self=friends=crew=runAll=hunt=lethal=false;count=0;hunters=2;
                    rebuildWidgets();
                });
                add(153,34,135,22,"Stop all","",null,CORAL,()->send("stop all"));
                for(int i=page*4;i<Math.min(page*4+4,games.size());i++) {
                    var game=games.get(i);
                    String label="G"+game.id()+"   "+game.label()+"   /   "+game.size()+" bots";
                    add(12,67+(i%4)*31,276,28,label,game.paused()?"Paused":font.plainSubstrByWidth(game.status(),231),
                        game.paused()?Items.CLOCK:Items.COMPASS,game.selected()?CYAN:WHITE,()->{
                            if(!game.selected() && minecraft.player!=null)minecraft.player.connection.sendCommand("astra group "+game.id());
                            groups=false;rebuildWidgets();
                        }).chosen=game.selected();
                }
                if(page>0)add(12,197,61,21,"Prev","",null,CYAN,()->{page--;rebuildWidgets();});
                if((page+1)*4<games.size())add(78,197,61,21,"Next","",null,CYAN,()->{page++;rebuildWidgets();});
                add(153,197,135,21,"Back","",null,WHITE,()->{groups=false;rebuildWidgets();});
                return;
            }
            if(links && !enable){linkPanel();return;}
            links=false;
            if(packs && view.active() && !view.bots().isEmpty()){
                picker();return;
            }
            packs=false;
            if(edit && !view.bots().isEmpty()){editor();return;}
            edit=false;
            if(crew && !enable) {
                chooseCount(false);
                if(!view.active())add(12,130,135,19,"Link packs","",null,CYAN,this::linkSettings);
                add(12,105,135,21,"All Auto","",null,CYAN,()->{crewChanged=true;runAll=false;rebuildWidgets();}).chosen=crewChanged && !runAll;
                add(153,105,135,21,"All speedrunners","",null,LILAC,()->{crewChanged=true;runAll=true;rebuildWidgets();}).chosen=crewChanged && runAll;
                add(12,192,135,25,view.active()?"Apply team":"Done","",null,CYAN,()->{
                    if(view.active())prepare("team "+count+(!crewChanged?"":runAll?" speedrunner":" auto"),
                            view.creatorFirst(),count+(view.self()?0:1));
                    else {crew=false;rebuildWidgets();}
                });
                add(153,192,135,25,"Back","",null,WHITE,()->{count=savedCount;runAll=savedRunAll;pendingLink=savedLink;crew=false;rebuildWidgets();});
                return;
            }
            if(log) {
                if(separateLog()){
                    add(12,33,88,19,"Recent","",null,CYAN,()->showLog(false,false)).chosen=!teamLog && !plans;
                    add(106,33,88,19,"Team status","",null,CYAN,()->showLog(true,false)).chosen=teamLog;
                    add(200,33,88,19,"Astra plans","",null,LILAC,()->showLog(false,true)).chosen=plans;
                } else {
                    teamLog=false;
                    add(153,33,135,19,plans?"Show all activity":"Astra plans","",null,LILAC,()->showLog(false,!plans));
                }
                entries=logEntries();
                scroll=Math.clamp(scroll,0,lastPage());
                if(scroll>0)add(12,197,58,21,teamLog?"Prev":"Newer","",null,CYAN,()->{scroll-=pageSize();rebuildWidgets();});
                if(scroll+pageSize()<entries.size())add(77,197,58,21,teamLog?"Next":"Older","",null,CYAN,()->{scroll+=pageSize();rebuildWidgets();});
                add(153,197,135,21,"Back","",null,WHITE,()->{log=false;rebuildWidgets();});
                return;
            }
            if(hunt && !view.active() && !enable) {
                huntFriends=AstraPlay.huntFriends();
                var selectedRunners=pendingRunners==null?runners:pendingRunners;
                String command=(ai?"ai ":"")+"manhunt "+hunters+
                    (selectedRunners.isEmpty()?"":" with "+String.join(",",selectedRunners))+
                    (lethal?" survival":"")+suffix();
                inviteIssue=null;
                if(!selectedRunners.isEmpty() && (!hosted || !huntFriends.containsAll(selectedRunners)))
                    inviteIssue=pendingRunners==null?"A friend left. Edit the runner list.":"Click the names in red to remove offline friends.";
                else if(("astra "+command).length()>255)inviteIssue="Too many names. Select fewer friends.";
                if(pendingRunners!=null){runnerPicker();return;}
                chooseCount(true);
                boolean team=!runners.isEmpty();
                add(12,130,135,19,"Link packs","",null,CYAN,this::linkSettings);
                if(hosted || team){
                    String choice=team?runnerLabel(runners.size()):huntFriends.isEmpty()?"No friends online":"Add friends";
                    var picker=add(153,130,135,19,choice,"",null,inviteIssue!=null?CORAL:huntFriends.isEmpty()?MUTED:LILAC,()->{
                        pendingRunners=new java.util.LinkedHashSet<>(runners);
                        runnerPage=0;wheel=0;rebuildWidgets();
                    });
                    picker.active=team || !huntFriends.isEmpty();
                    picker.chosen=team;
                }
                add(12,105,135,21,"Knockout","",null,CYAN,()->{lethal=false;rebuildWidgets();}).chosen=!lethal;
                add(153,105,135,21,"Survival death","",null,CORAL,()->{lethal=true;rebuildWidgets();}).chosen=lethal;
                add(12,192,135,25,team?"Invite runners":"Start hunt","",null,inviteIssue==null?CYAN:MUTED,
                    ()->prepare(command,CreatorSkins.selected,hunters)).active=inviteIssue==null;
                add(153,192,135,25,"Back","",null,WHITE,()->{pendingLink=savedLink;hunt=false;rebuildWidgets();});
                return;
            }
            if(enable) {
                add(12,130,276,32,"Enable for this world","",null,CYAN,()->send("share on"));
            } else if(friends && !view.active()) {
                var list=minecraft.getConnection().getOnlinePlayers().stream()
                        .filter(p->!p.getProfile().id().equals(minecraft.player.getUUID()) &&
                            server.getPlayerList().getPlayer(p.getProfile().id())!=null)
                        .sorted(java.util.Comparator.comparing(p->p.getProfile().name())).limit(8).toList();
                int i=0;
                for(var p:list) {
                    String name=p.getProfile().name();
                    add(12+(i%2)*141,61+(i/2)*26,135,23,name,"",null,LILAC,()->launch("spar "+name));
                    i++;
                }
                add(12,191,276,22,"Back","",null,WHITE,()->{friends=false;rebuildWidgets();});
                return;
            } else if(!view.active()) {
                add(12,33,135,20,"Separate bot","",null,CYAN,()->{self=false;rebuildWidgets();}).chosen=!self;
                add(153,33,135,20,"Play as me","",null,CORAL,()->{self=true;rebuildWidgets();}).chosen=self;
                add(12,56,135,20,"Local","",null,CYAN,()->{ai=false;rebuildWidgets();}).chosen=!ai;
                add(153,56,135,20,"GPT-6.3 Astra","",null,LILAC,()->{ai=true;rebuildWidgets();}).chosen=ai;
                add(12,91,135,31,"Speedrun","Gather and craft",Items.ENDER_EYE,CYAN,()->launch("run"));
                add(153,91,135,31,self?"Duel bot":"Duel me",CreatorSkins.selected>=0?"Creator bot":self?"Fight RivalBot":"Fight Astra",Items.IRON_SWORD,CORAL,()->launch("duel"));
                add(12,125,135,31,self?"Explore":"Bot match",self?"Roam and fight":"Watch a duel",self?Items.FILLED_MAP:Items.SHIELD,LILAC,()->launch(self?"explore":"match"));
                add(153,125,135,31,self?"Guard":"Follow me",self?"Fight hostiles":"Stay and guard",Items.COMPASS,0xffffcf78,()->launch(self?"guard":"follow"));
                add(12,160,23,18,"-","",null,count>0?CYAN:MUTED,()->{count=Math.max(0,count-1);rebuildWidgets();}).active=count>0;
                add(124,160,23,18,"+","",null,count<MAX?CYAN:MUTED,()->{count=Math.min(MAX,count+1);rebuildWidgets();}).active=count<MAX;
                add(38,160,83,18,(runAll?"Runners  ":"Helpers  ")+count,"",null,CYAN,this::team);
                add(153,160,135,18,"Manhunt","",null,CORAL,()->{
                    savedLink=pendingLink;pendingLink=SupplyLink.DEFAULT;
                    runners=java.util.List.of();pendingRunners=null;hunt=true;rebuildWidgets();
                });
            } else {
                add(12,95,135,23,view.paused()?"Resume":"Pause","",null,CYAN,()->send("pause"));
                if(view.bots().isEmpty())add(153,95,135,23,"Toggle HUD","",null,LILAC,()->send("hud"));
                else add(153,95,135,23,"Inventory","",null,CYAN,()->{
                    if(!view.sharingMode().isEmpty())send("inv all");
                    else if(view.bots().size()==1)send("inv "+view.bots().getFirst().name());
                    else {packs=true;botPage=0;rebuildWidgets();}
                });
                add(12,122,73,23,"Activity","",null,LILAC,this::activity);
                add(90,122,57,23,"Goal","",null,CYAN,()->prompt(minecraft));
                if(!view.bots().isEmpty())add(153,122,135,23,"Edit bots","",null,0xffffcf78,()->{edit=true;tab=0;allBots=true;resetStat();rebuildWidgets();});
                else add(153,122,135,23,"Details","",null,WHITE,()->send("status"));
                if(view.canTeam()) {
                    int n=view.helpers().size()+view.pending();
                    add(12,174,135,18,"Team  "+n+"/"+MAX,"",null,CYAN,this::team);
                    add(12,149,135,22,"Add bot","",null,n<MAX?CYAN:MUTED,()->prepare("add",view.creatorFirst(),n+(view.self()?1:2))).active=n<MAX;
                    add(153,149,135,22,"Remove bot","",null,n>0?CORAL:MUTED,()->send("remove")).active=n>0;
                }
                if(view.canWatch())add(153,174,135,18,"Watch / leave","",null,CYAN,()->send("watch"));
                else if(view.canTeam()){
                    add(153,174,view.bots().isEmpty()?135:87,18,"Link packs","",null,CYAN,this::linkSettings).chosen=linked();
                    if(!view.bots().isEmpty())add(245,174,43,18,"HUD","",null,LILAC,()->send("hud"));
                } else if(!view.bots().isEmpty())add(198,174,90,18,"Toggle HUD","",null,LILAC,()->send("hud"));
                if(view.mode().equals("Manhunt")){
                    add(12,149,135,22,"Link packs","",null,CYAN,this::linkSettings).chosen=linked();
                    add(153,149,135,22,"All packs","",null,LILAC,()->send("inv all"));
                }
            }
            if(!enable && !view.active()) {
                if(adding)add(12,197,97,21,"Groups","",null,CYAN,()->{adding=false;groups=true;rebuildWidgets();});
                else if(hosted && self)add(12,197,97,21,"Duel a friend","",null,LILAC,()->{friends=true;rebuildWidgets();});
                else if(hosted)add(12,197,97,21,"Disable sharing","",null,CORAL,()->send("share off"));
                else add(12,197,97,21,"Activity","",null,LILAC,this::activity);
                add(115,197,79,21,"Skins","",null,CYAN,()->{
                    firstSkin=CreatorSkins.selected;skinPage=Math.max(0,firstSkin)/PER_PAGE;wheel=0;skins=true;rebuildWidgets();
                }).chosen=CreatorSkins.selected>=0;
                add(200,197,88,21,adding?"Cancel":"Back to game","",null,WHITE,this::onClose);
            } else if (view.active()) {
                add(12,197,88,21,"Stop session","",null,CORAL,()->send("stop"));
                add(106,197,88,21,"Groups","",null,CYAN,()->{groups=true;page=0;rebuildWidgets();});
                add(200,197,88,21,"Back to game","",null,WHITE,this::onClose);
            } else {
                add(12,197,135,21,"Activity","",null,LILAC,this::activity);
                add(153,197,135,21,"Back to game","",null,WHITE,this::onClose);
            }
        }
        private int skinPages(){return (CreatorSkins.NAMES.size()+PER_PAGE-1)/PER_PAGE;}
        private void skinPanel(){
            add(12,33,135,20,"Astra names","",null,CYAN,()->{
                firstSkin=CreatorSkins.OFF;skinPage=0;rebuildWidgets();
            }).chosen=firstSkin<0;
            add(153,33,135,20,"Creator skins","",null,CYAN,()->{
                if(firstSkin<0)firstSkin=skinPage*PER_PAGE;rebuildWidgets();
            }).chosen=firstSkin>=0;
            int start=skinPage*PER_PAGE;
            for(int i=0;i<PER_PAGE && start+i<CreatorSkins.NAMES.size();i++){
                int index=start+i;
                add(12+(i%3)*94,72+(i/3)*20,88,18,CreatorSkins.NAMES.get(index),"",null,
                    firstSkin==index?CYAN:WHITE,()->{firstSkin=index;rebuildWidgets();}).chosen=firstSkin==index;
            }
            boolean prev=skinPage>0,next=skinPage+1<skinPages();
            add(12,195,64,23,"Prev","",null,prev?CYAN:MUTED,()->{skinPage--;rebuildWidgets();}).active=prev;
            add(82,195,64,23,"Next","",null,next?CYAN:MUTED,()->{skinPage++;rebuildWidgets();}).active=next;
            add(153,195,64,23,"Done","",null,CYAN,()->{
                CreatorSkins.selected=firstSkin;
                if(firstSkin>=0){
                    CreatorSkins.retryUnavailable();
                    CreatorSkins.request(minecraft.getSingleplayerServer(),firstSkin,Math.max(1,count+(self?0:1)));
                }
                skins=false;rebuildWidgets();
            });
            add(223,195,65,23,"Back","",null,WHITE,()->{skins=false;rebuildWidgets();});
        }
        private SupplyLink.Mode activeLink(){
            for(var mode:SupplyLink.Mode.values())if(mode.verb.equals(view.sharingMode()))return mode;
            return SupplyLink.Mode.OFF;
        }
        private boolean linked(){return activeLink()!=SupplyLink.Mode.OFF;}
        private String suffix(){return pendingLink==SupplyLink.DEFAULT?"":" "+pendingLink.verb;}
        private void linkSettings(){
            selected=view.active()?activeLink():pendingLink;
            links=true;rebuildWidgets();
        }
        private void linkPanel(){
            int i=0;
            for(var m:SupplyLink.Mode.values()) {
                var button=add(12+(i%2)*141,49+(i/2)*24,135,21,m.label,"",null,
                    m==SupplyLink.Mode.ALL?0xffffcf78:m==SupplyLink.Mode.FULL?LILAC:CYAN,()->{selected=m;rebuildWidgets();});
                i++;
                button.chosen=m==selected;
                button.active=m!=SupplyLink.Mode.ALL || !minecraft.player.isSpectator() && !minecraft.player.isCreative();
            }
            if(view.active() && !view.bots().isEmpty())
                add(12,159,276,22,"All packs","",null,LILAC,()->send("inv all")).active=selected.verb.equals(view.sharingMode());
            add(12,192,135,25,view.active()?"Apply":"Done","",null,CYAN,()->{
                if(view.active())send("link "+selected.verb);
                else {pendingLink=selected;links=false;rebuildWidgets();}
            });
            add(153,192,135,25,"Back","",null,WHITE,()->{links=false;rebuildWidgets();});
        }
        private String runnerLabel(int n){return n==0?"Solo • Just you":"You + "+n+(n==1?" friend":" friends");}
        private void runnerPicker(){
            // Leave disconnected picks visible so joining or leaving never changes the selection.
            var choices=new java.util.ArrayList<>(huntFriends);
            for(String name:pendingRunners)if(!huntFriends.contains(name))choices.add(name);
            runnerPages=Math.max(1,(choices.size()+7)/8);
            runnerPage=Math.clamp(runnerPage,0,runnerPages-1);
            add(12,49,135,21,"Solo","",null,CYAN,()->{
                pendingRunners.clear();rebuildWidgets();
            }).chosen=pendingRunners.isEmpty();
            add(153,49,135,21,"Select all","",null,huntFriends.isEmpty()?MUTED:LILAC,()->{
                pendingRunners.clear();pendingRunners.addAll(huntFriends);rebuildWidgets();
            }).active=!huntFriends.isEmpty();
            for(int i=0;i<8 && runnerPage*8+i<choices.size();i++){
                String name=choices.get(runnerPage*8+i);
                boolean picked=pendingRunners.contains(name);
                add(12+(i%2)*141,74+(i/2)*22,135,19,name,"",null,!huntFriends.contains(name)?CORAL:picked?CYAN:WHITE,()->{
                    if(!pendingRunners.remove(name))pendingRunners.add(name);
                    rebuildWidgets();
                }).chosen=picked;
            }
            add(12,194,64,23,"Prev","",null,runnerPage>0?CYAN:MUTED,()->{runnerPage--;rebuildWidgets();}).active=runnerPage>0;
            add(82,194,64,23,"Next","",null,runnerPage+1<runnerPages?CYAN:MUTED,()->{runnerPage++;rebuildWidgets();}).active=runnerPage+1<runnerPages;
            add(153,194,64,23,"Done","",null,inviteIssue==null?CYAN:MUTED,()->{
                runners=java.util.List.copyOf(pendingRunners);pendingRunners=null;rebuildWidgets();
            }).active=inviteIssue==null;
            add(223,194,65,23,"Back","",null,WHITE,()->{pendingRunners=null;rebuildWidgets();});
        }
        private void setCount(boolean hunting,int n) {
            if(hunting)hunters=Math.clamp(n,1,MAX);
            else count=Math.clamp(n,0,MAX);
            rebuildWidgets();
        }
        private void chooseCount(boolean hunting) {
            int[] presets=hunting?new int[]{1,2,3,4,5,10,25,50,75,MAX}:new int[]{0,1,2,3,5,10,25,50,75,MAX};
            int value=hunting?hunters:count;
            for(int i=0;i<presets.length;i++){
                int n=presets[i];
                add(12+i*28,52,24,21,""+n,"",null,CYAN,()->setCount(hunting,n)).chosen=n==value;
            }
            int min=hunting?1:0;
            for(int step:new int[]{-10,-1,1,10}) {
                int left=switch(step){case -10->12;case -1->64;case 1->188;default->240;};
                boolean ok=step<0?value>min:value<MAX;
                add(left,77,48,21,(step>0?"+":"")+step,"",null,ok?CYAN:MUTED,
                    ()->setCount(hunting,value+step)).active=ok;
            }
        }
        private void picker() {
            var bots=view.bots();
            int pages=(bots.size()+PER_PAGE-1)/PER_PAGE;
            if(!edit && !view.sharingMode().isEmpty()){
                add(12,31,88,18,"All packs","",null,LILAC,()->send("inv all"));
                add(106,31,88,18,"Link packs","",null,CYAN,this::linkSettings).chosen=linked();
            }
            botPage=Math.clamp(botPage,0,pages-1);
            for(int i=botPage*PER_PAGE;i<Math.min(bots.size(),(botPage+1)*PER_PAGE);i++) {
                int slot=i,cell=i%PER_PAGE;
                var bot=bots.get(slot);
                String name=bot.name();
                add(12+(cell%3)*94,52+(cell/3)*23,88,20,name,"",null,bot.number()==0?CYAN:WHITE,()->{
                    if(edit){
                        packs=false;target=slot;allBots=false;resetStat();rebuildWidgets();
                    } else send("inv "+name);
                }).chosen=edit && slot==target && !allBots;
            }
            if(pages>1) {
                add(12,195,64,22,"Prev","",null,botPage>0?CYAN:MUTED,()->{botPage--;rebuildWidgets();}).active=botPage>0;
                add(82,195,64,22,"Next","",null,botPage+1<pages?CYAN:MUTED,()->{botPage++;rebuildWidgets();}).active=botPage+1<pages;
            }
            add(153,195,135,22,"Back","",null,WHITE,()->{packs=false;rebuildWidgets();});
        }
        private void resetStat() {
            Stat selected=STATS[stat];value=selected.base();
            if(view.bots().isEmpty() || minecraft.level==null)return;
            target=Math.floorMod(target,view.bots().size());
            if(minecraft.level.getEntity(view.bots().get(target).id()) instanceof net.minecraft.world.entity.LivingEntity e) {
                var data=e.getAttribute(selected.attr());if(data!=null)value=data.getBaseValue();
            }
            value=Math.round(value*1000.0)/1000.0;
        }
        private String formatted() {return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();}
        private void changeTarget(int by) {
            allBots=false;target=Math.floorMod(target+by,view.bots().size());
            
            resetStat();rebuildWidgets();
        }
        private void changeValue(int by) {
            Stat s=STATS[stat];
            value=Math.clamp(Math.round((value+by*s.step())*1000.0)/1000.0,s.min(),s.max());rebuildWidgets();
        }
        private boolean canEdit() {
            if(minecraft.getConnection()==null)return false;
            var root=minecraft.getConnection().getCommands().getRoot();
            return root.getChild(tab==3?"gamemode":tab==0?"effect":"attribute")!=null;
        }
        // Editing a value must keep the same panel, target and pending settings.
        private void editCommand(String command) { vanilla("astra "+command); }
        private void vanilla(String command) {
            if(minecraft.player!=null && AstraPlay.local(minecraft.getSingleplayerServer()))
                minecraft.player.connection.sendCommand(command);
        }
        private void editor() {
            boolean modesAvailable=view.canTeam();
            if(tab==3 && !modesAvailable)tab=0;
            target=Math.floorMod(target,view.bots().size());
            var who=view.bots().get(target);
            String id=who.id().toString();
            var enabled=view.bots().size()>1;
            add(12,33,46,19,"Prev","",null,enabled?MUTED:0xff56627a,()->changeTarget(-1)).active=enabled;
            String pickerLabel=allBots?"All "+view.bots().size()+(enabled?" bots":" bot"):who.name()+(tab==2?"  •  "+who.armor()+" armor":"");
            add(62,33,tab==2?176:106,19,pickerLabel,"",null,allBots?0xffffcf78:WHITE,()->{
                packs=true;botPage=target/PER_PAGE;rebuildWidgets();
            }).active=enabled;
            if(tab!=2)add(172,33,66,19,"All bots","",null,0xffffcf78,()->{allBots=!allBots;rebuildWidgets();}).chosen=allBots;
            add(242,33,46,19,"Next","",null,enabled?MUTED:0xff56627a,()->changeTarget(1)).active=enabled;
            add(12,56,modesAvailable?50:61,19,"Effects","",null,CYAN,()->{tab=0;rebuildWidgets();}).chosen=tab==0;
            add(modesAvailable?65:76,56,modesAvailable?69:75,19,"Attributes","",null,LILAC,()->{tab=1;resetStat();rebuildWidgets();}).chosen=tab==1;
            add(modesAvailable?137:154,56,modesAvailable?41:51,19,who.number()==0?"Gear":"Jobs","",null,0xffffcf78,()->{tab=2;allBots=false;rebuildWidgets();}).chosen=tab==2;
            if(modesAvailable)add(181,56,41,19,"Mode","",null,LILAC,()->{tab=3;rebuildWidgets();}).chosen=tab==3;
            add(modesAvailable?225:208,56,modesAvailable?63:80,19,"Inventory","",null,CYAN,()->send(allBots && !view.sharingMode().isEmpty()?"inv all":"inv "+who.name()));
            add(153,197,135,21,"Back","",null,WHITE,()->{edit=false;allBots=false;rebuildWidgets();});
            if(tab==2) {
                int yGear=who.number()==0?104:175;
                int bw=who.runner()?88:135;
                String[] modes=who.runner()?new String[]{"Auto","Full iron","Manual"}:new String[]{"Auto","Manual"};
                for(int i=0;i<modes.length;i++){
                    String mode=modes[i].equals("Full iron")?"full":modes[i].toLowerCase(java.util.Locale.ROOT);
                    add(12+(bw+6)*i,yGear,bw,18,modes[i]+" gear","",null,CYAN,
                        ()->editCommand("armor "+mode+" "+who.name())).chosen=who.gear().equalsIgnoreCase(mode);
                }
                if(who.number()==0){
                    if(view.canTeam() && !view.self() && view.bots().size()>1)
                        add(12,197,135,21,"Remove leader","",null,CORAL,()->editCommand("remove leader"));
                    return;
                }
                add(153,79,65,18,"All Auto","",null,CYAN,()->editCommand("role all auto"));
                add(222,79,66,18,"All run","",null,LILAC,()->editCommand("role all speedrunner"));
                add(12,197,135,21,"Remove "+who.name(),"",null,CORAL,()->editCommand("remove "+who.number()));
                String[] jobs={"Auto","Wood","Miner","Food","Guard","Speedrunner"};
                for(int i=0;i<jobs.length;i++) {
                    String job=jobs[i];
                    add(12+141*(i%2),101+(i/2)*24,135,20,job,"",null,CYAN,()->editCommand("role "+who.number()+" "+job.toLowerCase(java.util.Locale.ROOT))).chosen=who.job().equals(job);
                }
                return;
            }
            if(tab==3) {
                long creative=view.bots().stream().filter(AstraPlay.BotTarget::creative).count();
                modeStatus=allBots?(view.bots().size()-creative)+" Survival   •   "+creative+" Creative":
                        who.name()+"   •   "+(who.creative()?"Creative":"Survival");
                if(!canEdit())return;
                String suffix=allBots?"":" "+who.name();
                add(12,105,135,32,"Survival","Use supplies",Items.IRON_PICKAXE,CYAN,
                    ()->editCommand("gamemode survival"+suffix)).chosen=allBots?creative==0:!who.creative();
                add(153,105,135,32,"Creative","Unlimited blocks",Items.GRASS_BLOCK,LILAC,
                    ()->editCommand("gamemode creative"+suffix)).chosen=allBots?creative==view.bots().size():who.creative();
                return;
            }
            if(!canEdit())return;
            if(tab==0) {
                add(12,79,27,19,"-","",null,CYAN,()->{level=Math.max(1,level-1);rebuildWidgets();});
                add(120,79,27,19,"+","",null,CYAN,()->{level=Math.min(10,level+1);rebuildWidgets();});
                add(153,79,135,19,"Time  "+TIMES[duration],"",null,WHITE,()->{duration=(duration+1)%4;rebuildWidgets();});
                for(int i=0;i<EFFECTS.length;i++) {
                    var e=EFFECTS[i];
                    add(12+94*(i%3),102+(i/3)*23,88,20,e.name(),"",null,WHITE,()->{
                        if(allBots)editCommand("all effect "+e.id()+" "+(duration==3?"0":DURATIONS[duration])+" "+level);
                        else vanilla("effect give "+id+" minecraft:"+e.id()+" "+DURATIONS[duration]+" "+(level-1));
                    });
                }
                add(12,197,135,21,allBots?"Clear all effects":"Clear effects","",null,CORAL,()->{if(allBots)editCommand("all effect clear");else vanilla("effect clear "+id);});
            } else {
                for(int i=0;i<STATS.length;i++) {
                    int ix=i;
                    add(12+94*(i%3),79+(i/3)*22,88,19,STATS[i].name(),"",null,ix==stat?LILAC:WHITE,()->{stat=ix;resetStat();rebuildWidgets();}).chosen=ix==stat;
                }
                add(12,148,31,20,"-","",null,CYAN,()->changeValue(-1));
                add(257,148,31,20,"+","",null,CYAN,()->changeValue(1));
                String command="attribute "+id+" minecraft:"+STATS[stat].id()+" base ";
                add(12,172,276,20,allBots?"Apply to all bots":"Apply attribute","",null,CYAN,()->{if(allBots)editCommand("all attribute "+STATS[stat].id()+" "+formatted());else vanilla(command+"set "+formatted());});
                add(12,197,135,21,allBots?"Reset for all":"Reset attribute","",null,CORAL,()->{if(allBots)editCommand("all attribute "+STATS[stat].id()+" reset");else vanilla(command+"reset");value=STATS[stat].base();});
            }
        }
        private boolean wideList(){return view.mode().equals("Manhunt") || view.helpers().size()>3;}
        private int savedCount;
        private boolean savedRunAll;
        private void team(){
            savedCount=count;savedRunAll=runAll;savedLink=pendingLink;crew=true;crewChanged=!view.active();
            if(view.active()) {
                count=view.helpers().size()+view.pending();
                runAll=count>0 && view.bots().stream().filter(b->b.number()>0).allMatch(b->b.job().equals("Speedrunner"));
                crewChanged=runAll || view.bots().stream().filter(b->b.number()>0).allMatch(b->b.job().equals("Auto"));
            }
            rebuildWidgets();
        }
        private int pageSize(){return plans || wideList()?7:Math.max(3,8-Math.max(1,view.helpers().size()));}
        private int lastPage(){return Math.max(0,(entries.size()-1)/pageSize())*pageSize();}
        private boolean separateLog(){return view.helpers().size()>10;}
        private java.util.List<String> logEntries(){
            if(plans)return AstraPlay.plans();
            if(teamLog)return view.helpers();
            if(separateLog() || !wideList())return AstraPlay.history();
            var lines=new java.util.ArrayList<>(view.helpers());
            lines.addAll(AstraPlay.history());
            return java.util.List.copyOf(lines);
        }
        private void showLog(boolean team,boolean aiPlans){
            log=true;teamLog=team;plans=aiPlans;scroll=0;rebuildWidgets();
        }
        private void activity(){showLog(false,false);}
        private double wheel;
        @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){
            if(confirming || links || !packs && !log && !skins && pendingRunners==null || dy==0)return super.mouseScrolled(mx,my,dx,dy);
            // Accumulate small trackpad deltas to avoid skipping several pages.
            if(dy*wheel<0)wheel=0;
            wheel+=dy;
            if(Math.abs(wheel)<1)return true;
            int step=wheel>0?-1:1;
            wheel=0;
            if(pendingRunners!=null)runnerPage=Math.clamp(runnerPage+step,0,runnerPages-1);
            else if(skins)skinPage=Math.clamp(skinPage+step,0,skinPages()-1);
            else if(packs)botPage=Math.clamp(botPage+step,0,Math.max(0,(view.bots().size()-1)/PER_PAGE));
            else scroll=Math.clamp(scroll+step*pageSize(),0,lastPage());
            rebuildWidgets();return true;
        }
        
        private Tile add(int px,int py,int w,int h,String text,String note,Item icon,int accent,Runnable onClick) {
            return addRenderableWidget(new Tile(x+px,y+py,w,h,text,note,icon,accent,onClick));
        }

        private void launch(String mode) {
            boolean cooperative=mode.equals("run") || mode.equals("follow") || mode.equals("guard") || mode.equals("explore");
            int n=cooperative?count+(self?0:1):mode.equals("match")?2:mode.equals("duel")?1:0;
            prepare((ai?"ai ":"")+(self?"me ":"")+mode+(cooperative && (count>0 || !suffix().isEmpty())?
                    " "+count+(runAll?" speedrunner":"")+suffix():""),CreatorSkins.selected,n);
        }
        private void prepare(String verb,int first,int n){
            if(first<0 || n==0){send(verb);return;}
            int needed=Math.min(n,CreatorSkins.NAMES.size());
            CreatorSkins.request(minecraft.getSingleplayerServer(),first,needed);
            if(CreatorSkins.finished(first,needed)==needed){send(verb);return;}
            awaiting=verb;awaitFirst=first;awaitCount=needed;
            leaderBeforeLoad=view.active()?view.player():null;
            deadline=System.nanoTime()+6_000_000_000L;
            rebuildWidgets();
        }
        private void send(String verb) {
            awaiting=null;
            var server=minecraft.getSingleplayerServer();
            onClose();
            if(minecraft.player!=null && AstraPlay.local(server))
                minecraft.player.connection.sendCommand("astra "+verb);
        }

        @Override public boolean keyPressed(KeyEvent e) {
            if(draft!=null){
                if(input.isFocused() && (e.key()==GLFW.GLFW_KEY_ENTER || e.key()==GLFW.GLFW_KEY_KP_ENTER)){
                    submitGoal(view.ai() && !offer?"":"local ");
                    return true;
                }
                return super.keyPressed(e);
            }
            if(confirming) {
                if(e.key()==GLFW.GLFW_KEY_ESCAPE){cancelStop();return true;}
                if(stop.matches(e))return true;
                return super.keyPressed(e);
            }
            if(stop.matches(e) && AstraPlay.view().active()){minecraft.setScreen(new Panel(this));return true;}
            if(key.matches(e)) {onClose();return true;}
            return super.keyPressed(e);
        }
        @Override public boolean isPauseScreen() {return false;}

        // The world keeps ticking while this screen is open. Refresh status text
        // without invalidating a pending click or overwriting an attribute edit.
        @Override public void tick() {
            super.tick();
            if(minecraft==null || minecraft.player==null || !minecraft.player.isAlive() ||
                !AstraPlay.local(minecraft.getSingleplayerServer())) {onClose();return;}
            if(draft!=null){
                if(!AstraPlay.view().active() || !recipient.equals(AstraPlay.view().player()))onClose();
                return;
            }
            if(confirming) {
                if(!AstraPlay.view().active())onClose();
                return;
            }
            if(awaiting!=null){
                if(AstraPlay.needsPermission(minecraft.getSingleplayerServer()) ||
                        leaderBeforeLoad!=null && !leaderBeforeLoad.equals(AstraPlay.view().player())){
                    awaiting=null;onClose();return;
                }
                if(System.nanoTime()>=deadline || CreatorSkins.finished(awaitFirst,awaitCount)==awaitCount)send(awaiting);
                return;
            }
            var roster=AstraPlay.groups();
            // Refresh the list as friends join and leave without clearing player choices.
            if(hunt && !view.active() && !links && !enable && !huntFriends.equals(AstraPlay.huntFriends())){
                rebuildWidgets();return;
            }
            if(adding && !roster.isEmpty())return;
            if(roster.isEmpty())groups=adding=false;
            var next=AstraPlay.view();
            boolean groupChange=roster.size()!=games.size();
            if(!groupChange)for(int i=0;i<roster.size();i++){
                var a=roster.get(i);var b=games.get(i);
                if(a.id()!=b.id() || a.selected()!=b.selected()){groupChange=true;break;}
            }
            if(groups && !roster.equals(games))groupChange=true;
            boolean changed=groupChange || next.active()!=view.active() || next.paused()!=view.paused() ||
                next.canWatch()!=view.canWatch() || next.canTeam()!=view.canTeam() ||
                next.bots().size()!=view.bots().size() || next.helpers().size()!=view.helpers().size() || next.pending()!=view.pending() ||
                !view.mode().equals(next.mode()) || !view.sharingMode().equals(next.sharingMode()) ||
                hosted!=AstraPlay.sharedWorld(minecraft.getSingleplayerServer()) ||
                enable!=AstraPlay.needsPermission(minecraft.getSingleplayerServer());
            if(!changed)for(int i=0;i<view.bots().size();i++) {
                var before=view.bots().get(i);var after=next.bots().get(i);
                if(!before.id().equals(after.id()) || edit && tab==3 && before.creative()!=after.creative()){changed=true;break;}
            }
            if(!changed && edit && !packs && tab==2 && target<next.bots().size()
                    && !view.bots().get(target).equals(next.bots().get(target)))changed=true;
            if(changed) {
                if(view.active() && !next.active()){crew=false;edit=false;hunt=false;friends=false;links=false;packs=false;pendingRunners=null;pendingLink=SupplyLink.DEFAULT;}
                if(edit && target<view.bots().size()) {
                    var id=view.bots().get(target).id();
                    target=0;
                    for(int i=0;i<next.bots().size();i++)if(next.bots().get(i).id().equals(id))target=i;
                    view=next;
                    if(!next.bots().isEmpty() && !next.bots().get(target).id().equals(id))resetStat();
                }
                rebuildWidgets();
            } else {
                view=next;
                if(log && (scroll==0 || teamLog)){
                    var recent=logEntries();
                    boolean pages=(recent.size()>pageSize())!=(entries.size()>pageSize());
                    entries=recent;
                    if(pages)rebuildWidgets();
                }
            }
        }

        @Override public void renderBackground(GuiGraphics g,int mx,int my,float dt) {
            g.fill(0,0,width,height,0x96070c17);
        }
        private void line(GuiGraphics g,String s,int dx,int dy,int color,int max) {
            String text=font.width(s)>max ? font.plainSubstrByWidth(s,max-9)+"..." : s;
            g.drawString(font,text,x+dx,y+dy,color,false);
        }

        @Override public void render(GuiGraphics g,int mx,int my,float dt) {
            int h=confirming?CONFIRM_H:draft!=null?184:H;
            g.fill(x-2,y-2,x+W+2,y+h+3,0xb4070911);
            g.fill(x-1,y-1,x+W+1,y+h+1,0xff3b4963);
            g.fill(x,y,x+W,y+h,BG);
            g.fill(x,y,x+W,y+29,0xff1a2438);
            g.fill(x,y,x+W,y+2,CYAN);
            g.fill(x+19,y+7,x+21,y+24,CYAN);
            g.fill(x+12,y+14,x+28,y+16,CYAN);
            g.fill(x+17,y+12,x+23,y+18,CYAN);
            g.fill(x+19,y+14,x+21,y+16,WHITE);
            g.fill(x+25,y+8,x+28,y+11,LILAC);
            g.drawString(font,Component.literal("ASTRAPLAY").withStyle(net.minecraft.ChatFormatting.BOLD),x+35,y+11,WHITE,false);
            if(draft!=null){
                line(g,"Team goal",232,11,CYAN,62);
                line(g,offer?"Custom goal • choose how to send it":"What should your group do?",13,41,WHITE,274);
                String counter=draft.length()+"/240";
                line(g,counter,287-font.width(counter),41,MUTED,46);
                if(unknownLocal)line(g,"Unknown Local goal. Edit it or choose Astra.",13,94,CORAL,274);
                else line(g,offer?"Choose Web build for unfamiliar subjects.":
                        view.ai()?"Enter uses Astra. Run locally stays offline.":"Local runs built-in patterns and actions.",13,94,CYAN,274);
                line(g,"Astra gets your goal and a game summary.",13,109,WHITE,274);
                line(g,"Web build searches your text. Keep it public.",13,123,MUTED,274);
                super.render(g,mx,my,dt);
                return;
            }
            if(confirming) {
                var live=AstraPlay.groups();
                String count=live.size()==1?"1 group":live.size()+" groups";
                line(g,count,W-13-font.width(count),11,MUTED,116);
                line(g,"Stop all groups?",13,40,WHITE,274);
                line(g,"This removes all AstraPlay bots and ends",13,58,MUTED,274);
                line(g,"any control of your character.",13,70,MUTED,274);
                super.render(g,mx,my,dt);
                return;
            }
            String top=skins || awaiting!=null?"Bot skins":links?"Link packs":groups?"Groups":adding && !hunt && !crew?"New group":edit?"Edit bots":packs?"Inventory":log?"Activity":crew?"Team":view.active()?view.mode():hunt?"Manhunt":hosted?"Hosting":"Single-player";
            if(hunt && !view.active() && !enable && pendingRunners!=null)top="Manhunt runners";
            if(packs && !links && !edit && activeLink()==SupplyLink.Mode.FULL)top=SupplyLink.Mode.FULL.label;
            if(games.size()>1 && !groups && !adding && view.active() && !edit && !packs && !crew && !log && !links){
                for(var game:games)if(game.selected())top="G"+game.id()+" • "+top;
            }
            line(g,top,W-12-font.width(top),11,view.active()?CYAN:MUTED,120);
            if(awaiting!=null){
                int done=CreatorSkins.finished(awaitFirst,awaitCount);
                line(g,"Loading Minecraft profiles",13,54,WHITE,274);
                line(g,done+" / "+awaitCount+" checked",13,73,CYAN,274);
                g.fill(x+13,y+91,x+287,y+95,0xff384963);
                g.fill(x+13,y+91,x+13+274*done/awaitCount,y+95,CYAN);
                line(g,"Missing skins use the default Minecraft look.",13,113,MUTED,274);
                line(g,"Start now to skip the wait.",13,130,MUTED,274);
            } else if(skins){
                String batch=CreatorSkins.NAMES.size()+" names • Page "+(skinPage+1)+"/"+skinPages();
                int right=287-font.width(batch);
                line(g,firstSkin<0?"Astra names • Varied skins":"First • "+CreatorSkins.name(firstSkin,0)+"_Bot",
                        13,59,firstSkin<0?MUTED:CYAN,right-18);
                line(g,batch,right,59,LILAC,138);
            } else if(links){
                var active=activeLink();
                line(g,view.active()?"Current mode • "+active.label:"How should this group share items?",13,35,CYAN,274);
                if(selected==SupplyLink.Mode.OFF){
                    line(g,"Each bot keeps its own inventory.",13,100,WHITE,274);
                    line(g,"Use All packs to move items between bots.",13,113,MUTED,274);
                } else if(selected==SupplyLink.Mode.FULL){
                    line(g,"All bots in this group share one inventory.",13,100,WHITE,274);
                    line(g,"36 slots with hotbar, plus armor and offhand.",13,113,MUTED,274);
                    line(g,"You and your friends keep your own items.",13,126,CYAN,274);
                } else {
                    line(g,"Share food and ingredients across this group.",13,100,WHITE,274);
                    line(g,"Tools, armor and offhands stay personal.",13,112,MUTED,274);
                    if(selected==SupplyLink.Mode.ALL){
                        line(g,hunt || view.mode().equals("Manhunt")?"Hunters may spend your backpack items.":"Bots may spend items in your backpack.",13,124,0xffffcf78,274);
                        line(g,"Your hotbar stays private. Survival only.",13,136,0xffffcf78,274);
                    } else line(g,"Only bots share. Your pack stays private.",13,124,CYAN,274);
                }
                if(selected==SupplyLink.Mode.FULL || active==SupplyLink.Mode.FULL)
                    line(g,"The lead bot keeps the items when unlinked.",13,148,0xffffcf78,274);
                else if(view.active())line(g,"Shared items used   "+view.sharedItems(),13,148,MUTED,274);
                else line(g,"Switching off leaves items where they are.",13,162,MUTED,274);
            } else if(groups){
                if(games.size()<4)line(g,"Select a group to manage it. "+stop.getTranslatedKeyMessage().getString()+" asks before stopping.",13,177,MUTED,274);
            } else if(packs){
                int pages=(view.bots().size()+PER_PAGE-1)/PER_PAGE;
                if(edit || view.sharingMode().isEmpty())line(g,edit?"Choose a bot":minecraft.player.isSpectator()?"Inventory • view only":"Inventory • drag or shift-click",13,36,CYAN,205);
                String pagesLabel="Page "+(botPage+1)+" / "+pages;
                line(g,pagesLabel,W-13-font.width(pagesLabel),36,MUTED,78);
            } else if(edit) {
                var who=view.bots().get(target);
                if(tab==2) {
                    if(who.number()==0) {
                        line(g,"Armor and offhand",13,86,WHITE,274);
                        line(g,"Auto wears upgrades and keeps old pieces.",13,132,WHITE,274);
                        if(who.runner())line(g,"Full iron crafts for every empty slot.",13,146,MUTED,274);
                        line(g,"Manual leaves your selections in place.",13,160,MUTED,274);
                    } else line(g,"Job for "+who.name(),13,85,WHITE,136);
                } else if(tab==3) {
                    line(g,modeStatus,13,87,WHITE,274);
                    if(canEdit()) {
                        line(g,allBots?"New bots in this group will use your choice.":"Only this bot will change mode.",13,150,WHITE,274);
                        line(g,"Your game mode stays the same.",13,166,MUTED,274);
                    } else {
                        line(g,"Changing bot modes requires /gamemode.",13,112,WHITE,274);
                        line(g,"Enable cheats in this world to use it.",13,128,MUTED,274);
                    }
                } else if(!canEdit()) {
                    line(g,"This world has cheats turned off.",13,92,WHITE,274);
                    line(g,"Effects and attributes use vanilla commands.",13,109,MUTED,274);
                    line(g,"You can still assign helper jobs.",13,126,CYAN,274);
                } else if(tab==0) {
                    String rank="Level "+level;line(g,rank,79-font.width(rank)/2,85,WHITE,76);
                } else {
                    String text=STATS[stat].name()+"   "+formatted();
                    line(g,text,150-font.width(text)/2,154,WHITE,208);
                }
            } else if(crew && !enable) {
                line(g,"Extra bots",13,37,CYAN,274);
                String total=count+" / "+MAX;
                line(g,total,150-font.width(total)/2,84,WHITE,68);
                if(!view.active())line(g,pendingLink.label,157,135,CYAN,130);
                else line(g,crewChanged?(runAll?"Runners share benches and spare supplies.":"One run. Helpers gather, deliver and defend."):"Existing roles stay unless you choose a preset.",13,136,WHITE,274);
                boolean driving=view.active()?view.self():self;
                String sizeLabel=driving?count+(count==1?" helper":" helpers")+" • You lead":
                    count==0?"1 bot • Leader only":(count+1)+" bots including the leader";
                if(!view.active() && count>0)sizeLabel=(runAll?"Shared benches":"One team run")+" • "+sizeLabel;
                line(g,sizeLabel,13,154,MUTED,274);
                line(g,count>10?"Spawns in batches. Large teams can cause lag.":"Runs use real items and change your world.",13,171,0xffffcc8c,275);
            } else if(log) {
                if(!separateLog())line(g,plans?"GPT-6.3 Astra":AstraPlay.learned()+" exchanges learned",13,38,LILAC,134);
                int row=59;
                if(plans){
                    line(g,view.active() && view.ai()?view.control():"Temporary requests • newest first",13,row,CYAN,274);row+=12;
                } else if(teamLog){
                    line(g,(view.mode().equals("Manhunt")?"Hunters ":"Helpers ")+(scroll+1)+"–"+Math.min(scroll+pageSize(),entries.size())+" of "+entries.size(),13,row,CYAN,274);
                    row+=12;
                } else if(view.active() && view.canTeam() && !wideList() && !view.helpers().isEmpty()) {
                    for(String member:view.helpers()) {line(g,member,13,row,CYAN,274);row+=12;}
                } else {
                    line(g,wideList() && !separateLog()?"Team and recent actions":"Newest first • Minecraft actions and strategies",13,row,MUTED,274);row+=12;
                }
                row+=5;
                g.fill(x+12,y+row-3,x+288,y+row-2,0xff394a65);
                if(entries.isEmpty())line(g,plans?"Use Send to Astra in J → Goal.":"No activity in this world yet.",13,row+8,MUTED,274);
                for(int i=scroll;i<Math.min(entries.size(),scroll+pageSize());i++) {
                    line(g,entries.get(i),13,row+4,(i-scroll)%2==0?WHITE:MUTED,274);row+=14;
                }
            } else if(hunt && !view.active() && !enable && pendingRunners!=null){
                line(g,runnerLabel(pendingRunners.size()),13,35,CYAN,185);
                String page="Page "+(runnerPage+1)+" / "+runnerPages;
                line(g,page,287-font.width(page),35,MUTED,86);
                line(g,"Click names to add or remove friends.",13,165,WHITE,274);
                line(g,inviteIssue==null?"Each friend accepts in chat.":inviteIssue,13,177,inviteIssue==null?LILAC:CORAL,274);
            } else if(hunt && !view.active() && !enable) {
                boolean team=!runners.isEmpty();
                line(g,"Hunters • "+(ai?"GPT-6.3 Astra":"Local"),13,37,CYAN,140);
                String total=hunters+" / "+MAX;
                line(g,total,150-font.width(total)/2,84,WHITE,68);
                if(hosted || team)line(g,"Packs • "+pendingLink.label,157,37,CYAN,130);
                else line(g,pendingLink.label,157,135,CYAN,130);
                line(g,team?"Any runner can move 2 blocks or hit a hunter.":"Move 2 blocks or hit a hunter to start.",13,152,WHITE,274);
                line(g,lethal?"Normal death rules apply.":"Lethal hunter hits leave you at 1 heart.",13,164,lethal?CORAL:CYAN,274);
                if(inviteIssue!=null)line(g,inviteIssue,13,176,CORAL,274);
                else if(team)line(g,"Each friend accepts in chat.",13,176,LILAC,274);
                else line(g,hunters>10?"Spawns in batches. Large hunts can cause lag.":"Real world changes. Other damage can kill.",13,176,0xffffcc8c,274);
            } else if(enable) {
                line(g,"Play with friends",13,43,WHITE,275);
                line(g,view.active()?"Your existing groups are still here.":"You are hosting this world.",13,61,CYAN,275);
                line(g,"Only you can start bots or control your player.",13,78,MUTED,275);
                line(g,"Friends accept duel and Manhunt invites in chat.",13,91,MUTED,275);
                line(g,"/astra share off stops all current groups.",13,109,MUTED,275);
                line(g,"Runs change terrain and use real items.",13,168,0xffffcc8c,275);
            } else if(friends && !view.active()) {
                line(g,"Choose a friend in your world to invite.",13,35,WHITE,275);
                line(g,"They have 30 seconds to accept. Real HP and gear.",13,47,MUTED,275);
            } else if(!view.active()) {
                line(g,ai?"Auto strategy • 12 per team, 1 per duel":CreatorSkins.selected>=0?"First bot • "+CreatorSkins.name(CreatorSkins.selected,0)+"_Bot":"Offline • No model requests",13,80,ai?LILAC:MUTED,275);
                String stopKey=stop.getTranslatedKeyMessage().getString();
                String reminder=self?"Your items and HP • WASD to take back control":"Runs change terrain. Duels use real HP and gear.";
                if(count>0)reminder=self?"Your items and HP • helpers skip duels":"Helpers skip duels • runs change your world.";
                if(pendingLink!=SupplyLink.Mode.OFF && !self)reminder="Packs • "+pendingLink.label+"   /   "+stopKey+" to confirm stop";
                line(g,reminder,13,184,0xffffcc8c,276);
            } else {
                line(g,view.activity(),13,37,WHITE,274);
                line(g,view.stats(),13,51,CYAN,274);
                line(g,view.control(),13,65,view.ai()?LILAC:MUTED,274);
                boolean full=activeLink()==SupplyLink.Mode.FULL;
                line(g,"XYZ  "+view.where(),13,79,MUTED,full?190:274);
                if(full)line(g,SupplyLink.Mode.FULL.label,287-font.width(SupplyLink.Mode.FULL.label),79,LILAC,82);
                String extra=view.paused()?"Actions paused. The world still runs.":view.canWatch()?"Watch uses spectator mode.":
                    view.self()?"WASD returns control to you.":view.stage().isBlank()?"Stop removes the bot from this world.":"Last milestone • "+view.stage();
                if(view.canTeam() && !view.paused())extra=view.helpers().size()+"/"+MAX+" helpers • "+view.delivered()+" items delivered • "+stop.getTranslatedKeyMessage().getString()+" to confirm stop";
                if(!view.canTeam()){
                if(view.mode().equals("Manhunt"))line(g,"Hunt • "+stop.getTranslatedKeyMessage().getString()+" to confirm stop",13,179,MUTED,160);
                else if(view.canWatch())line(g,view.helpers().size()+" helpers",13,179,MUTED,130);
                else if(!view.bots().isEmpty())line(g,view.canTeam()?view.helpers().size()+"/"+MAX+" helpers • "+view.delivered()+" items delivered":"One-on-one • "+stop.getTranslatedKeyMessage().getString()+" to confirm stop",13,179,MUTED,182);
                else line(g,extra,13,180,MUTED,274);
                }
            }
            super.render(g,mx,my,dt);
        }

        private final class Tile extends Button {
            private final String hint;
            private final int tint;
            private final ItemStack icon;
            private boolean chosen;
            Tile(int left,int top,int w,int h,String text,String note,Item item,int color,Runnable onClick) {
                super(left,top,w,h,Component.literal(text),button->onClick.run(),DEFAULT_NARRATION);
                hint=note;tint=color;icon=item==null?ItemStack.EMPTY:new ItemStack(item);
            }
            @Override protected void renderContents(GuiGraphics g,int mx,int my,float dt) {
                int l=getX(),t=getY(),w=getWidth(),h=getHeight();
                boolean hover=isHoveredOrFocused();
                int edge=chosen?tint:hover?0xff9eafc6:0xff384963;
                g.fill(l,t,l+w,t+h,edge);
                g.fill(l+1,t+1,l+w-1,t+h-1,hover?0xff334460:chosen?0xff22354a:0xff202b40);
                if(icon.isEmpty()) {
                    int tw=Panel.this.font.width(getMessage());
                    if(tw>w-6){
                        float scale=(w-6f)/tw;
                        g.pose().pushMatrix();
                        g.pose().translate(l+w/2f,t+h/2f);
                        g.pose().scale(scale,scale);
                        g.drawCenteredString(Panel.this.font,getMessage(),0,-4,tint);
                        g.pose().popMatrix();
                    } else g.drawCenteredString(Panel.this.font,getMessage(),l+w/2,t+(h-8)/2,tint);
                } else {
                    g.fill(l,t,l+2,t+h,tint);
                    g.renderItem(icon,l+9,t+(h-16)/2);
                    g.drawString(Panel.this.font,getMessage(),l+31,t+6,WHITE,false);
                    g.drawString(Panel.this.font,hint,l+31,t+18,MUTED,false);
                }
            }
        }
    }
}
