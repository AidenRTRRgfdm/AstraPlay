package dev.astraplay;

import net.minecraft.server.level.ServerPlayer;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/**
 * Optional strategy decisions, never tick-level input. No networking listener, shell strings,
 * keys, chat history, game files, screenshots or model-generated commands. Only an
 * explicit host goal can include free text.
 */
final class Pilot implements AutoCloseable {
    static final String MODEL="gpt-6.3-astra";
    static final int RUN_LIMIT=12, DUEL_LIMIT=1;
    static final String SCHEMA="""
        {"type":"object","additionalProperties":false,
         "properties":{
          "priority":{"type":"string","enum":["PROGRESS","FORAGE","STOCK_WOOD","SCOUT","DEFEND"]},
          "stance":{"type":"string","enum":["BALANCED","RUSH","COUNTER","FLANK","RETREAT"]},
          "low_health":{"type":"string","enum":["BALANCED","RUSH","COUNTER","FLANK","RETREAT"]},
          "heading":{"type":"integer","minimum":0,"maximum":7},
          "seconds":{"type":"integer","minimum":5,"maximum":45}},
         "required":["priority","stance","low_health","heading","seconds"]}
        """;
    private static final String INSTRUCTION="""
        You control a Minecraft Java 1.21.11 survival player in a private game.
        Return a single JSON action matching the schema. Use no tools, files, web or other agents.
        GUARD stays close. EXPLORE moves in your chosen direction. SPAR is a private
        mutually accepted duel. Helpers work with the main player and share its plan.
        MANHUNT is a private race to defeat the dragon. The lead hunter chases nearby and
        advances the speedrun when separated. The other hunters pursue the runner.
        RUN attempts the fastest path to the End. PROGRESS executes gathering, crafting, smelting,
        portal travel and combat according to the current stage. Prefer it while making progress.
        Override it briefly to FORAGE for food, STOCK_WOOD for three extra logs, SCOUT new terrain
        when stuck, or DEFEND while making progress. FOLLOW protects the owner. DUEL and MATCH are
        timed PvP sparring rounds. Choose a starting combat stance and another below 8 HP.
        RUSH pursues, COUNTER favors shield, FLANK circles, RETREAT briefly backs off.
        Heading 0=S,1=SE,2=E,3=NE,4=N,5=NW,6=W,7=SW selects the search direction.
        Seconds controls an optional priority override. The game handles inputs every tick.
        All numbers below are game data. HP and food are out of 20.
        """;

    record Decision(Runner.Goal priority,Combat.Stance stance,Combat.Stance low,int heading,int seconds) {
        static Decision parse(String raw) {
            if(raw==null || raw.length()>1024) throw new IllegalArgumentException("Bad answer length");
            JsonObject v=JsonParser.parseString(raw).getAsJsonObject();
            if (!v.keySet().equals(Set.of("priority","stance","low_health","heading","seconds")))
                throw new IllegalArgumentException("Bad keys");
            for(String key:List.of("priority","stance","low_health")) {
                if(!v.get(key).isJsonPrimitive() || !v.getAsJsonPrimitive(key).isString())
                    throw new IllegalArgumentException("Expected string");
            }
            int d=number(v,"heading",0,7), duration=number(v,"seconds",5,45);
            return new Decision(Runner.Goal.valueOf(v.get("priority").getAsString()),
                    Combat.Stance.valueOf(v.get("stance").getAsString()),
                    Combat.Stance.valueOf(v.get("low_health").getAsString()),d,duration);
        }
        private static int number(JsonObject v,String key,int lo,int hi) {
            if(!v.getAsJsonPrimitive(key).isNumber())throw new IllegalArgumentException("Bad type");
            int n=v.get(key).getAsBigDecimal().intValueExact();
            if(n<lo||n>hi)throw new IllegalArgumentException("Bad range");
            return n;
        }
        String summary(boolean duel) {
            return (duel?stance+" / "+low:priority+" / "+stance).toLowerCase(Locale.ROOT).replace('_',' ');
        }
    }

    private record Answer(Decision plan,GoalPlan goals,String error) {
        static Answer failure(String reason){return new Answer(null,null,reason);}
    }
    // The saved counter bounds autonomous strategy only. A host who explicitly
    // submits a goal can always make that request, including on an old 12/12 save.
    private final int strategyLimit;
    private int autoCalls,successes,appliedTick,priorStage=-1,priorMined=-1;
    private long nextTime=Long.MIN_VALUE;
    private CompletableFuture<Answer> pending;
    private volatile Process child;
    private volatile boolean closed,abandoned;
    private String queuedGoal;
    private boolean queuedWeb;
    private boolean sentGoal;
    private GoalPlan ready;
    private String goalFailure="";
    private String problem="";
    private Decision active;
    private final boolean duel;

