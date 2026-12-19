package dev.astraplay;

import dev.astraplay.GoalPrompt.Kind;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** No login, model inference, skin lookup or player files are required by these checks. */
public final class PlatformCheck {
    private static void check(boolean value,String test){
        if(!value)throw new AssertionError(test);
    }
    private static Path fixture(Path path)throws Exception{
        Files.createDirectories(path.getParent());
        Files.writeString(path,"test");
        path.toFile().setExecutable(true,true);
        return path;
    }
    private static void paths(Path root)throws Exception{
        Path home=root.resolve("Sample User");
        Path virtual=home.resolve("Library/Application Support/ModrinthApp/instance-data/home");
        check(home.equals(CodexInstallation.profile(false,Map.of("HOME",virtual.toString()),virtual.toString(),"Sample User")),"Modrinth home on macOS");
        check(CodexInstallation.macProfile(virtual,"nobody")==null,"wrong home");
        check(home.equals(CodexInstallation.profile(true,Map.of("USERPROFILE",home.toString()),virtual.toString(),"user")),"Windows profile");
        Path cli=fixture(home.resolve("AppData/Local/Programs/OpenAI/Codex/bin/codex.exe"));
        check(cli.equals(CodexInstallation.locate(true,"amd64",Map.of(),home)),"Windows installer");
        check(CodexInstallation.locate(true,"amd64",Map.of("ASTRAPLAY_CODEX","codex.exe"),home)==null,"reject relative paths");
        var script=fixture(root.resolve("codex.cmd"));
        check(CodexInstallation.locate(true,"amd64",Map.of("ASTRAPLAY_CODEX",script.toString()),home)==null,"reject Windows scripts");
        check(CodexInstallation.locate(true,"amd64",Map.of("ASTRAPLAY_CODEX","bad\0value"),home)==null,"invalid override");
        Files.delete(cli);
        Path pkg=home.resolve("AppData/Roaming/npm/node_modules/@openai/codex/node_modules/@openai");
        for(boolean arm:new boolean[]{true,false}){
            String variant=arm?"arm64":"x64",cpu=arm?"aarch64":"x86_64";
            var exe=fixture(pkg.resolve("codex-win32-"+variant+"/vendor/"+cpu+"-pc-windows-msvc/bin/codex.exe"));
            check(exe.equals(CodexInstallation.locate(true,cpu,Map.of(),home)),"Windows npm "+variant);
        }
        Path bin=home.resolve("CLI with spaces/bin");
        Path installed=fixture(bin.resolve("codex.exe"));
        check(installed.equals(CodexInstallation.locate(false,"aarch64",Map.of("ASTRAPLAY_CODEX",installed.toString()),home)),"override with spaces");
        if(!CodexInstallation.windows()){
            var mac=fixture(bin.resolve("codex"));
            check(mac.equals(CodexInstallation.locate(false,"aarch64",Map.of("CODEX_INSTALL_DIR",bin.toString()),home)),"macOS CLI install path");
        }
        var process=new ProcessBuilder("unused");
        var keys=List.of("OPENAI_API_KEY","CODEX_API_KEY","OPENAI_BASE_URL","CODEX_THREAD_ID");
        for(String key:keys)process.environment().put(key,"placeholder");
        process.environment().put("CODEX_HOME",home.toString());
        CodexInstallation.environment(process);
        for(String key:keys)check(!process.environment().containsKey(key),"environment "+key);
        check(home.toString().equals(process.environment().get("CODEX_HOME")),"respect explicit CLI home");
    }
    private static void profiles(){
        check(CreatorSkins.selected==CreatorSkins.OFF,"skins default off");
        check(CreatorSkins.NAMES.getFirst().equals("DrDonutt"),"first creator");
        check(CreatorSkins.NAMES.stream().map(n->n.toLowerCase(java.util.Locale.ROOT)).distinct().count()
                ==CreatorSkins.NAMES.size() && CreatorSkins.NAMES.size()>AstraPlay.BOT_LIMIT,"one creator per bot");
        check(CreatorSkins.NAMES.get(2).equals("0823k"),"third creator");
        for(String name:CreatorSkins.NAMES){
            var ref=CreatorSkins.reference(name);
            check(ref!=null && ref.hasSignature() && ref.name().equals("textures"),"missing skin reference "+name);
            var data=new String(java.util.Base64.getDecoder().decode(ref.value()),StandardCharsets.UTF_8);
            String url=com.google.gson.JsonParser.parseString(data).getAsJsonObject().getAsJsonObject("textures")
                    .getAsJsonObject("SKIN").get("url").getAsString();
            check(url.matches("https?://textures[.]minecraft[.]net/texture/[0-9a-f]+"),"skin host "+name);
        }
        for(int first=0;first<CreatorSkins.NAMES.size();first++){
            var seen=new HashSet<String>();
            var ids=new HashSet<java.util.UUID>();
            for(int group:new int[]{1,2,10,100,101})for(int slot=0;slot<=100;slot++){
                String alias=Session.fullName(group,slot==0?"AstraBot":"Astra_"+slot);
                var a=CreatorSkins.appearance(alias,group,first,slot);
                var p=a.profile();
                check(p.name().matches("[a-zA-Z0-9_]{1,16}") && p.name().contains("_Bot"),"name format");
                check(seen.add(p.name()) && ids.add(p.id()),"duplicate player "+p.name());
                check(p.properties().isEmpty(),"offline skin fallback");
                var regular=CreatorSkins.appearance(alias,group,CreatorSkins.OFF,slot).profile();
                check(p.id().equals(regular.id()) && alias.equals(regular.name()),"stable alias");
            }
        }
    }
    private static void plans(){
        String valid="""
            {"priority":"PROGRESS","stance":"RUSH","low_health":"COUNTER","heading":3,"seconds":24}
            """.trim();
        check(Pilot.Decision.parse(valid).heading()==3,"valid decision");
        for(String bad:List.of("{}",valid.replace(":3,",":8,"),valid.replace(":3,",":-1,"),
                valid.replace(":3,",":0.1,"),valid.replace(":24}",":4}"),valid.replace(":24}",":46}"),
                valid.replace("\"RUSH\"","[\"RUSH\"]"),valid.replace("RUSH","RUN_COMMAND"),
                valid.replace("}",",\"command\":\"hello\"}"),"x".repeat(2000))){
            try{Pilot.Decision.parse(bad);throw new AssertionError("invalid reply accepted");}
            catch(RuntimeException expected){}
        }
    }
    private static void expectGoal(GoalPrompt expected,String... prompts){
        for(String text:prompts){
            var actual=GoalPrompt.parse(text);
            check(expected.equals(actual),"goal '"+text+"': expected "+expected+", got "+actual);
        }
    }
    private static void goals(){
        expectGoal(new GoalPrompt(Kind.PROGRESS,0,-1,0,0,0),"progress","beat the game","speedrun");
        expectGoal(new GoalPrompt(Kind.SCOUT,0,-1,0,0,0),"scout","explore");
        expectGoal(new GoalPrompt(Kind.DEFEND,0,-1,0,0,0),"defend","protect me");
        expectGoal(new GoalPrompt(Kind.FOLLOW,0,-1,0,0,0),"follow me","come here");
        expectGoal(new GoalPrompt(Kind.WOOD,3,-1,0,0,0),"stock_wood","get wood");
        expectGoal(new GoalPrompt(Kind.WOOD,10,-1,0,0,0),"get 10 logs"," Could you please GET me  ten logs? ");
        expectGoal(new GoalPrompt(Kind.WOOD,5,-1,0,0,0),"chop down 5 trees");
        expectGoal(new GoalPrompt(Kind.FOOD,4,-1,0,0,0),"forage","find food");
        expectGoal(new GoalPrompt(Kind.IRON,3,-1,0,0,0),"mine 3 iron","get raw iron");
        expectGoal(new GoalPrompt(Kind.STONE,16,-1,0,0,0),"mine stone","get cobblestone");
        expectGoal(new GoalPrompt(Kind.STONE,64,-1,0,0,0),"gather 64 cobble, please!");
        expectGoal(new GoalPrompt(Kind.DIAMONDS,3,-1,0,0,0),"find diamonds");
        expectGoal(new GoalPrompt(Kind.DIAMONDS,1,-1,0,0,0),"mine a diamond","mine 1 diamond ore");
        for(Kind kind:List.of(Kind.BALANCED,Kind.RUSH,Kind.COUNTER,Kind.FLANK,Kind.RETREAT,Kind.CLEAR,Kind.STATUS))
            expectGoal(new GoalPrompt(kind,0,-1,0,0,0),kind.name());
        var directions=List.of("south","south-east","east","ne","north","north west","w","southwest");
        for(int i=0;i<directions.size();i++)
            expectGoal(new GoalPrompt(Kind.SCOUT,0,i,0,0,0),"explore "+directions.get(i));
        expectGoal(new GoalPrompt(Kind.GO,0,-1,100,64,-30),"go to 100 64 -30","walk to 100, 64, -30","goto +100,64,-30");
        check(GoalPrompt.parse(null)==null,"null prompt");
        for(String bad:List.of("","  ","do not mine iron","don't get 3 logs","mine iron and get wood",
                "scout then defend","go north or south","/kill @a","get wood; /kill @a","get\nwood",
                "get 0 logs","mine -3 iron","get 65 logs","mine 2.5 diamonds","get 99999999999 stone",
                "mine food","chop down iron","get oak logs","go to 1 2","go to 1 2 3 4",
                "go to ~ ~ ~","go to 1 2.5 3","go to -30000000 64 0","go to 0 0 30000000",
                "go to 0 2032 0","go to 0 -2033 0","go to 999999999999 0 0"," ".repeat(256)+"scout"))
            check(GoalPrompt.parse(bad)==null,"invalid goal accepted: "+bad);
    }
    private static void goalPlans(){
        var local=Blueprint.parse("build me a castle");
        check(local!=null && local.kind==Blueprint.Kind.CASTLE,"local castle request");
        check(Blueprint.parse("don't build me a castle")==null,"no negated castle");
        check(Blueprint.parse("build a castle then follow me")==null,"keep compound build instructions intact");
        String logs="""
            {"action":"WOOD","args":[8],"material":"ANY","boxes":[]}
            """.strip();
        String castle="""
            {"action":"CASTLE","args":[],"material":"STONE","boxes":[]}
            """.strip();
        String custom="""
            {"action":"CUSTOM","args":[],"material":"WOOD","boxes":[[0,0,0,4,1,0],[0,0,1,0,1,4]]}
            """.strip();
        String sequence="{\"steps\":["+logs+","+castle+","+custom+"]}";
        var steps=GoalPlan.parse(sequence).steps;
        check(steps.size()==3 && steps.get(0).goal().equals(GoalPrompt.parse("get 8 logs")),"typed first step");
        var fort=steps.get(1).build();
        check(fort.kind==Blueprint.Kind.CASTLE && fort.material==Blueprint.Material.STONE &&
                fort.blocks.equals(local.blocks),"planner uses the castle preset");
        var corner=steps.get(2).build();
        check(corner.kind==Blueprint.Kind.CUSTOM && corner.material==Blueprint.Material.WOOD &&
                corner.blocks.size()==18 && corner.width==5 && corner.depth==5,"custom corner wall");
        String arch=custom.replace("[0,0,0,4,1,0],[0,0,1,0,1,4]",
                "[0,0,0,4,4,0,24],[1,0,0,3,3,0,0],[1,7,0,3,7,0,25]").replace("WOOD","ANY");
        var painted=GoalPlan.parse(sequence.replace(custom,arch)).steps.getLast().build();
        check(painted.painted() && painted.blocks.size()==16 && painted.height==8 &&
                painted.blocks.getLast().getY()==7 && painted.paint(painted.blocks.getFirst())==24 &&
                painted.paint(painted.blocks.getLast())==25,"multi-color design with cutout and empty layers");
        check(GoalPlan.webPlan("{\"steps\":["+arch+"]}","build an arch").steps.size()==1,"online design");
        for(var invalid:List.of(logs,castle,custom,arch+","+logs,arch+","+arch)){
            try{GoalPlan.webPlan("{\"steps\":["+invalid+"]}","build an arch");throw new AssertionError("web action accepted");}
            catch(IllegalArgumentException expected){}
        }
        String shape="""
            {"steps":[{"action":"FORMATION","args":[7,3,15],"material":"ANY","boxes":[[-4,2],[0,2],[4,2]]}]}
            """;
        var arrangement=GoalPlan.parse(shape).steps.getFirst().goal();
        check(arrangement.offsets().size()==3 && arrangement.z()==15 && arrangement.offsets().getFirst().right()==-4,"freeform formation");
        for(String bad:List.of(shape.replace("7,3,15","8,3,15"),shape.replace("7,3,15","0,3,15"),
                shape.replace("7,3,15","7,0,15"),shape.replace("[-4,2]","[0,2]"),
                shape.replace("[-4,2]","[0,0]"),shape.replace("[4,2]","[97,2]"))){
            try{GoalPlan.parse(bad);throw new AssertionError("Invalid formation accepted");}
            catch(IllegalArgumentException expected){}
        }
        var legacy=Blueprint.custom(Blueprint.Material.ANY,List.of(new int[]{0,0,0,5,5,2}));
        var colored=CreativePalette.decorate(legacy,"build something red and blue");
        check(colored.blocks.equals(legacy.blocks) && colored.blocks.stream().map(colored::paint).distinct().count()==2 &&
                colored.blocks.stream().allMatch(p->colored.paint(p)==12 || colored.paint(p)==15),"legacy palette");
        check(CreativePalette.decorate(corner,null)==corner && CreativePalette.decorate(painted,null)==painted,"explicit wood or colors preserved");
        var legacyDuck=GoalPlan.parse("{\"steps\":["+custom.replace("WOOD","ANY")+"]}","build me a duck").steps.getFirst().build();
        check(legacyDuck.painted() && legacyDuck.blocks.stream().anyMatch(p->legacyDuck.paint(p)==5),"upgrade a plain duck");
        var copy=Blueprint.restoreVoxels(painted.kind,painted.material,painted.width,painted.depth,painted.voxels());
        check(copy.blocks.equals(painted.blocks) && java.util.Arrays.equals(copy.voxels(),painted.voxels()),"painted plan save");
        for(String bad:List.of(arch.replace(",24]",",26]"),arch.replace(",24]",",-1]"),
                arch.replace(",24]","]"),arch.replace(",25]","]"),arch.replace("4,4,0,24","4,32,0,24"),
                arch.replace(",24]",",0]").replace(",25]",",0]"))){
            try{GoalPlan.parse(sequence.replace(custom,bad));throw new AssertionError("Invalid sculpture accepted");}
            catch(IllegalArgumentException expected){}
        }
        check(!GoalPlan.supportsLocal("unknownxyz") && !GoalPlan.supportsLocal("web build a duck") &&
                !GoalPlan.supportsLocal("ai build a duck") && GoalPlan.supportsLocal("build me a duck") &&
                GoalPlan.supportsLocal("guard me") && GoalPlan.supportsLocal("build a wall then follow me"),"offline edits");
        var duck=Sculptures.parse("build me a duck");
        check(duck!=null && duck.painted() && duck.blocks.stream().map(duck::paint).distinct().count()>=5,"local duck detail");
        for(String size:List.of("small","medium","big","giant")){
            var bird=Sculptures.parse("build a "+size+" duck");
            var eyes=bird.blocks.stream().filter(p->bird.paint(p)==16).toList();
            check(eyes.stream().anyMatch(p->p.getX()<bird.width/2) &&
                    eyes.stream().anyMatch(p->p.getX()>bird.width/2) &&
                    eyes.stream().allMatch(p->p.getZ()<Math.round(3*bird.width/11f)),
                    size+" duck has front eyes only");
        }
        String repeated="""
            {"steps":[{"action":"CUSTOM","args":[],"material":"ANY","boxes":[
            [3,0,3,11,6,12,1],[4,9,2,10,14,7,1],[3,10,3,11,13,6,1],
            [5,12,2,5,13,2,16],[9,12,2,9,13,2,16],[3,12,3,3,13,4,16],[11,12,3,11,13,4,16]]}]}
            """;
        var fixed=GoalPlan.parse(repeated,"build me a duck").steps.getFirst().build();
        check(fixed.blocks.stream().filter(p->fixed.paint(p)==16).count()==4 &&
                fixed.blocks.stream().filter(p->fixed.paint(p)==16).allMatch(p->p.getZ()==0),"one pair of front eyes");
        for(String keep:List.of("build a four-eyed duck","build a robot")){
            var other=GoalPlan.parse(repeated,keep).steps.getFirst().build();
            check(other.blocks.stream().filter(p->other.paint(p)==16).count()==12 &&
                    other.blocks.equals(fixed.blocks),"preserve requested markings and geometry");
        }
        check(Sculptures.parse("don't build a duck")==null && Sculptures.parse("build a duck in a top hat")==null,
                "preserve custom details for the planner");
        for(var type:List.of(Blueprint.Kind.CASTLE,Blueprint.Kind.TOWER)){
            var coloredFort=Fort.design(Blueprint.of(type,Blueprint.Material.ANY,0),true);
            check(coloredFort.painted() && coloredFort.height>8 && coloredFort.blocks.stream().map(coloredFort::paint).distinct().count()>=6,"Creative coloredFort detail");
            for(int n=5;n<=64;n++){
                var scaled=Fort.design(Blueprint.of(type,Blueprint.Material.WOOD,n));
                check(scaled.width==n && scaled.depth==n,"Creative fort dimensions");
            }
        }
        check(GoalPlan.local("build a blue duck then guard me",true).steps.size()==2,"creative goal sequence");
        check(GoalPlan.parse("{\"steps\":[]}").steps.isEmpty(),"planner can decline unsupported actions");
        String many="{\"steps\":["+(logs+",").repeat(39)+logs+"]}";
        check(GoalPlan.parse(many).steps.size()==40,"long action sequence");
        var chain=GoalPlan.local("go 1 1 1 then ".repeat(7)+"build a 22x20 stone platform then guard me");
        check(chain!=null && chain.steps.size()==9 && chain.steps.get(7).build().blocks.size()==440 &&
                chain.steps.getLast().goal().kind()==GoalPrompt.Kind.DEFEND,"local chain of nine");
        check(GoalPlan.local("build a tower then clear")==null &&
                GoalPlan.local("go 1 1 1 then ".repeat(7)+"invalid")==null,"atomic local validation");
        var floor=GoalPlan.parse(sequence.replace(custom,
                "{\"action\":\"PLATFORM\",\"args\":[22,20],\"material\":\"STONE\",\"boxes\":[]}")).steps.getLast().build();
        check(floor.blocks.equals(chain.steps.get(7).build().blocks),"AI and local agree on platform");
        var castle41=Blueprint.parse("build me a huge castle");
        check(castle41.width==41 && castle41.blocks.size()>420 &&
                castle41.blocks.equals(Blueprint.parse("build a 41x41 castle").blocks),"large castle");
        check(Blueprint.parse("build a 65x65 castle")==null && Blueprint.parse("build a 41x20 castle")==null,
                "do not silently shrink preset");
        String column="[0,0,0,63,31,63]";
        var expanded=GoalPlan.parse(sequence.replace("[0,0,0,4,1,0],[0,0,1,0,1,4]",
                (column+",").repeat(25)+column)).steps.getLast().build();
        check(expanded.height==32 && expanded.blocks.size()==64*64*32 &&
                expanded.blocks.getLast().getY()==31,"merge overlapping boxes including top layer");
        check(Blueprint.restore(floor.kind,floor.material,floor.blocks).blocks.equals(floor.blocks),
                "large block list round trip");
        check(Blueprint.restore(local.kind,local.material,local.blocks).blocks.equals(local.blocks),
                "legacy castle round trip");
        for(String bad:List.of(
                "{}",sequence+" true",sequence.replace("steps","actions"),
                sequence.replace("WOOD","/kill @a"),sequence.replace("WOOD","CLEAR"),
                sequence.replace("[8]","[8,1]"),sequence.replace("[8]","[\"8\"]"),
                sequence.replace("[8]","[8.5]"),sequence.replace("[8]","[65]"),
                sequence.replace("ANY","STONE"),sequence.replace("ANY","LAVA"),
                sequence.replace("CASTLE","GO"),sequence.replace("CASTLE","COMMAND"),
                sequence.replace("\"action\":","\"action\":\"SCOUT\",\"action\":"),
                sequence.replace("\"args\":","\"command\":\"hello\",\"args\":"),
                sequence.replace("4,1,0","64,1,0"),sequence.replace("4,1,0","4,32,0"),
                sequence.replace("[0,0,0,4","[0,1,0,4"),sequence.replace("4,1,0","4,1"),
                sequence.replace("4,1,0","4,1,64"),sequence.replace("0,1,4","0,1,4,1"),
                "{\"steps\":["+(logs+",").repeat(6)+logs.replace("WOOD","CLEAR")+"]}",sequence+" ".repeat(GoalPlan.MAX_BYTES))){
            try{GoalPlan.parse(bad);throw new AssertionError("unsafe goal accepted");}
            catch(IllegalArgumentException expected){}
        }
        try(var pilot=new Pilot(false)){
            check(pilot.requestGoal("Build a wall and a tower")==null && pilot.hasGoal(),"queued host plan");
            check(pilot.requestGoal("bad\ntext")!=null && pilot.hasGoal(),"invalid replacement");
            pilot.clearGoal();
            check(!pilot.hasGoal() && pilot.takePlan()==null && pilot.goalError().isEmpty(),"clear queued plan");
            pilot.restoreCalls(Pilot.RUN_LIMIT);
            check(pilot.status().contains("Goals available"),"distinguish auto strategy from account usage");
            for(int i=0;i<15;i++){
                check(pilot.requestGoal("build a castle",i%2==0)==null && pilot.hasGoal(),"host goals after full auto budget");
                pilot.clearGoal();
                check(pilot.callsUsed()==Pilot.RUN_LIMIT,"manual goals preserve automatic budget");
            }
        }
        try(var duel=new Pilot(true)){
            duel.restoreCalls(Pilot.DUEL_LIMIT);
            check(duel.requestGoal("flank")==null && duel.hasGoal(),"manual stance after duel strategy");
        }
    }
    private static void cli(Path root)throws Exception{
        if(!"true".equals(System.getenv("ASTRAPLAY_TEST_CLI")))return;
        Path exe=CodexInstallation.executable();
        check(exe!=null,"native Codex CLI not found");
        var args=new ArrayList<>(Pilot.command(exe,root.resolve("schema.json"),root.resolve("answer.json")));
        check(args.containsAll(List.of("--ephemeral","read-only","--output-schema","--ignore-user-config",Pilot.MODEL)),"planner options");
        var web=Pilot.command(exe,root.resolve("schema.json"),root.resolve("answer.json"),true);
        check(web.contains("web_search=\"live\"") && args.contains("web_search=\"disabled\"") &&
                web.containsAll(List.of("read-only","shell_tool","--ephemeral")),"web opt-in");
        check(Pilot.referenceRequest("public bird").equals("{\"host_goal\":\"public bird\"}"),"no gameplay data in the web request");
        args.add(args.indexOf("exec")+1,"--help");
        var pb=new ProcessBuilder(args).directory(root.toFile()).redirectErrorStream(true);
        CodexInstallation.environment(pb);
        pb.environment().put("CODEX_HOME",Files.createDirectories(root.resolve("test-cli")).toString());
        var proc=pb.start();
        proc.getOutputStream().close();
        String help=new String(proc.getInputStream().readAllBytes(),StandardCharsets.UTF_8);
        check(proc.waitFor(30,TimeUnit.SECONDS) && proc.exitValue()==0 && help.contains("--output-schema") &&
              help.contains("--ephemeral"),"CLI exec help");
        System.out.println("Native Codex exec help passed without a model request.");
    }
    public static void main(String[] args)throws Exception{
        Path temp=Files.createTempDirectory("AstraPlay checks ");
        try{
            paths(temp);
            profiles();
            plans();
            goals();
            goalPlans();
            cli(temp);
            System.out.println("Platform checks passed on "+System.getProperty("os.name")+" / "+System.getProperty("os.arch"));
        } finally{
            try(var paths=Files.walk(temp)){
                for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);
            }
        }
    }
}