    Pilot(boolean duel) {this.duel=duel;strategyLimit=duel?DUEL_LIMIT:RUN_LIMIT;}
    int callsUsed(){return autoCalls;}
    void restoreCalls(int used){autoCalls=Math.clamp(used,0,strategyLimit);}
    /** Called on the server thread. Only the newest order can affect the next decision. */
    String requestGoal(String prompt) {return requestGoal(prompt,false);}
    String requestGoal(String prompt,boolean web) {
        if(closed)return "Astra session ended";
        if(prompt==null || prompt.isBlank() || prompt.length()>240 || prompt.codePoints().anyMatch(Character::isISOControl))
            return "Enter a goal of 1–240 characters on one line";
        clearGoal();
        queuedGoal=prompt.strip();
        queuedWeb=web;
        problem="";
        return null;
    }

    // Both results are single-use. The server checks them immediately after tick().
    GoalPlan takePlan(){var result=ready;ready=null;return result;}
    String goalError(){var result=goalFailure;goalFailure="";return result;}

    void clearGoal() {
        queuedGoal=null;queuedWeb=false;
        ready=null;
        goalFailure="";
        active=null;
        nextTime=System.nanoTime()+TimeUnit.SECONDS.toNanos(45);
        if(pending!=null) {
            // Leave the slot occupied until the worker has closed its child and files.
            // A reply that already finished, but hasn't been applied, is stale too.
            abandoned=true;
            Process p=child;
            if(p!=null && p.isAlive())p.destroyForcibly();
        }
    }

    /** True only while a host goal is queued or waiting for a decision. */
    boolean hasGoal(){return queuedGoal!=null || pending!=null && !abandoned && sentGoal;}
    boolean waitingFirst() {return pending!=null && !abandoned && successes==0;}
    String status() {
        if(!problem.isEmpty()) return "Local • "+problem;
        if(queuedGoal!=null) return "Astra goal queued";
        if(pending!=null && !abandoned)return sentGoal?"Astra planning your goal":
                "Astra thinking • Auto "+autoCalls+"/"+strategyLimit;
        if(autoCalls>=strategyLimit)return "Auto strategy done • Goals available";
        if(active!=null)return "Astra "+autoCalls+"/"+strategyLimit+" auto • "+active.summary(duel);
        return "Astra ready";
    }

    /** Executed only by the owner session on the integrated server. */
    void tick(String mode,Worker w,Runner runner,LivingEntity opponent) {
        if(closed)return;
        long now=System.nanoTime();
        if(abandoned) {
            if(!pending.isDone())return;
            pending=null;
            abandoned=false;
        }
        if(pending!=null && pending.isDone()) {
            Answer answer=pending.getNow(null);
            pending=null;
            nextTime=now+TimeUnit.SECONDS.toNanos(45);
            if(sentGoal) {
                if(answer==null || answer.goals()==null) {
                    goalFailure=answer==null?"no reply":answer.error();
                    AstraPlay.plan("Goal failed • "+goalFailure);
                } else {
                    successes++;
                    ready=answer.goals();
                    AstraPlay.plan("Your goal • "+(ready.steps.isEmpty()?"Unsupported goal":
                        ready.steps.size()+" planned step"+(ready.steps.size()==1?"":"s")));
                }
                return;
            }
            if(answer==null || answer.plan()==null) {
                problem=answer==null?"no reply":answer.error();
                active=null;
                w.combat.stance=Combat.Stance.BALANCED;
                if(runner!=null)runner.goal(Runner.Goal.PROGRESS,0);
                AstraPlay.plan("Local fallback • "+problem);
                AstraPlay.LOG.warn("Planner unavailable ({}). Using local play.",problem);
            } else {
                successes++;
                active=answer.plan();appliedTick=w.bot.tickCount;
                if(runner!=null)runner.goal(active.priority(),active.seconds()*20);
                w.setCourse(active.heading());
                String goal=duel?"Duel":runner==null?mode.substring(0,1)+mode.substring(1).toLowerCase(Locale.ROOT):switch(active.priority()) {
                    case PROGRESS -> "Advance"; case FORAGE -> "Find food"; case STOCK_WOOD -> "Gather wood";
                    case SCOUT -> "Scout"; case DEFEND -> "Defend";
                };
                String style=active.stance().name().toLowerCase(Locale.ROOT);
                String low=active.low().name().toLowerCase(Locale.ROOT);
                AstraPlay.plan("Strategy "+autoCalls+" • "+goal+" / "+style+" • low HP "+low);
                AstraPlay.LOG.info("Astra decision {}/{}: {}",autoCalls,strategyLimit,active.summary(duel));
            }
        }
        if(active!=null) {
            Combat.Stance stance=w.bot.getHealth()<=8?active.low():active.stance();
            if(stance==Combat.Stance.RETREAT && (w.bot.tickCount-appliedTick)%180>46) stance=Combat.Stance.COUNTER;
            w.combat.stance=stance;
        }
        if(pending!=null)return;
        if(queuedGoal==null && (!problem.isEmpty() || autoCalls>=strategyLimit || now<nextTime))return;
        String request=queuedGoal;
        boolean requested=request!=null;
        boolean web=requested && queuedWeb;
        String state=web?referenceRequest(request):snapshot(mode,w,runner,opponent);
        sentGoal=requested;
        queuedGoal=null;queuedWeb=false;
        priorStage=runner==null?0:runner.best;priorMined=w.hands.mined;
        if(requested)AstraPlay.plan(web?"Sent web build request":"Sent your goal");
        else{
            autoCalls++;
            String stage=runner==null?mode.toLowerCase(Locale.ROOT):runner.milestone;
            AstraPlay.plan("Auto "+autoCalls+" • "+stage+" • "+Math.round(w.bot.getHealth())+" HP / "+w.bot.getFoodData().getFoodLevel()+" food");
        }
        pending=new CompletableFuture<>();
        var dest=pending;
        Thread.ofPlatform().name("AstraPlay-strategy").daemon().start(()->{
            try { dest.complete(invoke(state,request,web)); }
            catch(Exception ex) { dest.complete(Answer.failure("planner unavailable")); }
        });
    }

    private String snapshot(String mode,Worker w,Runner r,LivingEntity opponent) {
        ServerPlayer a=w.bot;
        Bag b=w.bag;
        JsonObject j=new JsonObject();
        j.addProperty("mode",mode);
        if(queuedGoal!=null) {
            j.addProperty("host_goal",queuedGoal);
            j.addProperty("self",!(a instanceof Avatar));
            j.addProperty("stone_blocks",b.count(ItemTags.STONE_TOOL_MATERIALS));
        }
        var group=AstraPlay.runningView();
        j.addProperty("creative_builders",group.bots().stream().filter(AstraPlay.BotTarget::creative).count());
        j.addProperty("helpers",group.helpers().size());
        j.addProperty("items_delivered",group.delivered());
        j.addProperty("dimension",a.level().dimension()==Level.NETHER?"nether":a.level().dimension()==Level.END?"end":"overworld");
        j.addProperty("hp",Math.round(a.getHealth())); j.addProperty("food",a.getFoodData().getFoodLevel());
        j.addProperty("time_ticks",a.tickCount);
        j.addProperty("enemies_near",a.level().getEntitiesOfClass(LivingEntity.class,a.getBoundingBox().inflate(14),e->e instanceof Enemy && e.isAlive()).size());
        j.addProperty("in_water",a.isInWater()); j.addProperty("burning",a.isOnFire());
        j.addProperty("armor",a.getArmorValue()); j.addProperty("shield",a.getOffhandItem().is(Items.SHIELD));
        if(opponent!=null) {
            j.addProperty("opponent_hp",Math.round(opponent.getHealth()));
            j.addProperty("opponent_shield",opponent.getOffhandItem().is(Items.SHIELD));
            j.addProperty("opponent_armor",opponent.getArmorValue());
            j.addProperty("range",Math.round(a.distanceTo(opponent)));
        }
        if(r!=null) {
            j.addProperty("stage",r.milestone);
            j.addProperty("stalled",priorStage==r.best && priorMined==w.hands.mined);
            j.addProperty("blocks_mined",w.hands.mined);
        }
        if(r!=null || queuedGoal!=null) {
            j.addProperty("logs",b.count(ItemTags.LOGS));j.addProperty("planks",b.count(ItemTags.PLANKS));
            j.addProperty("edibles",b.count(Bag::edible));j.addProperty("picks",b.count(ItemTags.PICKAXES));
            j.addProperty("raw_iron",b.count(Items.RAW_IRON));j.addProperty("iron_ore",b.count(s->OreSupply.iron(s) && !s.is(Items.RAW_IRON)));j.addProperty("iron",b.count(Items.IRON_INGOT));
            j.addProperty("diamonds",b.count(Items.DIAMOND));j.addProperty("obsidian",b.count(Items.OBSIDIAN));
            j.addProperty("rods",b.count(Items.BLAZE_ROD));j.addProperty("pearls",b.count(Items.ENDER_PEARL));
            j.addProperty("eyes",b.count(Items.ENDER_EYE));
        }
        return j.toString();
    }

    static String referenceRequest(String request){
        var j=new JsonObject();
        j.addProperty("host_goal",request);
        return j.toString();
    }

    static List<String> command(Path cli,Path schema,Path response){
        return command(cli,schema,response,false);
    }
    static List<String> command(Path cli, Path schema, Path response,boolean web) {
        var args=new ArrayList<>(List.of(cli.toString(),"-a","never","exec","--ignore-user-config",
                "--ephemeral","--skip-git-repo-check","--sandbox","read-only","--model",MODEL,
                "-c","model_reasoning_effort=\"low\"","-c",web?"web_search=\"live\"":"web_search=\"disabled\"",
                "--output-schema",schema.toString(),"--output-last-message",response.toString(),"--color","never"));
        for(String feature:List.of("apps","plugins","computer_use","browser_use","hooks","memories",
                "multi_agent","shell_tool","unified_exec","chronicle")) {
            args.add("--disable");args.add(feature);
        }
        args.add("-");
        return List.copyOf(args);
    }

    private Answer invoke(String state,String request,boolean web) throws IOException,InterruptedException {
        boolean requested=request!=null;
        Path cli=CodexInstallation.executable();
        if(cli==null)return Answer.failure("install Codex CLI");
        Path dir=Files.createTempDirectory("astraplay-");
        Path schema=dir.resolve("moves.json"), reply=dir.resolve("choice.json"), errors=dir.resolve("cli.log");
        try {
            Files.writeString(schema,requested?GoalPlan.SCHEMA:SCHEMA,StandardCharsets.UTF_8);
            var pb=new ProcessBuilder(command(cli,schema,reply,web)).directory(dir.toFile());
            // CLI diagnostics can echo stdin. Never write a host goal to a log.
            pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            pb.redirectError(requested?ProcessBuilder.Redirect.DISCARD:ProcessBuilder.Redirect.to(errors.toFile()));
            // Use the installed CLI's sign-in. Never forward Minecraft's environment as API credentials.
            CodexInstallation.environment(pb);
            if(closed || abandoned)return Answer.failure("cancelled");
            Process proc=pb.start();child=proc;
            if(closed || abandoned) {proc.destroyForcibly();return Answer.failure("cancelled");}
            String instructions=web?GoalPlan.WEB_INSTRUCTION:requested?GoalPlan.INSTRUCTION:INSTRUCTION;
            try(var stream=proc.getOutputStream()) {stream.write((instructions+state+"\n").getBytes(StandardCharsets.UTF_8));}
            if(!proc.waitFor(requested?90:35,TimeUnit.SECONDS))return Answer.failure("Astra timed out");
            if(proc.exitValue()!=0 || !Files.isRegularFile(reply))return Answer.failure(requested?"Codex error":diagnose(errors));
            if(Files.size(reply)>(requested?GoalPlan.MAX_BYTES:2048))return Answer.failure("invalid reply");
            try {
                String result=Files.readString(reply);
                if(web)return new Answer(null,GoalPlan.webPlan(result,request),"");
                return requested?new Answer(null,GoalPlan.parse(result,request),""):new Answer(Decision.parse(result),null,"");
            } catch(RuntimeException bad) {return Answer.failure("invalid reply");}
        } finally {
            Process proc=child;
            if(proc!=null && proc.isAlive())proc.destroyForcibly().waitFor();
            child=null;
            for(Path p:List.of(reply,schema,errors,dir))try { Files.deleteIfExists(p); }catch(IOException ignored){}
        }
    }

    private static String diagnose(Path log) {
        try {
            if(Files.size(log)>131072)return "Codex error";
            String error=Files.readString(log).toLowerCase(Locale.ROOT);
            if(error.contains("usage limit") || error.contains("rate limit") || error.contains("quota"))return "Codex reported a usage or rate limit";
            if(error.contains("log in") || error.contains("not logged") || error.contains("login required"))return "sign in to Codex";
            if(error.contains("unauthorized") || error.contains("401"))return "Codex reauthentication needed";
            if(error.contains("forbidden") || error.contains("403"))return "access denied";
            if(error.contains("unreachable") || error.contains("network error"))return "Codex offline";
            if(error.contains("unknown feature") || error.contains("unexpected argument"))return "update Codex";
            if(error.contains("not supported") || error.contains("model_not_found") || error.contains("does not exist") || error.contains("do not have access to model"))return "model unavailable";
        } catch(IOException ignored){}
        return "Codex error";
    }

    @Override public void close() {
        closed=true;
        clearGoal();
    }
}
