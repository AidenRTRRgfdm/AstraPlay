package dev.astraplay;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EndPortalFrameBlock;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.enchantment.Enchantments;

/** Runs against Minecraft using Fabric GameTest in an isolated world. */
public class SmokeTest {
    private static void sharedMiningDrop(GameTestHelper h,BlockPos pos,net.minecraft.world.item.Item expected) {
        var drops=h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new net.minecraft.world.phys.AABB(pos).inflate(.25),e->e.isAlive());
        if(!h.getLevel().getBlockState(pos).isAir() || drops.isEmpty() ||
                drops.stream().anyMatch(e->!e.getItem().is(expected)))h.fail("Wrong shared mining drop, expected "+expected);
        drops.forEach(e->e.discard());
    }

    @GameTest(maxTicks=250,skyAccess=true)
    public void sharedBoostedPick(GameTestHelper h) {
        var world=h.getLevel();
        var camp=pad(h,220).offset(3,0,3);
        var host=huntRunner(world,"ToolHost",Vec3.atBottomCenterOf(camp.north(3)));
        var game=Session.start(96,host,Session.Mode.RUN,false,false,null);
        if(!game.team.add(Crew.Job.SPEEDRUNNER))h.fail("No room for second miner");
        game.supplies.set(SupplyLink.Mode.FULL);
        game.keepOnClose();
        var a=game.first;
        var b=new Worker(game.team.avatars().getFirst());
        b.bag.link=game.supplies;
        var iron=boostedIronPick(world);
        var diamond=new ItemStack(Items.DIAMOND_PICKAXE);
        var fortune=new ItemStack(Items.IRON_PICKAXE);
        var registry=world.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
        fortune.enchant(registry.getOrThrow(Enchantments.FORTUNE),3);
        var inv=a.bag.inv;
        for(int i=0;i<9;i++)inv.setItem(i,i==1?iron:new ItemStack(Items.EMERALD,4));
        inv.setItem(21,diamond);
        for(var w:java.util.List.of(a,b)){
            w.bot.snapTo(Vec3.atBottomCenterOf(w==a?camp.west(2):camp.east(2)),0,0);
            w.bot.connection.resetPosition();w.bot.setOnGround(true);
            w.bag.inv.setSelectedSlot(1);
            if(w.bot.getMainHandItem()!=iron)h.fail("Both miners must start on the same enchanted iron pick");
        }
        var rock=camp.west();
        var portal=camp.east();
        world.setBlockAndUpdate(rock,Blocks.DEEPSLATE.defaultBlockState());
        world.setBlockAndUpdate(portal,Blocks.OBSIDIAN.defaultBlockState());
        Runnable close=()->{a.hands.stop();b.hands.stop();game.close();host.getTextFilter().leave();};
        h.onEachTick(()->{
            if(a.bot.isRemoved())return;
            try {
                if(h.getTick()>230)h.fail("Shared miners stalled on "+a.hands.digging+" and "+b.hands.digging);
                int phase=a.hands.mined;
                if(phase<3) {
                    var tool=phase==0?iron:phase==1?diamond:fortune;
                    if(!a.hands.mine(rock,phase==1) || a.bot.getMainHandItem()!=tool)
                        h.fail("Wrong shared tool for deepslate phase "+phase);
                    if(b.hands.digging!=null && b.bot.getMainHandItem()!=diamond)
                        h.fail("Equipping Fortune from storage displaced the obsidian miner's diamond pick");
                    if(a.hands.mined>phase) {
                        sharedMiningDrop(h,rock,phase==0?Items.DEEPSLATE:phase==1?Items.COBBLED_DEEPSLATE:Items.DIAMOND);
                        if(phase==0)world.setBlockAndUpdate(rock,Blocks.DEEPSLATE.defaultBlockState());
                        if(phase==1) {
                            inv.setItem(32,fortune);
                            world.setBlockAndUpdate(rock,Blocks.DEEPSLATE_DIAMOND_ORE.defaultBlockState());
                        }
                    }
                }
                if(b.hands.mined==0) {
                    if(!b.hands.mine(portal) || b.bot.getMainHandItem()!=diamond)
                        h.fail("Obsidian needs the diamond pick from storage");
                    if(phase==0 && (a.bot.getMainHandItem()!=iron || inv.getItem(1)!=iron))
                        h.fail("Full hotbar swap took the active deepslate miner's Efficiency V iron pick");
                    if(b.hands.mined==1)sharedMiningDrop(h,portal,Items.OBSIDIAN);
                }
                if(a.hands.mined!=3 || b.hands.mined!=1)return;
                b.hands.beforeTick();
                if(b.bot.getMainHandItem()==diamond && h.getTick()<225)return;
                if(b.bot.getMainHandItem()!=iron)h.fail("Still holding plain diamond after the obsidian break");
                if(inv.countItem(Items.EMERALD)!=32 || inv.countItem(Items.IRON_PICKAXE)!=2 ||
                        inv.countItem(Items.DIAMOND_PICKAXE)!=1 || diamond.getDamageValue()!=1 ||
                        a.bag.remaining(Items.DIAMOND_PICKAXE)!=diamond.getMaxDamage()-1 ||
                        b.bag.remaining(Items.DIAMOND_PICKAXE)!=diamond.getMaxDamage()-1)
                    h.fail("Shared swaps lost inventory or pooled the two diamond pick uses");
            }catch(RuntimeException|Error e){close.run();throw e;}
            close.run();
            System.out.println("SHARED BOOST PASS full hotbar, simultaneous Efficiency iron and diamond mining, Silk, cobbled, Fortune and obsidian drops");
            h.succeed();
        });
    }

    @GameTest(maxTicks=60,skyAccess=true)
    public void fortressRoute(GameTestHelper h) {
        // GameTestServer disables structures. Generate a real start in a temporary
        // Nether chunk and index just its metadata without changing world options.
        var nether=h.getLevel().getServer().getLevel(net.minecraft.world.level.Level.NETHER);
        if(nether==null)h.fail("Missing GameTest Nether");
        var chunks=nether.getChunkSource();
        var state=chunks.getGeneratorState();
        var fortress=nether.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.STRUCTURE)
                .getOrThrow(net.minecraft.world.level.levelgen.structure.BuiltinStructures.FORTRESS);
        var spread=(net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement)
                state.getPlacementsForStructure(fortress).getFirst();
        // Fortresses share their placement grid with bastions.
        for(int region=0;region<20;region++) {
            var pos=spread.getPotentialStructureChunk(state.getLevelSeed(),region*spread.spacing(),0);
            var chunk=new net.minecraft.world.level.chunk.ProtoChunk(pos,net.minecraft.world.level.chunk.UpgradeData.EMPTY,
                    nether,nether.palettedContainerFactory(),null);
            chunks.getGenerator().createStructures(nether.registryAccess(),state,nether.structureManager(),chunk,
                    nether.getStructureManager(),nether.dimension());
            var start=chunk.getStartForStructure(fortress.value());
            if(start==null || !start.isValid() || start.getPieces().isEmpty())continue;
            nether.onStructureStartsAvailable(chunk);
            h.runAfterDelay(2,()->{
                var host=huntRunner(h.getLevel(),"RouteHost",Vec3.atBottomCenterOf(pad(h,234).east(3)));
                try(var game=Session.start(97,host,Session.Mode.RUN,false,false,null)) {
                    var route=FortressRoute.forRunner(game.first);
                    var origin=pos.getMiddleBlockPosition(73);
                    if(route.locateGenerated(h.getLevel(),origin)!=null ||
                            !nether.structureManager().shouldGenerateStructures() && route.locate(nether,origin)!=null ||
                            route.lookups()!=0)h.fail("Fortress search ignored dimension or structure settings");
                    var target=route.locateGenerated(nether,origin);
                    if(target==null || !target.atY(0).equals(spread.getLocatePos(pos).atY(0)) ||
                            target.getY()<40 || target.getY()>100 || route.lookups()!=1)
                        h.fail("Native fortress lookup missed "+pos+" or returned unsafe height: "+target);
                    var lanes=new java.util.HashSet<BlockPos>();
                    for(int i=0;i<8;i++) {
                        var from=origin.offset(-125,0,i*3);
                        // No join, so a route query cannot rely on player chunk tickets.
                        var bot=new Avatar(nether,"Guide"+i,Vec3.atBottomCenterOf(from),false);
                        try {
                            var worker=new Worker(bot);
                            worker.join(game.team);
                            var shared=FortressRoute.forRunner(worker);
                            if(shared!=route || !target.equals(shared.locateGenerated(nether,from)) || shared.lookups()!=1)
                                h.fail("Nearby runner repeated the fortress search");
                            var step=shared.waypoint(bot,target);
                            if(step==null || Math.abs(step.getX()-target.getX())>10 || Math.abs(step.getZ()-target.getZ())>10 ||
                                    step.getY()!=from.getY() || !step.equals(shared.waypoint(bot,target)) || !lanes.add(step))
                                h.fail("Unstable or overlapping fortress approach: "+step);
                        }finally{bot.getTextFilter().leave();}
                    }
                    if(route.locateGenerated(nether,origin.east(600))!=null || route.lookups()!=1)
                        h.fail("An unrelated portal reused the target or bypassed the same-tick search budget");
                    System.out.println("FORTRESS PASS native start "+pos+" target "+target+" shared by eight approaches in one lookup");
                }finally{
                    host.getTextFilter().leave();
                    chunk.setAllStarts(java.util.Map.of());
                    nether.onStructureStartsAvailable(chunk);
                }
                h.succeed();
            });
            return;
        }
        h.fail("Nether generator produced no fortress starts in 20 candidate regions");
    }

    @GameTest(maxTicks=300,skyAccess=true)
    public void smeltHandoff(GameTestHelper h) {
        var level=h.getLevel();
        var camp=pad(h,144).offset(3,0,3);
        var host=huntRunner(level,"BatchHost",Vec3.atBottomCenterOf(camp.north(3)));
        var game=Session.start(94,host,Session.Mode.RUN,false,false,null);
        if(!game.team.add(Crew.Job.SPEEDRUNNER))h.fail("Second runner not ready");
        game.supplies.set(SupplyLink.Mode.FULL);
        game.keepOnClose();
        var a=game.runner;
        var b=new Runner(new Worker(game.team.avatars().getFirst()));
        b.bag.link=game.supplies;
        for (var r : java.util.List.of(a,b)) {
            var pos=r==a?camp.west():camp.east();
            r.bot.snapTo(Vec3.atBottomCenterOf(pos),0,0);
            r.bot.connection.resetPosition();r.bot.setOnGround(true);
            var station=pos.south(2);
            level.setBlockAndUpdate(station,Blocks.FURNACE.defaultBlockState());
            r.fire.stations[0]=station;
        }
        a.bag.give(new ItemStack(Items.RAW_IRON,2));
        a.bag.give(new ItemStack(Items.COAL,2));
        a.fire.start(1);
        b.fire.start(1);
        if(!a.fire.busy() || b.fire.busy() || b.bag.count(Items.RAW_IRON)!=1)
            h.fail("Initial shared job not exclusive");
        // Hold the first runner for 50 ticks while the furnace continues cooking.
        h.onEachTick(()->{
            long t=h.getTick();
            if(t<50)return;
            if(t==50){
                b.bot.snapTo(Vec3.atBottomCenterOf(camp.east(23)),0,0);
                if(game.supplies.claimSmelt(b.bot,b.fire))h.fail("Distant worker stole a running batch");
                b.bot.snapTo(Vec3.atBottomCenterOf(camp.east()),0,0);
                b.bot.connection.resetPosition();b.bot.setOnGround(true);
                b.fire.start(1);
                if(!b.fire.busy() || a.fire.busy() || !camp.west().south(2).equals(b.fire.stations[0]))
                    h.fail("Second worker did not take over exclusively");
            }
            if(b.fire.busy())b.fire.advance();
            if(t>50 && a.fire.busy())a.fire.advance();
            if(t==270){
                try(game){
                    int ore=a.bag.count(Items.RAW_IRON),coal=a.bag.count(Items.COAL),finished=a.bag.count(Items.IRON_INGOT);
                    if(ore+finished!=2)h.fail("Lost or duplicated iron");
                    if(finished!=1 || coal!=1)h.fail("Extra batch after takeover");
                    System.out.println("HANDOFF PASS target=1 raw="+ore+" coal="+coal+" finished="+finished);
                }finally{host.getTextFilter().leave();}
                h.succeed();
            }
        });
    }

    @GameTest(maxTicks=200,skyAccess=true)
    public void swimOut(GameTestHelper h){
        var world=h.getLevel();
        var start=h.absolutePos(new BlockPos(3,172,3));
        for(int x=-5;x<=5;x++)for(int z=-5;z<=5;z++){
            int edge=Math.max(Math.abs(x),Math.abs(z));
            for(int y=-1;y<=4;y++)world.setBlock(start.offset(x,y,z),
                    (y==-1 || edge>=4?Blocks.STONE:Blocks.WATER).defaultBlockState(),18);
        }
        var bot=new Avatar(world,"SwimOut",Vec3.atBottomCenterOf(start),false);
        bot.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.WATER_BREATHING,400,9));
        bot.join();
        var worker=new Worker(bot);
        h.onEachTick(()->{
            worker.begin();
            worker.escapeHazard();
            if(bot.isAlive() && bot.onGround() && !bot.isInWater() && bot.getY()>=start.getY()+5){
                System.out.println("SWIM OUT PASS Water Breathing, reached dry bank in "+h.getTick()+" ticks");
                bot.retire();h.succeed();
            }else if(h.getTick()>180){
                var pos=bot.position();bot.retire();h.fail("Did not leave water at "+pos);
            }
        });
    }

    @GameTest(maxTicks=200,skyAccess=true)
    public void airPocket(GameTestHelper h){
        var world=h.getLevel();
        var start=h.absolutePos(new BlockPos(3,186,3));
        for(int x=-4;x<=4;x++)for(int z=-3;z<=3;z++)for(int y=-1;y<=5;y++){
            var block=Math.abs(x)==4 || Math.abs(z)==3 || y==-1 || y>=3?Blocks.STONE:Blocks.WATER;
            if(x>=2 && x<4 && Math.abs(z)<=1 && y>=3 && y<5)block=Blocks.AIR;
            world.setBlock(start.offset(x,y,z),block.defaultBlockState(),18);
        }
        var bot=new Avatar(world,"AirPocket",Vec3.atBottomCenterOf(start),false);
        bot.join();
        var worker=new Worker(bot);
        h.onEachTick(()->{
            if(h.getTick()==4)bot.setAirSupply(100);
            worker.begin();worker.escapeHazard();
            if(h.getTick()>4 && bot.isAlive() && bot.getAirSupply()>=255 && bot.getX()>start.getX()+2){
                System.out.println("AIR POCKET PASS swam out from under a low ceiling");
                bot.retire();h.succeed();
            }else if(!bot.isAlive() || h.getTick()>180){
                bot.retire();h.fail("Missed the air pocket");
            }
        });
    }


    @GameTest(maxTicks=40,skyAccess=true)
    public void selectors(GameTestHelper h) {
        var world=h.getLevel();
        var server=world.getServer();
        var start=Vec3.atBottomCenterOf(pad(h));
        var anchor=new Avatar(world,"Anchor",start,false);
        var near=new Avatar(world,"NearBot",start.add(2,0,0),false);
        var far=new Avatar(world,"FarBot",start.add(4,0,0),false);
        anchor.join();near.join();far.join();
        try {
            // Scope the commands to this test so concurrent GameTests can have their own bots.
            near.addTag("ap_test");
            far.addTag("ap_test");
            var src=server.createCommandSourceStack().withLevel(world).withEntity(anchor).withPosition(start);
            java.util.function.Consumer<String> run=cmd->server.getCommands().performPrefixedCommand(src,cmd);
            run.accept("effect give @a[tag=ap_test,sort=nearest,limit=1] minecraft:speed 60 0 true");
            var speed=net.minecraft.world.effect.MobEffects.SPEED;
            if(!near.hasEffect(speed) || far.hasEffect(speed) || anchor.hasEffect(speed))h.fail("Nearest tagged @a");
            run.accept("give @a[tag=ap_test,distance=..3] minecraft:emerald 1");
            if(near.getInventory().countItem(Items.EMERALD)!=1 || far.getInventory().countItem(Items.EMERALD)!=0)
                h.fail("Distance filter or duplicate player");
            run.accept("give @p[tag=ap_test] minecraft:diamond 1");
            if(near.getInventory().countItem(Items.DIAMOND)!=0 || far.getInventory().countItem(Items.DIAMOND)!=0)
                h.fail("Global @p changed");
            run.accept("tp @a[tag=astraplay,tag=ap_test] @s");
            if(!near.position().equals(start) || !far.position().equals(start))h.fail("Tagged @a teleport");
            far.retire();
            run.accept("execute as @a[tag=ap_test] run give @s minecraft:flint 1");
            if(near.getInventory().countItem(Items.FLINT)!=1 || far.getInventory().countItem(Items.FLINT)!=0)
                h.fail("Stopped bot or duplicate target");
        } finally {
            anchor.retire();near.retire();far.retire();
        }
        h.succeed();
    }

    @GameTest(maxTicks=95,skyAccess=true)
    public void walk(GameTestHelper test) {
        ServerLevel w = test.getLevel();
        BlockPos start = test.absolutePos(new BlockPos(2,2,1));
        for(int x=-1; x<=2; x++) for(int z=-1; z<=5; z++) w.setBlockAndUpdate(start.offset(x,-1,z),Blocks.STONE.defaultBlockState());
        Avatar bot = new Avatar(w,"AstraBot",Vec3.atBottomCenterOf(start),false);
        bot.join();
        test.onEachTick(()->{
            bot.idle();
            if (bot.getZ()<start.getZ()+4) bot.steer(new Vec3(0,0,1),1,true,false);
        });
        test.runAfterDelay(50,()->{
            System.out.println("FINAL walk delta "+bot.position().subtract(Vec3.atBottomCenterOf(start)));
            bot.retire();
            if(bot.getZ()<start.getZ()+3.5 || Math.abs(bot.getY()-start.getY())>0.1) test.fail("Unable to walk");
            test.succeed();
        });
    }

    private static BlockPos pad(GameTestHelper h) {return pad(h,3);}
    private static BlockPos pad(GameTestHelper h,int height) {
        BlockPos p=h.absolutePos(new BlockPos(1,height,1));
        for(int x=-1;x<=6;x++) for(int z=-1;z<=6;z++) h.getLevel().setBlockAndUpdate(p.offset(x,-1,z),Blocks.STONE.defaultBlockState());
        return p;
    }

    // GameTest's mock server player always reports Creative. Use Survival players
    // with packet sinks so this test never adds accounts to the online player list.
    private static ServerPlayer huntRunner(ServerLevel world,String name,Vec3 pos) {
        var profile=new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),name);
        var player=new ServerPlayer(world.getServer(),world,profile,net.minecraft.server.level.ClientInformation.createDefault());
        new net.minecraft.server.network.ServerGamePacketListenerImpl(world.getServer(),
                new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND),
                player,net.minecraft.server.network.CommonListenerCookie.createInitial(profile,false)) {
            @Override public boolean hasClientLoaded(){return true;}
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet,io.netty.channel.ChannelFutureListener listener){}
        };
        player.gameMode.changeGameModeForPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        player.snapTo(pos,0,0);
        player.setOnGround(true);
        return player;
    }

    @GameTest(maxTicks=40,skyAccess=true)
    public void teamManhunt(GameTestHelper h) {
        var world=h.getLevel();
        var start=Vec3.atBottomCenterOf(pad(h,28).offset(3,0,3));
        var host=huntRunner(world,"HuntHost",start);
        var one=huntRunner(world,"RunnerOne",start.add(-1,0,0));
        var two=huntRunner(world,"RunnerTwo",start.add(1,0,0));
        var runners=java.util.List.of(host,one,two);
        try(var game=Session.start(81,host,Session.Mode.MANHUNT,false,false,null)) {
            var hunt=game.hunt;
            hunt.create(6,false,java.util.List.of(one,two));
            var bots=hunt.bots();
            if(bots.size()!=6 || hunt.ready())h.fail("Hunters should wait for a runner");
            var origin=two.position();
            two.snapTo(origin.add(1.97,0,0),0,0);
            if(hunt.ready())h.fail("Released below two blocks");
            two.snapTo(origin.add(2,0,0),0,0);
            if(!hunt.ready())h.fail("Second guest did not start the hunt");
            for(var runner:runners)if(bots.stream().filter(b->hunt.targetOf(b)==runner).count()!=2)
                h.fail("Expected two hunters for "+runner.getPlainTextName());
            for(var runner:runners) {
                var hunter=bots.stream().filter(b->hunt.targetOf(b)==runner).findFirst().orElseThrow();
                if(!hunt.attacks(hunter,runner) || !hunt.knockout(runner,hunter) || runner.getHealth()!=2 ||
                        hunt.running(runner) || hunt.attacks(hunter,runner))h.fail("Invalid runner knockout");
                if(runner==two)break;
                if(!hunt.outcome().isEmpty() || !hunt.ready())h.fail("Hunt ended before the last runner");
                int expected=runner==host?3:6;
                if(bots.stream().filter(b->hunt.targetOf(b)==two).count()!=expected ||
                        bots.stream().anyMatch(b->!hunt.running(hunt.targetOf(b))))
                    h.fail("Hunters did not switch to the remaining runners");
            }
            if(!hunt.outcome().contains("Hunters win"))h.fail("No outcome after all three knockouts");
        } finally {
            for(var runner:runners)runner.getTextFilter().leave();
        }
        h.succeed();
    }

    @GameTest(maxTicks=40,skyAccess=true)
    public void sharedHunterInventory(GameTestHelper h) {
        var world=h.getLevel();
        var start=Vec3.atBottomCenterOf(pad(h,41).offset(3,0,3));
        var host=huntRunner(world,"PackHost",start);
        host.getInventory().setItem(9,new ItemStack(Items.ARROW,17));
        try(var game=Session.start(82,host,Session.Mode.MANHUNT,false,false,null)) {
            var hunt=game.hunt;
            hunt.create(3,false,java.util.List.of());
            var captain=game.a;
            var second=hunt.bots().get(1);
            var third=hunt.bots().get(2);
            captain.getInventory().setItem(0,new ItemStack(Items.BOW));
            captain.getInventory().setItem(9,new ItemStack(Items.ARROW));
            second.getInventory().setItem(10,new ItemStack(Items.ARROW,2));
            second.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.IRON_HELMET));
            third.setItemSlot(EquipmentSlot.OFFHAND,new ItemStack(Items.SHIELD));
            third.getInventory().setItem(11,new ItemStack(Items.OAK_PLANKS,2));
            game.supplies.set(SupplyLink.Mode.FULL);
            game.armor(Gear.Mode.MANUAL,third);
            var bag=game.first.bag;
            if(bag.count(Items.ARROW)!=3 || bag.count(Items.OAK_PLANKS)!=2 || !bag.equip(Items.BOW))
                h.fail("Merged pack double counted or included the host");
            var ammo=second.getProjectile(second.getInventory().getItem(0));
            if(!ammo.is(Items.ARROW))h.fail("Helper could not use shared arrows");
            ammo.shrink(1);
            if(bag.count(Items.ARROW)!=2 || !bag.craft(1,Items.OAK_PLANKS,Items.OAK_PLANKS) ||
                    bag.craft(1,Items.OAK_PLANKS,Items.OAK_PLANKS) || bag.count(Items.STICK)!=4)
                h.fail("Shared ammunition or recipe spent more than once");

            // Advance just the hunt clock while the runners stand still.
            captain.kill(world);
            hunt.ready();
            if(game.a==captain || hunt.bots().size()!=2 || !captain.getInventory().isEmpty() ||
                    game.first.bag.count(Items.ARROW)!=2)h.fail("Captain death lost or duplicated the pack");
            for(int tick=1;tick<100;tick++)hunt.ready();
            if(hunt.bots().size()!=2)h.fail("Hunter respawned before the camp timer");
            hunt.ready();
            if(hunt.started || hunt.bots().size()!=3 || hunt.bots().stream().noneMatch(b->
                    b!=captain && b.getUUID().equals(captain.getUUID())))h.fail("Hunter did not return to camp");
            for(var bot:hunt.bots()) {
                if(bot.getInventory().countItem(Items.ARROW)!=2 || bot.getInventory().countItem(Items.STICK)!=4 ||
                        !bot.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET) ||
                        !bot.getOffhandItem().is(Items.SHIELD) || hunt.gear(bot).mode!=Gear.Mode.MANUAL)
                    h.fail("Respawn did not preserve the shared pack and gear settings");
            }
            game.supplies.set(SupplyLink.Mode.OFF);
            for(var bot:hunt.bots())if(bot!=game.a && !bot.getInventory().isEmpty())
                h.fail("Unlink duplicated a helper inventory");
            var keep=game.a.getInventory();
            if(keep.countItem(Items.ARROW)!=2 || keep.countItem(Items.STICK)!=4 || keep.countItem(Items.BOW)!=1 ||
                    !game.a.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET) ||
                    !game.a.getOffhandItem().is(Items.SHIELD) || host.getInventory().countItem(Items.ARROW)!=17)
                h.fail("Unlink lost gear or changed the runner's arrows");
            keep.clearContent();
        } finally {
            host.getTextFilter().leave();
        }
        h.succeed();
    }

    private static void mineStone(GameTestHelper h,ServerPlayer miner,BlockPos pos) {
        var world=h.getLevel();
        world.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());
        if(!miner.gameMode.destroyBlock(pos) || !world.getBlockState(pos).isAir())
            h.fail("Could not mine stone with "+miner.getPlainTextName());
    }

    @GameTest(maxTicks=40,skyAccess=true)
    public void sharedPickaxeWear(GameTestHelper h) {
        var pos=pad(h,54).offset(3,0,3);
        var first=new Avatar(h.getLevel(),"PickOne",Vec3.atBottomCenterOf(pos.west()),false);
        var second=new Avatar(h.getLevel(),"PickTwo",Vec3.atBottomCenterOf(pos.east()),false);
        first.join();second.join();
        try {
            var pack=new FullInventory();
            var a=new Bag(first);
            var b=new Bag(second);
            var pick=Items.STONE_PICKAXE;
            var tool=new ItemStack(pick);
            int uses=tool.getMaxDamage();
            a.inv.setItem(0,tool);
            b.inv.setItem(9,new ItemStack(Items.EMERALD,7));
            if(!pack.merge(java.util.List.of(first,second)))h.fail("Could not share pickaxe");
            a.inv.setSelectedSlot(0);b.inv.setSelectedSlot(0);
            mineStone(h,first,pos);
            mineStone(h,first,pos);
            mineStone(h,second,pos);
            if(a.remaining(pick)!=uses-2 || b.remaining(pick)!=uses-1 ||
                    a.inv.countItem(pick)!=1 || a.inv.getItem(0).getDamageValue()!=2)
                h.fail("Two miners pooled their pickaxe wear or duplicated the tool");

            // Move that pick aside and put an already worn one into its old slot.
            a.inv.setItem(10,a.inv.removeItemNoUpdate(0));
            var worn=new ItemStack(Items.IRON_PICKAXE);
            worn.setDamageValue(worn.getMaxDamage()-2);
            a.inv.setItem(0,worn);
            mineStone(h,first,pos);
            mineStone(h,first,pos);
            if(a.has(Items.IRON_PICKAXE) || a.remaining(Items.IRON_PICKAXE)!=0 ||
                    !b.has(Items.IRON_PICKAXE) || b.remaining(Items.IRON_PICKAXE)!=2 ||
                    !second.getMainHandItem().is(Items.IRON_PICKAXE))
                h.fail("One miner broke the other miner's pickaxe");
            mineStone(h,second,pos);
            if(b.remaining(Items.IRON_PICKAXE)!=1)h.fail("Second miner lost a use");
            mineStone(h,second,pos);
            if(a.inv.countItem(Items.IRON_PICKAXE)!=0 || b.inv.countItem(Items.IRON_PICKAXE)!=0 ||
                    a.remaining(pick)!=uses-2 || b.remaining(pick)!=uses-1)
                h.fail("Broken pickaxe survived or moving a tool reset its wear");
            b.inv.removeItem(9,2);
            if(a.inv.countItem(Items.EMERALD)!=5)h.fail("Resources stopped being shared");
            pack.unlink(first);
            if(!b.inv.isEmpty() || a.inv.countItem(pick)!=1 || a.inv.getItem(10).getDamageValue()!=2 ||
                    a.inv.countItem(Items.EMERALD)!=5)h.fail("Unlink copied or repaired the pickaxe");
        } finally {
            first.getInventory().clearContent();
            second.getInventory().clearContent();
            first.retire();second.retire();
        }
        h.succeed();
    }

    @GameTest(maxTicks=40,skyAccess=true)
    public void flintTools(GameTestHelper h) {
        var world=h.getLevel();
        var pos=pad(h,67).offset(3,0,3);
        var bot=new Avatar(world,"FlintMiner",Vec3.atBottomCenterOf(pos.west()),false);
        bot.join();
        try {
            var bag=new Bag(bot);
            var registry=world.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
            var silk=registry.getOrThrow(Enchantments.SILK_TOUCH);
            var fortune=registry.getOrThrow(Enchantments.FORTUNE);
            var gravel=Blocks.GRAVEL.defaultBlockState();
            var silkShovel=new ItemStack(Items.DIAMOND_SHOVEL);
            silkShovel.enchant(silk,1);
            bag.inv.setItem(0,silkShovel);bag.inv.setSelectedSlot(0);
            bag.tool(gravel);
            if(!bot.getMainHandItem().isEmpty())h.fail("Should dig by hand when only Silk Touch is available");
            bag.inv.setItem(1,new ItemStack(Items.IRON_SHOVEL));bag.inv.setSelectedSlot(0);
            bag.tool(gravel);
            if(!bot.getMainHandItem().is(Items.IRON_SHOVEL))h.fail("Plain shovel should beat Silk Touch for flint");

            // Fortune III guarantees flint, even on this slower shovel.
            var lucky=new ItemStack(Items.STONE_SHOVEL);
            lucky.enchant(fortune,3);
            bag.inv.setItem(2,lucky);bag.inv.setSelectedSlot(0);
            world.setBlockAndUpdate(pos,gravel);
            bag.tool(gravel);
            if(!bot.getMainHandItem().is(Items.STONE_SHOVEL))h.fail("Skipped Fortune III for gravel");
            if(bot.gameMode.getGameModeForPlayer()!=net.minecraft.world.level.GameType.SURVIVAL ||
                    !bot.gameMode.destroyBlock(pos) || !world.getBlockState(pos).isAir())h.fail("Gravel break failed");
            var drops=world.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(pos).inflate(1),e->e.isAlive());
            if(drops.size()!=1 || !drops.getFirst().getItem().is(Items.FLINT) || drops.getFirst().getItem().getCount()!=1)
                h.fail("Expected one real flint drop from gravel");
            drops.getFirst().discard();

            var silkPick=new ItemStack(Items.DIAMOND_PICKAXE);
            var luckyPick=new ItemStack(Items.IRON_PICKAXE);
            silkPick.enchant(silk,1);
            luckyPick.enchant(fortune,3);
            bag.inv.setItem(3,silkPick);bag.inv.setItem(4,luckyPick);bag.inv.setSelectedSlot(3);
            var ore=Blocks.DIAMOND_ORE.defaultBlockState();
            bag.tool(ore);
            if(!bot.getMainHandItem().is(Items.IRON_PICKAXE) || !bot.hasCorrectToolForDrops(ore))
                h.fail("Did not choose a suitable Fortune pick for diamond ore");
            System.out.println("FLINT PASS Hand, plain shovel, Fortune III flint drop and Fortune diamond mining tool");
        } finally {
            bot.getInventory().clearContent();bot.retire();
        }
        h.succeed();
    }

    @GameTest(maxTicks=40,skyAccess=true)
    public void miningAboveLava(GameTestHelper h) {
        var world=h.getLevel();
        var pos=pad(h,80).offset(3,0,3);
        var bot=new Avatar(world,"LavaMiner",Vec3.atBottomCenterOf(pos.west(2)),false);
        bot.join();bot.setOnGround(true);
        var bag=new Bag(bot);
        var hands=new Hands(bot,bag);
        try {
            bag.inv.setItem(0,new ItemStack(Items.DIAMOND_PICKAXE));bag.inv.setSelectedSlot(0);
            world.setBlockAndUpdate(pos,Blocks.OBSIDIAN.defaultBlockState());
            world.setBlockAndUpdate(pos.below(),Blocks.LAVA.defaultBlockState());
            if(!hands.unsafe(pos) || hands.mine(pos) || hands.digging!=null || !world.getBlockState(pos).is(Blocks.OBSIDIAN))
                h.fail("Started mining obsidian directly over lava");

            var scan=new Survey(bot);
            for(int i=0;i<40 && !scan.done;i++)
                if(scan.seek(Survey.Find.OBSIDIAN,4,1)!=null)h.fail("Selected obsidian over lava");
            if(!scan.done)h.fail("Survey did not finish");
            world.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());
            if(!hands.mine(pos) || hands.digging==null)h.fail("Safe start");
            world.setBlockAndUpdate(pos.below(),Blocks.LAVA.defaultBlockState());
            if(hands.mine(pos) || hands.digging!=null)h.fail("Kept digging after lava appeared");

            world.setBlockAndUpdate(pos,Blocks.DIAMOND_ORE.defaultBlockState());
            world.setBlockAndUpdate(pos.below(),Blocks.AIR.defaultBlockState());
            world.setBlockAndUpdate(pos.below(2),Blocks.LAVA.defaultBlockState());
            if(!hands.unsafe(pos) || hands.mine(pos) || hands.digging!=null || !world.getBlockState(pos).is(Blocks.DIAMOND_ORE))
                h.fail("Started mining ore whose drops would fall through air into lava");

            // A solid floor catches the drop even with lava farther down.
            world.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());
            world.setBlockAndUpdate(pos,Blocks.OBSIDIAN.defaultBlockState());
            if(hands.unsafe(pos))h.fail("Solid floor did not make obsidian safe");
            for(int step=0;step<250 && hands.mined==0;step++)
                if(!hands.mine(pos))h.fail("Could not mine safe obsidian");
            var drops=world.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(pos).inflate(1),e->e.isAlive() && e.getItem().is(Items.OBSIDIAN));
            if(hands.mined!=1 || !world.getBlockState(pos).isAir() || drops.size()!=1 || drops.getFirst().getItem().getCount()!=1)
                h.fail("Expected one obsidian drop on the safe floor");
            if(CastPortal.clearForLava(world,pos))h.fail("Would pour lava onto loose obsidian");
            drops.getFirst().discard();
            if(!CastPortal.clearForLava(world,pos))h.fail("Empty pour site stayed blocked");
            System.out.println("LAVA PASS Avoided exposed and recessed lava, mined obsidian above solid stone");
        } finally {
            hands.stop();
            world.setBlockAndUpdate(pos.below(2),Blocks.AIR.defaultBlockState());
            world.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());
            bot.getInventory().clearContent();bot.retire();
        }
        h.succeed();
    }

    @GameTest(maxTicks=190,skyAccess=true)
    public void fenceDetour(GameTestHelper h) {
        var world=h.getLevel();
        var start=pad(h,93).offset(0,0,2);
        var goal=start.east(5);
        // The enemy's eyes are visible over a fence, but its feet hover
        // above a hole. A safe route goes south and then back around.
        for(int z=-3;z<=1;z++)
            world.setBlockAndUpdate(start.offset(1,0,z),Blocks.NETHER_BRICK_FENCE.defaultBlockState());
        world.setBlockAndUpdate(goal.below(),Blocks.AIR.defaultBlockState());
        var bot=new Avatar(world,"FenceWalker",Vec3.atBottomCenterOf(start),false);
        bot.join();
        var worker=new Worker(bot);
        var aim=Vec3.atBottomCenterOf(goal).add(0,1.62,0);
        boolean[] detoured={false};
        h.onEachTick(()->{
            if(bot.isRemoved())return;
            worker.begin();
            if(bot.getZ()>start.getZ()+1.85)detoured[0]=true;
            if(bot.position().distanceToSqr(Vec3.atBottomCenterOf(goal))<=1.9*1.9 && bot.onGround()
                    && Terrain.stand(world,bot.blockPosition()) && Terrain.clear(bot,aim)) {
                bot.retire();
                if(!detoured[0] || !world.getBlockState(start.east()).is(Blocks.NETHER_BRICK_FENCE))
                    h.fail("Did not walk around the fence");
                System.out.println("FENCE PASS Walked around a visible barrier to a safe attack position");
                h.succeed();return;
            }
            worker.nav.approach(goal,1.9,aim,worker.hands);
        });
    }

    @GameTest(maxTicks=200,skyAccess=true)
    public void doorTravel(GameTestHelper h) {
        var world=h.getLevel();
        var start=pad(h,106).south(3);
        var oak=start.east(2);
        var iron=start.east(6);
        var button=iron.south().above().west();
        var goal=start.east(9);
        // A sealed one-wide corridor with a head-height recess for the button.
        for(int x=-1;x<=10;x++)for(int y=-1;y<=2;y++)for(int z=-1;z<=1;z++)
            if(x==-1 || x==10 || y==-1 || y==2 || z!=0)
                world.setBlockAndUpdate(start.offset(x,y,z),Blocks.STONE.defaultBlockState());
        for(var door:java.util.List.of(oak,iron)) {
            var state=(door.equals(oak)?Blocks.OAK_DOOR:Blocks.IRON_DOOR).defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.EAST);
            world.setBlock(door,state,18);
            world.setBlock(door.above(),state.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF,DoubleBlockHalf.UPPER),18);
        }
        world.setBlockAndUpdate(button.west(),Blocks.AIR.defaultBlockState());
        world.setBlockAndUpdate(button,Blocks.STONE_BUTTON.defaultBlockState()
                .setValue(BlockStateProperties.ATTACH_FACE,AttachFace.WALL)
                .setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.WEST));
        var bot=new Avatar(world,"DoorWalker",Vec3.atBottomCenterOf(start),false);
        bot.join();
        var worker=new Worker(bot);
        boolean[] opened={false,false};
        h.onEachTick(()->{
            if(bot.isRemoved())return;
            worker.begin();
            worker.travel(goal,.45,false);
            var wood=world.getBlockState(oak);
            var metal=world.getBlockState(iron);
            var press=world.getBlockState(button);
            if(!wood.is(Blocks.OAK_DOOR) || !metal.is(Blocks.IRON_DOOR) || !press.is(Blocks.STONE_BUTTON)) {
                bot.retire();h.fail("Door or button removed");return;
            }
            opened[0]|=wood.getValue(BlockStateProperties.OPEN);
            opened[1]|=press.getValue(BlockStateProperties.POWERED) && metal.getValue(BlockStateProperties.POWERED)
                    && metal.getValue(BlockStateProperties.OPEN);
            boolean arrived=bot.blockPosition().equals(goal) && bot.onGround();
            if(arrived || h.getTick()>=185) {
                var status="doorTravel at "+bot.blockPosition().subtract(start)+" oak="+opened[0]+" button+iron="+opened[1];
                bot.retire();
                if(!arrived || !opened[0] || !opened[1]) {h.fail(status);return;}
                System.out.println("DOOR PASS "+status);
                h.succeed();
            }
        });
    }

    @GameTest(maxTicks=250,skyAccess=true)
    public void path(GameTestHelper h) {
        ServerLevel w=h.getLevel();
        BlockPos start=pad(h);
        for (int z=-1;z<=3;z++) for(int dy=0;dy<3;dy++) w.setBlockAndUpdate(start.offset(2,dy,z),Blocks.STONE.defaultBlockState());
        for (int z=-1;z<=6;z++) w.setBlockAndUpdate(start.offset(4,0,z),Blocks.STONE.defaultBlockState());
        Avatar a=new Avatar(w,"Walker",Vec3.atBottomCenterOf(start),false);
        a.join();
        Navigator n=new Navigator(a);
        BlockPos dest=start.offset(5,0,0);
        h.onEachTick(()->{
            if(a.isRemoved())return;
            a.idle();n.go(dest,0.35);

            if(a.position().distanceTo(Vec3.atBottomCenterOf(dest))<0.62 && a.onGround()) {
                System.out.println("PATH OK "+a.tickCount);
                a.retire(); h.succeed();
            }
        });
    }
    @GameTest(maxTicks=450, skyAccess=true)
    public void gear(GameTestHelper h){
        var p=pad(h); var a=new Avatar(h.getLevel(),"Armorer",Vec3.atBottomCenterOf(p.offset(2,0,2)),false);
        a.join();
        var r=new Runner(new Worker(a));
        r.w.gear.mode=Gear.Mode.FULL;
        for(var i:java.util.List.of(Items.IRON_PICKAXE,Items.STONE_SWORD,Items.BUCKET,Items.FLINT_AND_STEEL,Items.CRAFTING_TABLE))
            r.bag.give(new ItemStack(i));
        r.bag.give(new ItemStack(Items.IRON_INGOT,25));
        r.bag.give(new ItemStack(Items.OAK_PLANKS,6));
        boolean[] done={false};
        h.onEachTick(()->{
            if(a.isRemoved())return;
            if(!done[0])r.tick();
            else r.w.begin();

            if(!done[0] && a.getArmorValue()==15 && a.getOffhandItem().is(Items.SHIELD)) {
                if(r.bag.has(Items.IRON_INGOT) || r.bag.has(Items.OAK_PLANKS) || !a.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE))h.fail("Incorrect crafting inputs");
                done[0]=true;
                for(int j=0;j<36;j++)if(a.getInventory().getItem(j).isEmpty())a.getInventory().setItem(j,new ItemStack(Items.DIRT,64));
                a.getInventory().setItem(34,new ItemStack(Items.DIAMOND_HELMET));
                a.getInventory().setItem(35,new ItemStack(Items.LEATHER_BOOTS));
                r.w.gear.mode=Gear.Mode.MANUAL;
                r.w.gear.equip();
                if(!a.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET))h.fail("Manual changed head");
                r.w.gear.mode=Gear.Mode.AUTO;
            }
            if(done[0] && a.getItemBySlot(EquipmentSlot.HEAD).is(Items.DIAMOND_HELMET)) {
                if(!a.getInventory().getItem(34).is(Items.IRON_HELMET) || r.bag.count(Items.IRON_HELMET)!=1 ||
                !a.getItemBySlot(EquipmentSlot.FEET).is(Items.IRON_BOOTS) || !a.getInventory().getItem(35).is(Items.LEATHER_BOOTS))
                    h.fail("Item missing or downgraded");
                System.out.println("ARMOR PASS four recipes and shield, full pack swap, manual and upgrade. ticks="+a.tickCount);
                a.getInventory().clearContent();a.retire();h.succeed();
            }
        });
    }

    @GameTest(maxTicks=100,skyAccess=true)
    public void sharedBench(GameTestHelper h) {
        // Keep the team's workbench search above the gear and furnace fixtures.
        var level=h.getLevel();
        var camp=pad(h,15).offset(3,0,3);
        var host=new Avatar(level,"BenchHost",Vec3.atBottomCenterOf(camp.north(3)),false);
        host.join();
        var game=Session.start(7,host,Session.Mode.RUN,false,false,null);
        game.team.resize(4,Crew.Job.SPEEDRUNNER);
        var actors=game.actors();
        BlockPos[] spots={camp,camp.west(2),camp.east(2),camp.north(2),camp.south(2)};
        for(int i=0;i<actors.size();i++){
            var bot=actors.get(i);
            bot.snapTo(Vec3.atBottomCenterOf(spots[i]),0,0);
            bot.connection.resetPosition();
            // Each runner has enough to independently build a table and a pick.
            var inv=bot.getInventory();
            inv.setItem(0,new ItemStack(Items.OAK_PLANKS,40));
            inv.setItem(1,new ItemStack(Items.STICK,4));
            inv.setItem(2,new ItemStack(Items.COBBLESTONE,5));
        }
        h.onEachTick(()->{
            if(host.isRemoved())return;
            boolean live=game.tick();
            long picks=actors.stream().filter(a->a.getInventory().countItem(Items.STONE_PICKAXE)==1).count();
            if(live && actors.size()==5 && picks<5 && h.getTick()<80)return;
            int tables=0;
            for(var pos:BlockPos.betweenClosed(camp.offset(-4,-1,-4),camp.offset(4,2,4))){
                if(!level.getBlockState(pos).is(Blocks.CRAFTING_TABLE))continue;
                tables++;
                level.setBlockAndUpdate(pos.immutable(),Blocks.AIR.defaultBlockState());
            }
            int spare=actors.stream().mapToInt(a->a.getInventory().countItem(Items.CRAFTING_TABLE)).sum();
            int planks=actors.stream().mapToInt(a->a.getInventory().countItem(Items.OAK_PLANKS)).sum();
            actors.forEach(a->a.getInventory().clearContent());
            game.close();host.retire();
            String result="picks="+picks+" tables="+tables+" spare="+spare+" planks="+planks;
            if(!live || picks!=5 || tables!=1 || spare!=0 || planks!=5*40-4)h.fail("Shared workbench "+result);
            System.out.println("TEAMWORK PASS "+result);
            h.succeed();
        });
    }

    @GameTest(maxTicks=80,skyAccess=true)
    public void packCleanup(GameTestHelper h) {
        var world=h.getLevel();
        var camp=pad(h,132).offset(3,0,3);
        var host=huntRunner(world,"PackHost",Vec3.atBottomCenterOf(camp.north(3)));
        var game=Session.start(84,host,Session.Mode.RUN,false,false,null);
        if(!game.team.add(Crew.Job.SPEEDRUNNER))h.fail("No room for second miner");
        game.supplies.set(SupplyLink.Mode.FULL);
        game.keepOnClose();
        var a=game.first.bag;
        var b=new Bag(game.team.avatars().getFirst());
        b.link=game.supplies;
        for(int i=0;i<36;i++){
            a.inv.setItem(i,new ItemStack(i>=25?Items.STONE:Items.EMERALD,64));
            host.getInventory().setItem(i,new ItemStack(Items.STONE,64));
        }
        var special=new ItemStack(Items.ROTTEN_FLESH);
        special.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("Keep"));
        a.inv.setItem(24,special);
        game.a.setItemSlot(EquipmentSlot.OFFHAND,new ItemStack(Items.SHIELD));
        var playerPack=new Bag(host);
        playerPack.link=game.supplies;

        // No incoming item or inventory command. One shared drop in the first tick.
        a.space.checkNearby();b.space.checkNearby();playerPack.space.checkNearby();
        if(a.inv.countItem(Items.STONE)!=640 || b.inv.countItem(Items.STONE)!=640)
            h.fail("Expected exactly one drop for a shared pack");
        h.onEachTick(()->{
            if(game.a.isRemoved())return;
            a.space.checkNearby();b.space.checkNearby();playerPack.space.checkNearby();
        });
        h.runAfterDelay(54,()->{
            try(game){
                var drops=world.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                        game.a.getBoundingBox().inflate(9),e->e.isAlive() && PackSpace.left(e));
                int removed=drops.stream().filter(e->e.getItem().is(Items.STONE)).mapToInt(e->e.getItem().getCount()).sum();
                if(removed!=128 || a.inv.countItem(Items.STONE)!=576 || b.inv.countItem(Items.STONE)!=576 ||
                        a.inv.getNonEquipmentItems().stream().filter(ItemStack::isEmpty).count()!=2 ||
                        a.inv.countItem(Items.EMERALD)!=24*64 || a.inv.getItem(24)!=special ||
                        !b.bot.getOffhandItem().is(Items.SHIELD) || playerPack.inv.countItem(Items.STONE)!=36*64)
                    h.fail("Dropped too much, picked up clutter or touched protected inventory");
                drops.forEach(e->e.discard());
                System.out.println("PACK CLEANUP PASS two free slots, two physical stacks, protected host and equipment");
            }finally{host.getTextFilter().leave();}
            h.succeed();
        });
    }

    @GameTest(maxTicks=40,skyAccess=true)
    public void fullPackObsidian(GameTestHelper h) {
        var world=h.getLevel();
        var camp=pad(h,171).offset(3,0,3);
        var host=huntRunner(world,"PortalHost",Vec3.atBottomCenterOf(camp.north(3)));
        try(var game=Session.start(85,host,Session.Mode.RUN,false,false,null)){
            if(!game.team.add(Crew.Job.SPEEDRUNNER))h.fail("No room for second miner");
            game.supplies.set(SupplyLink.Mode.FULL);
            game.keepOnClose();
            var a=game.first.bag;
            var b=new Bag(game.team.avatars().getFirst());
            b.link=game.supplies;
            var inv=a.inv;
            for(int i=0;i<36;i++)inv.setItem(i,new ItemStack(i<26?Items.DIAMOND:Items.OAK_LOG,64));
            inv.setItem(0,new ItemStack(Items.DIAMOND_PICKAXE));
            inv.setItem(35,new ItemStack(Items.BIRCH_LEAVES));
            inv.setItem(34,new ItemStack(Items.COARSE_DIRT,64));
            inv.setItem(33,new ItemStack(Items.COBBLESTONE,64));
            inv.setItem(32,new ItemStack(Items.COPPER_ORE,64));
            var custom=new ItemStack(Items.OAK_LEAVES);
            custom.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("Keepsake"));
            inv.setItem(31,custom);
            a.space.checkNearby();
            if(inv.getFreeSlot()!=35 || inv.countItem(Items.COARSE_DIRT)!=64)h.fail("Did not drop plain leaves first");

            // One miner refills the slot while another reaches loose obsidian
            // on the same tick. The portal block must beat unrelated dirt.
            inv.setItem(35,new ItemStack(Items.IRON_INGOT,64));
            var at=b.bot.position();
            var dirt=new net.minecraft.world.entity.item.ItemEntity(world,at.x,at.y,at.z,new ItemStack(Items.DIRT));
            var obsidian=new net.minecraft.world.entity.item.ItemEntity(world,at.x,at.y,at.z,new ItemStack(Items.OBSIDIAN,3));
            dirt.setPickUpDelay(0);obsidian.setPickUpDelay(0);
            world.addFreshEntity(dirt);world.addFreshEntity(obsidian);
            b.space.checkNearby();
            var discarded=world.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    game.a.getBoundingBox().inflate(10),e->e.isAlive() && PackSpace.left(e));
            if(discarded.size()!=2 || discarded.stream().noneMatch(e->e.getItem().is(Items.BIRCH_LEAVES)) ||
                    discarded.stream().noneMatch(e->e.getItem().is(Items.COARSE_DIRT) && e.getItem().getCount()==64) ||
                    obsidian.isAlive() || !dirt.isAlive() || inv.countItem(Items.OBSIDIAN)!=3 ||
                    inv.countItem(Items.COBBLESTONE)!=64 || inv.countItem(Items.DIAMOND)!=25*64 ||
                    inv.countItem(Items.COPPER_ORE)!=64 || inv.countItem(Items.OAK_LOG)!=5*64 ||
                    inv.getItem(31)!=custom || !inv.getItem(0).is(Items.DIAMOND_PICKAXE))
                h.fail("Could not make room for obsidian or changed protected items");
            discarded.forEach(e->e.discard());
            // With no ordinary clutter left, a shared pack may replace
            // duplicate wood with progress items while keeping a reserve.
            var loot=java.util.List.of(Items.BLAZE_ROD,Items.ENDER_PEARL,Items.BLAZE_POWDER,Items.ENDER_EYE);
            for(var item:loot){
                var loose=new net.minecraft.world.entity.item.ItemEntity(world,at.x,at.y,at.z,new ItemStack(item,2));
                loose.setPickUpDelay(0);world.addFreshEntity(loose);
            }
            var next=new Bag(b.bot);
            next.link=game.supplies;
            next.space.checkNearby();
            var logs=world.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    game.a.getBoundingBox().inflate(10),e->e.isAlive() && PackSpace.left(e));
            if(loot.stream().anyMatch(item->inv.countItem(item)!=2) || inv.countItem(Items.OBSIDIAN)!=3 ||
                    inv.countItem(Items.OAK_LOG)!=64 || inv.countItem(Items.COBBLESTONE)!=64 ||
                    inv.countItem(Items.DIAMOND)!=25*64 || inv.countItem(Items.COPPER_ORE)!=64 ||
                    inv.getItem(31)!=custom || !dirt.isAlive() ||
                    logs.stream().filter(e->e.getItem().is(Items.OAK_LOG)).mapToInt(e->e.getItem().getCount()).sum()!=256)
                h.fail("Priority drops did not replace duplicate logs or the reserve was lost");
            logs.forEach(e->e.discard());dirt.discard();
            System.out.println("OBSIDIAN PICKUP PASS obsidian, blaze rods, powder, pearls and eyes replaced debris and extra logs");
        }finally{host.getTextFilter().leave();}
        h.succeed();
    }

    @GameTest(maxTicks=1800,skyAccess=true)
    public void teamWoodenWall(GameTestHelper h) {
        var world=h.getLevel();
        var camp=h.absolutePos(new BlockPos(4,3,4)).atY(world.getMaxY()-104);
        var floor=BlockPos.betweenClosed(camp.offset(-14,-1,-14),camp.offset(14,-1,14));
        for(var p:floor)world.setBlock(p.immutable(),Blocks.STONE.defaultBlockState(),18);
        var trees=new java.util.ArrayList<BlockPos>();
        for(int dx:new int[]{-6,6})for(int dz:new int[]{0,6})for(int y=0;y<3;y++) {
            var log=camp.offset(dx,y,dz);
            trees.add(log);
            world.setBlock(log,Blocks.OAK_LOG.defaultBlockState(),18);
        }
        var host=huntRunner(world,"WallHost",Vec3.atBottomCenterOf(camp));
        var game=Session.start(90,host,Session.Mode.FOLLOW,false,false,null);
        game.keepOnClose();
        var area=new net.minecraft.world.phys.AABB(camp).inflate(14,4,14);
        java.util.function.Supplier<java.util.List<net.minecraft.world.entity.item.ItemEntity>> drops=()->
                world.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,area,e->
                        e.isAlive() && (e.getItem().is(Items.OAK_LOG) || e.getItem().is(Items.OAK_PLANKS)));
        Runnable close=()->{
            game.close();host.getTextFilter().leave();
            drops.get().forEach(e->e.discard());
            for(var p:trees)world.setBlock(p,Blocks.AIR.defaultBlockState(),18);
            for(var p:floor)world.setBlock(p.immutable(),Blocks.AIR.defaultBlockState(),18);
        };
        try {
            for(int i=0;i<2;i++)if(!game.team.add(Crew.Job.AUTO))h.fail("Missing wall helper");
            game.supplies.set(SupplyLink.Mode.FULL);
            if(game.actors().stream().anyMatch(bot->!bot.getInventory().isEmpty()))
                h.fail("Builders must start with empty packs");
            if(!game.prompt("build a small wooden wall") || game.project==null ||
                    game.project.plan.kind!=Blueprint.Kind.WALL || game.project.plan.material!=Blueprint.Material.WOOD ||
                    game.project.plan.blocks.size()!=13)h.fail("Missing five-wide wooden wall");
        }catch(RuntimeException|Error e){close.run();throw e;}
        var project=game.project;
        var expected=project.plan.blocks.stream().map(project.origin::offset).toList();
        var inv=game.first.bag.inv;
        Runnable cleanup=()->{
            for(var p:expected)if(world.getBlockState(p).is(Blocks.OAK_PLANKS))
                world.setBlock(p,Blocks.AIR.defaultBlockState(),18);
            close.run();
        };
        Runnable debug=()->System.out.println("WOOD WALL "+h.getTick()+" "+project.debug()+
                " lead="+game.a.blockPosition()+" "+game.first.action+" team="+game.team.lines()+
                " logs="+inv.countItem(Items.OAK_LOG)+" planks="+inv.countItem(Items.OAK_PLANKS));
        h.onEachTick(()->{
            if(game.a.isRemoved())return;
            try {
                if(h.getTick()%300==0)debug.run();
                if(!game.tick() || h.getTick()>=1790)h.fail("Wood harvest or wall building stalled");
                if(game.project!=null)return;
                for(var p:expected)if(!world.getBlockState(p).is(Blocks.OAK_PLANKS))
                    h.fail("Missing crafted plank at "+p.subtract(project.origin));
                long harvested=trees.stream().filter(p->world.getBlockState(p).isAir()).count();
                int wood=expected.size()+inv.countItem(Items.OAK_PLANKS)+4*inv.countItem(Items.OAK_LOG);
                for(var e:drops.get())wood+=e.getItem().getCount()*(e.getItem().is(Items.OAK_LOG)?4:1);
                if(harvested<4 || wood>harvested*4)
                    h.fail("Produced "+wood+" planks worth of wood from "+harvested+" logs");
                System.out.println("WOOD WALL PASS "+harvested+" logs harvested and "+expected.size()+
                        " planks placed from empty packs in "+h.getTick()+" ticks");
            }catch(RuntimeException|Error e){debug.run();cleanup.run();throw e;}
            cleanup.run();
            h.succeed();
        });
    }

    @GameTest(maxTicks=2600,skyAccess=true)
    public void teamCastle(GameTestHelper h) { castle(h,false); }

    @GameTest(maxTicks=3800,skyAccess=true)
    public void teamHugeCastle(GameTestHelper h) { castle(h,true); }

    private void castle(GameTestHelper h,boolean huge) {
        int stacks=huge?8:3, helpers=huge?9:3, width=huge?41:11;
        var item=huge?Items.STONE_BRICKS:Items.OAK_PLANKS;
        var block=huge?Blocks.STONE_BRICKS:Blocks.OAK_PLANKS;
        var world=h.getLevel();
        var camp=h.absolutePos(new BlockPos(4,3,4)).atY(world.getMaxY()-(huge?146:75));
        var floor=BlockPos.betweenClosed(camp.offset(-24,-1,-8),camp.offset(24,-1,huge?49:20));
        for(var p:floor)world.setBlock(p.immutable(),Blocks.STONE.defaultBlockState(),18);
        var host=huntRunner(world,huge?"FortHost":"CastleHost",Vec3.atBottomCenterOf(camp));
        var game=Session.start(huge?89:91,host,Session.Mode.FOLLOW,false,false,null);
        game.keepOnClose();
        var request=huge?"build me a huge stone castle":"build me a castle";
        var plan=Blueprint.parse(request);
        Runnable close=()->{
            game.close();host.getTextFilter().leave();
            for(var p:floor)world.setBlock(p.immutable(),Blocks.AIR.defaultBlockState(),18);
        };
        try {
            for(int i=0;i<helpers;i++)if(!game.team.add(Crew.Job.AUTO))h.fail("No room for castle helper");
            game.supplies.set(SupplyLink.Mode.FULL);
            for(int i=0;i<stacks;i++)game.first.bag.give(new ItemStack(item,64));
            if(game.first.bag.inv.countItem(item)!=stacks*64)h.fail("Wrong starting block supply");
            if(plan==null || plan.kind!=Blueprint.Kind.CASTLE || plan.width!=width || plan.depth!=width ||
                    plan.blocks.size()!=(huge?472:165) || !game.prompt(request) || game.project==null)
                h.fail("Expected the castle plan on a clear pad");
        }catch(RuntimeException|Error e){close.run();throw e;}
        var project=game.project;
        var site=camp.offset(-width/2,0,3);
        var expected=plan.blocks.stream().map(site::offset).toList();
        Runnable cleanup=()->{
            for(var p:expected)if(world.getBlockState(p).is(block))
                world.setBlock(p,Blocks.AIR.defaultBlockState(),18);
            close.run();
        };
        h.onEachTick(()->{
            if(game.a.isRemoved())return;
            try {
                if(h.getTick()%300==0)System.out.println("CASTLE "+h.getTick()+" "+project.label()+" "+project.debug());
                if(!game.tick() || h.getTick()>=(huge?3790:2590))h.fail("Castle stalled or session ended");
                if(game.project!=null){
                    if(h.getTick()==10 && (!game.prompt("status") || game.prompt("do not build a castle") ||
                            game.project!=project))h.fail("Status or invalid prompt interrupted the team");
                    return;
                }
                for(var p:expected)if(!world.getBlockState(p).is(block))
                    h.fail("Missing castle block at "+p.subtract(project.origin));
                int left=game.first.bag.inv.countItem(item);
                if(left!=stacks*64-expected.size())h.fail("Wrong castle cost, "+left+" blocks left");
                if(project.builders()<2 || game.actors().size()!=helpers+1)h.fail("The team did not build together");
                if(!game.prompt("clear") || game.project!=null || game.mode!=Session.Mode.FOLLOW)
                    h.fail("Cannot clear goal and return to Follow");
            }catch(RuntimeException|Error e){
                System.out.println("CASTLE FAIL "+h.getTick()+" "+project.label()+" "+project.debug());
                cleanup.run();throw e;
            }
            System.out.println("CASTLE PASS "+project.builders()+" builders placed "+expected.size()+
                    " real blocks in "+h.getTick()+" ticks");
            cleanup.run();
            h.succeed();
        });
    }

    @GameTest(maxTicks=2000,skyAccess=true)
    public void teamLargePlatform(GameTestHelper h) {
        var plan=Blueprint.custom(Blueprint.Material.STONE,java.util.List.of(new int[]{0,0,0,21,0,19}));
        if(plan.blocks.size()!=440 || plan.width!=22 || plan.depth!=20)h.fail("Truncated platform");
        var world=h.getLevel();
        var camp=h.absolutePos(new BlockPos(4,3,4)).atY(world.getMaxY()-114);
        var floor=BlockPos.betweenClosed(camp.offset(-16,-1,-10),camp.offset(16,-1,27));
        for(var p:floor)world.setBlock(p.immutable(),Blocks.STONE.defaultBlockState(),18);
        var host=huntRunner(world,"PlatformHost",Vec3.atBottomCenterOf(camp));
        // Use the normal group save format, including the single shared inventory.
        // A partial reload must neither spend the same blocks again nor skip tiles.
        class Platform implements Runnable {
            Session game;
            BuildProject initial,resumed;
            void cleanup() {
                if(game!=null)game.close();
                host.getTextFilter().leave();
                for(var p:floor){
                    if(world.getBlockState(p.above()).is(Blocks.STONE_BRICKS))
                        world.setBlock(p.above(),Blocks.AIR.defaultBlockState(),18);
                    world.setBlock(p.immutable(),Blocks.AIR.defaultBlockState(),18);
                }
            }
            void start() {
                game=Session.start(100,host,Session.Mode.FOLLOW,false,false,null);
                for(int i=0;i<5;i++)if(!game.team.add(Crew.Job.AUTO))h.fail("Missing platform helper");
                game.keepOnClose();
                game.supplies.set(SupplyLink.Mode.FULL);
                for(int i=0;i<7;i++)game.first.bag.give(new ItemStack(Items.STONE_BRICKS,64));
                initial=game.project=BuildProject.find(game,plan);
                if(initial==null || stock()!=448)h.fail("No platform site or supplies");
            }
            int stock(){return game.first.bag.inv.countItem(Items.STONE_BRICKS);}
            @Override public void run() {
                if(game.a.isRemoved())return;
                try {
                    if(!game.tick() || h.getTick()>=1990)h.fail("Platform stalled or session ended");
                    if(resumed==null && stock()<=448-220){
                        int left=stock();
                        long placed=plan.blocks.stream().map(initial.origin::offset)
                                .filter(p->world.getBlockState(p).is(Blocks.STONE_BRICKS)).count();
                        if(placed!=448-left || placed>=440 || initial.builders()<2)
                            h.fail("Wrong progress at save, "+placed+" placed and "+left+" left");
                        var data=game.saveSession().copy();
                        game.close();
                        game=Session.loadSession(host,data);
                        game.keepOnClose();
                        for(var actor:game.actors())((Avatar)actor).join();
                        resumed=game.project;
                        if(resumed==null || !resumed.origin.equals(initial.origin) ||
                                !resumed.plan.blocks.equals(plan.blocks) || game.actors().size()!=6 ||
                                game.supplies.mode()!=SupplyLink.Mode.FULL || stock()!=left)
                            h.fail("Lost platform plan, inventory or builders on reload");
                    }
                    if(game.project!=null)return;
                    if(resumed==null || !resumed.done() || resumed.builders()<2 || stock()!=8)
                        h.fail("Did not finish the shared platform for exactly 440 stone bricks");
                    for(var p:plan.blocks)if(!world.getBlockState(initial.origin.offset(p)).is(Blocks.STONE_BRICKS))
                        h.fail("Missing platform brick at "+p);
                    System.out.println("LARGE PLATFORM PASS 440 real bricks with mid-build reload in "+h.getTick()+" ticks");
                }catch(RuntimeException|Error e){
                    if(game.project!=null)System.out.println("LARGE PLATFORM FAIL "+game.project.debug());
                    cleanup();throw e;
                }
                cleanup();h.succeed();
            }
        }
        var test=new Platform();
        try {test.start();h.onEachTick(test);}
        catch(RuntimeException|Error e){test.cleanup();throw e;}
    }

    @GameTest(maxTicks=1000,skyAccess=true)
    public void creativeTeam(GameTestHelper h) {
        var world=h.getLevel();
        var camp=h.absolutePos(new BlockPos(4,3,4)).atY(world.getMaxY()-129);
        var floor=BlockPos.betweenClosed(camp.offset(-9,-1,-6),camp.offset(9,-1,12));
        for(var p:floor)world.setBlock(p.immutable(),Blocks.STONE.defaultBlockState(),18);
        var host=huntRunner(world,"CreativeHost",Vec3.atBottomCenterOf(camp));
        var plan=Blueprint.custom(Blueprint.Material.STONE,java.util.List.of(new int[]{0,0,0,6,7,0}));
        class CreativeTeam implements Runnable {
            Session game;
            BuildProject wall;
            boolean flew;
            void cleanup(){
                if(game!=null)game.close();
                host.getTextFilter().leave();
                if(wall!=null)for(var pos:plan.blocks)
                    world.setBlock(wall.origin.offset(pos),Blocks.AIR.defaultBlockState(),18);
                for(var p:floor)world.setBlock(p.immutable(),Blocks.AIR.defaultBlockState(),18);
            }
            void checkHost(){
                if(host.gameMode.getGameModeForPlayer()!=net.minecraft.world.level.GameType.SURVIVAL ||
                        host.getAbilities().mayfly || !host.getInventory().isEmpty())
                    h.fail("Changing bot modes changed the host");
            }
            void checkPack(){
                for(var actor:game.actors()){
                    var inv=actor.getInventory();
                    if(!inv.getItem(0).is(Items.EMERALD) || inv.getItem(0).getCount()!=5)
                        h.fail("Creative placement changed an occupied hotbar slot");
                    for(int i=1;i<inv.getContainerSize();i++)if(!inv.getItem(i).isEmpty())
                        h.fail("Creative placement left items in shared inventory");
                }
            }
            void start(){
                game=Session.start(101,host,Session.Mode.FOLLOW,false,false,null);
                if(!game.team.add(Crew.Job.AUTO) || game.actors().stream().anyMatch(ServerPlayer::isCreative))
                    h.fail("Bots should start in Survival");
                game.keepOnClose();
                game.supplies.set(SupplyLink.Mode.FULL);
                game.first.bag.inv.setItem(0,new ItemStack(Items.EMERALD,5));
                String name=game.team.avatars().getFirst().getPlainTextName();
                if(game.setCreative(true,host.getPlainTextName()) || !game.setCreative(true,null) ||
                        !game.a.isCreative() || !game.named(name).isCreative() ||
                        !game.setCreative(false,name) || !game.a.isCreative() || game.named(name).isCreative())
                    h.fail("Wrong bot targets for individual or group mode");
                checkHost();
                var data=game.saveSession().copy();
                game.close();
                game=Session.loadSession(host,data);
                for(var actor:game.actors())((Avatar)actor).join();
                if(!game.a.isCreative() || game.named(name).isCreative() || !game.team.add(Crew.Job.AUTO) ||
                        game.view().bots().stream().filter(AstraPlay.BotTarget::creative).count()!=2)
                    h.fail("Reload lost the individual mode or default for later helpers");
                game.keepOnClose();
                if(!game.setCreative(true,name) || game.supplies.mode()!=SupplyLink.Mode.FULL)
                    h.fail("Could not reunite Creative builders with shared inventory");
                for(var actor:game.actors())if(!actor.isCreative() || !actor.getAbilities().instabuild ||
                        !actor.getAbilities().invulnerable || !actor.getAbilities().mayfly)
                    h.fail("Missing Creative abilities");
                checkPack();
                wall=game.project=BuildProject.find(game,plan);
                if(wall==null)h.fail("Missing Creative wall site");
            }
            @Override public void run(){
                if(game.a.isRemoved())return;
                try {
                    if(!game.tick() || h.getTick()>=990)h.fail("Creative wall stalled "+wall.debug());
                    checkPack();
                    for(var actor:game.actors())if(actor.getAbilities().flying && actor.getY()>=camp.getY()+4)flew=true;
                    if(game.project!=null)return;
                    if(!wall.done() || wall.builders()<2 || !flew)h.fail("Missing teamwork or flight "+wall.debug());
                    for(var pos:plan.blocks)if(!world.getBlockState(wall.origin.offset(pos)).is(Blocks.STONE_BRICKS))
                        h.fail("Missing Creative stone brick at "+pos);
                    if(!game.setCreative(false,null))h.fail("Could not restore Survival");
                    for(var actor:game.actors())if(actor.isCreative() || actor.getAbilities().flying ||
                            actor.getAbilities().mayfly || actor.getAbilities().instabuild || actor.getAbilities().invulnerable)
                        h.fail("Creative abilities persisted in Survival");
                    checkHost();
                    checkPack();
                    System.out.println("CREATIVE PASS mixed modes, reload, later helper, "+wall.builders()+
                            " builders, flight and 56 bricks with no materials in "+h.getTick()+" ticks, back to Survival");
                }catch(RuntimeException|Error e){cleanup();throw e;}
                cleanup();h.succeed();
            }
        }
        var test=new CreativeTeam();
        try {test.start();h.onEachTick(test);}
        catch(RuntimeException|Error e){test.cleanup();throw e;}
    }

    @GameTest(setupTicks=340,maxTicks=650,skyAccess=true)
    public void delayedCreativePlan(GameTestHelper h) {
        var reply=GoalPlan.parse("""
            {"steps":[{"action":"CUSTOM","args":[],"material":"ANY","boxes":[
              [2,0,2,2,2,2,1],[0,3,1,4,3,3,15],[1,3,0,3,3,4,15],[1,4,1,3,4,3,15],
              [1,4,1,1,4,1,1],[3,4,3,3,4,3,1],[2,4,2,2,4,2,25]]}]}
            ""","build a red mushroom with white spots and glowstone on top");
        var plan=reply.steps.getFirst().build();
        var world=h.getLevel();
        var camp=h.absolutePos(new BlockPos(4,3,4)).atY(world.getMaxY()-16);
        var floor=BlockPos.betweenClosed(camp.offset(-8,-1,-7),camp.offset(8,-1,12));
        for(var p:floor)world.setBlock(p.immutable(),Blocks.STONE.defaultBlockState(),18);
        var host=huntRunner(world,"MushroomHost",Vec3.atBottomCenterOf(camp));
        var origin=camp.offset(-2,0,3);
        var cells=BlockPos.betweenClosed(origin,origin.offset(4,4,4));
        var game=Session.start(103,host,Session.Mode.FOLLOW,false,false,null);
        class Delayed implements Runnable {
            int ticks;
            BuildProject site;
            void cleanup(){
                game.close();host.getTextFilter().leave();
                for(var p:cells)world.setBlock(p.immutable(),Blocks.AIR.defaultBlockState(),18);
                for(var p:floor)world.setBlock(p.immutable(),Blocks.AIR.defaultBlockState(),18);
            }
            void start(){
                if(!game.team.add(Crew.Job.GUARD) || !game.team.add(Crew.Job.GUARD))
                    h.fail("Could not create Survival crew");
                game.keepOnClose();
                game.supplies.set(SupplyLink.Mode.FULL);
                game.first.bag.inv.setItem(0,new ItemStack(Items.STONE_BRICKS,64));
                if(!game.startPlan(reply,"Astra") || game.project!=null)
                    h.fail("Expected the painted plan to wait for Creative");
            }
            @Override public void run(){
                if(game.a.isRemoved())return;
                try {
                    if(!game.tick() || ++ticks>=640)h.fail("Delayed mushroom stalled "+(site==null?"before start":site.debug()));
                    if(ticks<=120){
                        if(game.project!=null || game.actors().stream().anyMatch(ServerPlayer::isCreative))
                            h.fail("Started building or switched mode before the host requested Creative");
                        for(var p:cells)if(!world.isEmptyBlock(p))h.fail("Premature placement at "+p);
                        if(ticks==120 && !game.setCreative(true,null))h.fail("Could not enable Creative");
                        return;
                    }
                    if(site==null){
                        site=game.project;
                        if(site==null || !site.origin.equals(origin) || !site.plan.painted() ||
                                !java.util.Arrays.equals(site.plan.voxels(),plan.voxels()))
                            h.fail("Creative did not start the original painted mushroom");
                    }
                    if(game.project!=null)return;
                    if(!site.done() || site.plan.blocks.size()!=33 || host.isCreative() ||
                            game.first.bag.inv.countItem(Items.STONE_BRICKS)!=64)
                        h.fail("Incomplete mushroom, changed host mode or spent Survival supplies");
                    for(var p:cells){
                        var expected=switch(plan.paint(p.subtract(origin))){
                            case 0 -> Blocks.AIR;
                            case 1 -> Blocks.WHITE_CONCRETE;
                            case 15 -> Blocks.RED_CONCRETE;
                            case 25 -> Blocks.GLOWSTONE;
                            default -> throw new AssertionError("Unexpected mushroom palette");
                        };
                        if(!world.getBlockState(p).is(expected))h.fail("Expected "+expected+" at "+p);
                    }
                    System.out.println("DELAYED CREATIVE PASS 120 Survival ticks, 33 mushroom blocks in exact colors, no stone spent");
                }catch(RuntimeException|Error e){cleanup();throw e;}
                cleanup();h.succeed();
            }
        }
        var test=new Delayed();
        try {test.start();h.onEachTick(test);}
        catch(RuntimeException|Error e){test.cleanup();throw e;}
    }

    // Reuse the high-altitude space only after the portal fixtures have cleared.
    @GameTest(setupTicks=340,maxTicks=2100,skyAccess=true)
    public void creativeCrowd(GameTestHelper h) {
        var world=h.getLevel();
        var camp=h.absolutePos(new BlockPos(4,3,4)).atY(world.getMaxY()-42);
        var floor=BlockPos.betweenClosed(camp.offset(-20,-1,-15),camp.offset(20,-1,29));
        for(var p:floor)world.setBlock(p.immutable(),Blocks.STONE.defaultBlockState(),18);
        var host=huntRunner(world,"SculptureHost",Vec3.atBottomCenterOf(camp));
        int helpers=Boolean.parseBoolean(System.getenv("ASTRAPLAY_TEST_CROWD"))?100:10;
        class Crowd implements Runnable {
            Session game;
            BuildProject site;
            boolean house,resumed;
            void clearSite(){
                if(site!=null)for(var p:site.plan.blocks)
                    world.setBlock(site.origin.offset(p),Blocks.AIR.defaultBlockState(),18);
            }
            void cleanup(){
                if(game!=null)game.close();
                host.getTextFilter().leave();
                clearSite();
                for(var p:floor)world.setBlock(p.immutable(),Blocks.AIR.defaultBlockState(),18);
            }
            void start(){
                game=Session.start(102,host,Session.Mode.FOLLOW,false,false,null);
                game.team.resize(helpers,Crew.Job.GUARD);
                for(int i=0;game.team.pending()>0 && i<150;i++)game.team.tick();
                game.keepOnClose();
                game.supplies.set(SupplyLink.Mode.FULL);
                if(game.team.size()!=helpers || !game.setCreative(true,null))h.fail("Missing Creative builders");
                order("build me a duck");
            }
            void order(String prompt){
                if(!game.prompt(prompt) || game.project==null || !game.project.plan.painted())
                    h.fail("Expected a colored plan for "+prompt);
                site=game.project;
                // Start the entire crew on the very blocks they have to place.
                var base=site.plan.blocks.stream().filter(p->p.getY()==0).toList();
                if(base.isEmpty())h.fail("No foundation to crowd");
                int i=0;
                for(var bot:game.actors()){
                    var feet=site.origin.offset(base.get(i++%base.size()));
                    bot.snapTo(Vec3.atBottomCenterOf(feet),0,0);
                    bot.connection.resetPosition();bot.setDeltaMovement(Vec3.ZERO);bot.setOnGround(true);
                }
            }
            void reload(){
                var data=game.saveSession().copy();
                game.close();
                game=Session.loadSession(host,data);
                for(var actor:game.actors())((Avatar)actor).join();
                game.keepOnClose();
                if(game.project==null || !game.project.origin.equals(site.origin) ||
                        !game.project.plan.painted() || !game.project.plan.blocks.equals(site.plan.blocks) ||
                        !java.util.Arrays.equals(game.project.plan.voxels(),site.plan.voxels()))
                    h.fail("Lost occupied cells, colors or gaps in the saved build");
                site=game.project;resumed=true;
            }
            void checkBuild(){
                var plan=site.plan;
                if(!site.done() || site.builders()<2 || game.actors().size()!=helpers+1 ||
                        game.actors().stream().anyMatch(bot->!bot.isCreative() || !bot.getInventory().isEmpty()))
                    h.fail("Incomplete team build or mutated pack");
                var plot=new net.minecraft.world.phys.AABB(site.origin.getX(),world.getMinY(),site.origin.getZ(),
                        site.origin.getX()+plan.width,world.getMaxY()+1,site.origin.getZ()+plan.depth);
                for(var bot:game.actors())if(plot.intersects(bot.getBoundingBox()))
                    h.fail("Builder stayed inside the finished plot at "+bot.position().subtract(Vec3.atBottomCenterOf(site.origin)));
                var colors=new java.util.HashSet<Integer>();
                for(var p:BlockPos.betweenClosed(BlockPos.ZERO,new BlockPos(plan.width-1,plan.height-1,plan.depth-1))){
                    int paint=plan.paint(p);
                    var block=world.getBlockState(site.origin.offset(p));
                    if(paint==0?!block.isAir():block.getBlock().asItem()!=BuildSupply.paint(paint))
                        h.fail("Wrong material or filled gap at "+p.toShortString());
                    colors.add(paint);
                }
                if(house){
                    int x=plan.width/2,z=plan.depth/2;
                    if(!colors.contains(19) || plan.paint(new BlockPos(x,2,z))!=0 ||
                            plan.blocks.stream().noneMatch(p->p.getX()==x && p.getZ()==z && p.getY()>=4))
                        h.fail("House needs windows, an open interior and a roof");
                } else if(!resumed || !colors.containsAll(java.util.List.of(2,5,16)))
                    h.fail("Duck needs a yellow body, orange bill and black eyes after reloading");
            }
            @Override public void run(){
                if(game.a.isRemoved())return;
                try {
                    if(!game.tick() || h.getTick()>=2090)h.fail("Crew blocked the building site");
                    if(game.project!=null){
                        if(!resumed && h.getTick()%5==0){
                            long placed=site.plan.blocks.stream().filter(p->!world.isEmptyBlock(site.origin.offset(p))).count();
                            if(placed>=site.plan.blocks.size()/2 && placed<site.plan.blocks.size())reload();
                        }
                        return;
                    }
                    checkBuild();
                    if(!house){clearSite();house=true;order("build me a house");return;}
                    System.out.println("CREATIVE CROWD PASS "+(helpers+1)+" bots, duck reload, house windows and roof in "+h.getTick()+" ticks");
                }catch(RuntimeException|Error e){
                    System.out.println("CREATIVE CROWD FAIL "+site.debug());cleanup();throw e;
                }
                cleanup();h.succeed();
            }
        }
        var test=new Crowd();
        try {test.start();h.onEachTick(test);}
        catch(RuntimeException|Error e){test.cleanup();throw e;}
    }

    @GameTest(setupTicks=340,maxTicks=360,skyAccess=true)
    public void followInLine(GameTestHelper h){
        var world=h.getLevel();
        var camp=h.absolutePos(new BlockPos(4,3,4)).atY(world.getMaxY()-53);
        var floor=BlockPos.betweenClosed(camp.offset(-8,-1,-11),camp.offset(8,-1,12));
        for(var p:floor)world.setBlock(p.immutable(),Blocks.STONE.defaultBlockState(),18);
        var host=huntRunner(world,"LineHost",Vec3.atBottomCenterOf(camp));
        host.setYRot(0);
        var game=Session.start(104,host,Session.Mode.FOLLOW,false,false,null);
        class Line implements Runnable {
            int ticks,aligned,cleared;
            boolean moved;
            void cleanup(){
                game.close();host.getTextFilter().leave();
                for(var p:floor)world.setBlock(p.immutable(),Blocks.AIR.defaultBlockState(),18);
            }
            void fail(String reason){
                h.fail(reason+" at tick "+ticks+" host="+host.position()+" offsets="+
                        game.actors().stream().map(bot->bot.position().subtract(host.position())).toList());
            }
            void start(){
                if(!game.team.add(Crew.Job.GUARD) || !game.team.add(Crew.Job.GUARD))fail("Missing helpers");
                game.keepOnClose();
                var plan=GoalPlan.parse("""
                    {"steps":[{"action":"FORMATION","args":[0,2,0],"material":"ANY","boxes":[]}]}
                    ""","follow me in a straight line");
                if(!game.startPlan(plan,"Astra") || game.formation==null)fail("Formation rejected");
            }
            boolean inLine(){
                int slot=0;
                for(var bot:game.actors()){
                    slot++;
                    var offset=bot.position().subtract(host.position());
                    if(Math.abs(offset.x)>.95 || Math.abs(offset.y)>.25 || Math.abs(offset.z+2*slot)>.95)
                        return false;
                }
                return slot==3;
            }
            @Override public void run(){
                if(game.a.isRemoved())return;
                try {
                    ticks++;
                    if(!game.tick() || game.actors().size()!=3)fail("Lost formation members");
                    if(ticks>=350)fail(moved?"Did not follow the moving host":"Did not line up behind the host");
                    if(cleared==0){
                        if(game.formation==null)fail("Formation ended early");
                        aligned=inLine()?aligned+1:0;
                        if(aligned<4)return;
                        if(!moved){
                            moved=true;aligned=0;
                            host.snapTo(Vec3.atBottomCenterOf(camp.south(5)),0,0);
                            host.connection.resetPosition();host.setOnGround(true);
                            return;
                        }
                        if(!game.prompt("clear") || game.formation!=null)fail("Could not clear formation");
                        cleared=ticks;
                        return;
                    }
                    if(game.formation!=null || game.mode!=Session.Mode.FOLLOW)fail("Formation resumed after clear");
                    if(ticks-cleared<12)return;
                    System.out.println("FORMATION PASS three bots lined up, followed five blocks and cleared in "+ticks+" ticks");
                }catch(RuntimeException|Error e){cleanup();throw e;}
                cleanup();h.succeed();
            }
        }
        var test=new Line();
        try {test.start();h.onEachTick(test);}
        catch(RuntimeException|Error e){test.cleanup();throw e;}
    }

    @GameTest(maxTicks=260,skyAccess=true)
    public void promptGoals(GameTestHelper h){
        var world=h.getLevel();
        var camp=h.absolutePos(new BlockPos(4,3,4)).atY(world.getMaxY()-90);
        var floor=BlockPos.betweenClosed(camp.offset(-3,-1,-4),camp.offset(8,-1,3));
        for(var p:floor)world.setBlock(p.immutable(),Blocks.STONE.defaultBlockState(),18);
        var host=huntRunner(world,"PromptHost",Vec3.atBottomCenterOf(camp.north(3)));
        var game=Session.start(92,host,Session.Mode.FOLLOW,false,false,null);
        game.keepOnClose();
        var goal=camp.east(5);
        var log=goal.east();
        Runnable close=()->{
            game.close();host.getTextFilter().leave();
            world.setBlock(log,Blocks.AIR.defaultBlockState(),18);
            for(var p:floor)world.setBlock(p.immutable(),Blocks.AIR.defaultBlockState(),18);
        };
        try {
            if(!game.prompt("go to "+goal.getX()+" "+goal.getY()+" "+goal.getZ()) || game.task==null)
                h.fail("Coordinate goal rejected");
            var walking=game.task;
            if(!game.prompt("status") || game.prompt("do not get wood") || game.prompt("ai explore north") ||
                    game.prompt("go to 1 "+(world.getMaxY()+1)+" 2") || game.task!=walking)
                h.fail("Status or rejected instruction replaced the current goal");
        }catch(RuntimeException|Error e){close.run();throw e;}
        int[] phase={0};
        h.onEachTick(()->{
            if(game.a.isRemoved())return;
            try {
                if(!game.tick())h.fail("Session ended during goal "+phase[0]);
                if(h.getTick()>245)h.fail("Goal stalled at phase "+phase[0]+" • "+game.activity()+" • "+game.a.blockPosition());
                if(game.task!=null)return;
                if(phase[0]==0){
                    if(game.a.position().distanceTo(Vec3.atBottomCenterOf(goal))>2)h.fail("Walk ended too far from the target");
                    world.setBlockAndUpdate(log,Blocks.OAK_LOG.defaultBlockState());
                    game.first.bag.give(new ItemStack(Items.OAK_LOG));
                    if(!game.prompt("please get 1 log") || game.task==null)h.fail("Gather goal rejected");
                    phase[0]=1;
                    return;
                }
                if(phase[0]==1){
                    if(!world.getBlockState(log).isAir() || game.first.bag.count(Items.OAK_LOG)!=2)
                        h.fail("Gather goal finished without adding a new log");
                    if(!game.prompt("explore north") || game.task==null || !game.prompt("clear") || game.task!=null)
                        h.fail("Could not cancel an exploration goal");
                    phase[0]=2;
                    return;
                }
                if(game.a.distanceToSqr(host)>9)return;
            }catch(RuntimeException|Error e){close.run();throw e;}
            close.run();
            System.out.println("PROMPT PASS walked, gathered an extra log and resumed Follow in "+h.getTick()+" ticks");
            h.succeed();
        });
    }

    @GameTest(maxTicks=40,skyAccess=true)
    public void exploreLeafEdge(GameTestHelper h){
        var world=h.getLevel();
        var start=h.absolutePos(new BlockPos(4,3,4)).atY(world.getMaxY()-60);
        var leaves=Blocks.OAK_LEAVES.defaultBlockState().setValue(BlockStateProperties.PERSISTENT,true);
        var host=huntRunner(world,"CanopyHost",Vec3.atBottomCenterOf(start).add(.211,0,.248));
        var floor=start.below();
        // The center is over air. Two edges of the player's hitbox rest on leaves.
        for(var p:BlockPos.betweenClosed(floor.offset(-6,0,-6),floor.offset(6,0,6)))
            if(!p.equals(floor))world.setBlock(p.immutable(),leaves,18);
        try(var game=Session.start(93,host,Session.Mode.EXPLORE,false,true,null)){
            game.first.setCourse(5);
            if(!game.tick())h.fail("Explore stopped on the canopy");
            var input=Drive.frame();
            if(input==null || Math.hypot(input.left(),input.forward())<.1)
                h.fail("Explore sent no movement while standing on two leaf edges");
            if(!input.sneak() || input.forward()<=0 || Math.abs(input.yaw())>130)
                h.fail("Explore aimed across a canopy hole instead of stepping onto the supporting edge");
            if(Terrain.floor(world,floor.east()) || Terrain.stand(world,start.east()))h.fail("A leaf became a building or spawn support");
            if(Terrain.stand(world,start))h.fail("Air became a walkable floor");
        }finally{
            host.getTextFilter().leave();
            for(var p:BlockPos.betweenClosed(floor.offset(-6,0,-6),floor.offset(6,0,6)))
                world.setBlock(p.immutable(),Blocks.AIR.defaultBlockState(),18);
        }
        System.out.println("CANOPY PASS Explore supplied movement from two leaf edges");
        h.succeed();
    }

    @GameTest(maxTicks=220,skyAccess=true)
    public void endPortalCrowd(GameTestHelper h) {
        enterFromSide(h,EndRoom.CROWD);
    }

    @GameTest(maxTicks=220,skyAccess=true)
    public void endPortalStep(GameTestHelper h) {
        enterFromSide(h,EndRoom.STEP);
    }

    @GameTest(maxTicks=220,skyAccess=true)
    public void endPortalStairs(GameTestHelper h) {
        enterFromSide(h,EndRoom.STAIRS);
    }

    @GameTest(maxTicks=220,skyAccess=true)
    public void endPortalDeepslate(GameTestHelper h) {
        enterFromSide(h,EndRoom.DEEPSLATE);
    }

    @GameTest(maxTicks=320,skyAccess=true)
    public void endPortalTeam(GameTestHelper h) {
        enterFromSide(h,EndRoom.TEAM);
    }

    private enum EndRoom { CROWD, STEP, STAIRS, DEEPSLATE, TEAM }

    // Exercise the actual leader handoff, scheduling and shared inventory.
    private static void runGateTeam(GameTestHelper h,BlockPos center,BlockPos start,BlockPos target,Runnable clean) {
        var world=h.getLevel();
        int helpers=Boolean.parseBoolean(System.getenv("ASTRAPLAY_TEST_CROWD"))?100:6;
        var camp=center.north(22).below(2);
        for(var pos:BlockPos.betweenClosed(camp.offset(-12,-1,-12),camp.offset(12,-1,12)))
            world.setBlock(pos.immutable(),Blocks.STONE.defaultBlockState(),18);
        var owner=huntRunner(world,"PortalHost",Vec3.atBottomCenterOf(camp.north(3)));
        var game=Session.start(95,owner,Session.Mode.RUN,false,false,null);
        Runnable close=()->{
            game.close();owner.getTextFilter().leave();clean.run();
            for(var pos:BlockPos.betweenClosed(camp.offset(-12,-1,-12),camp.offset(12,-1,12)))
                world.setBlock(pos.immutable(),Blocks.AIR.defaultBlockState(),18);
        };
        try{
            game.team.resize(helpers,Crew.Job.GUARD);
            for(int i=0;game.team.pending()>0 && i<150;i++)game.team.tick();
            if(game.team.size()!=helpers)h.fail("Portal staging area held "+game.team.size()+" helpers");
            game.team.all(Crew.Job.SPEEDRUNNER);
            game.supplies.set(SupplyLink.Mode.FULL);
            game.keepOnClose();
            for(var bot:game.actors()){
                bot.snapTo(Vec3.atBottomCenterOf(start),0,0);
                bot.connection.resetPosition();bot.setOnGround(true);
                bot.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SPEED,320,9));
            }
            var trip=new net.minecraft.nbt.CompoundTag();
            TaskState.put(trip,"End",target);
            game.runner.trip.loadTask(trip);
        }catch(RuntimeException|Error e){close.run();throw e;}
        var actors=game.actors();
        h.onEachTick(()->{
            if(game.a.isRemoved())return;
            try{
                if(!game.tick())h.fail("Team stopped during portal handoff");
                int missing=0;
                for(var a:actors){
                    if(!a.isAlive() || a.isRemoved() || a.isInLava())h.fail("Lost teammate at "+a.position());
                    if(a.level()==world)missing++;
                }
                if(h.getTick()>=300)h.fail(missing+" stuck by End frame, leader "+game.first.action+
                        " team "+game.team.lines().stream().limit(3).toList());
                if(missing!=0)return;
                if(actors.size()!=helpers+1 || !world.getBlockState(center.north(4)).is(Blocks.SPAWNER))
                    h.fail("Lost portal spawner or runners");
            }catch(RuntimeException|Error e){close.run();throw e;}
            close.run();
            System.out.println("END ENTRY PASS TEAM "+actors.size()+" Speed X runners through real portal in "+h.getTick()+" ticks");
            h.succeed();
        });
    }

    private static void enterFromSide(GameTestHelper h,EndRoom room) {
        var world=h.getLevel();
        // The floor extends outside the empty template. Give each fixture its
        // own vertical space above the movement, mining and water tests.
        var center=h.absolutePos(new BlockPos(4,3,4)).atY(world.getMaxY()-8-10*room.ordinal());
        boolean stairs=room==EndRoom.STAIRS || room==EndRoom.TEAM;
        boolean tall=stairs || room==EndRoom.DEEPSLATE;
        int feet=tall?-2:room==EndRoom.STEP?-1:0;
        int poolDepth=tall?2:1;
        var stone=Blocks.STONE_BRICKS.defaultBlockState();
        for(int x=-4;x<=6;x++)for(int z=-9;z<=4;z++)
            world.setBlockAndUpdate(center.offset(x,feet-1,z),stone);
        if(tall)for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)
            world.setBlockAndUpdate(center.offset(x,-poolDepth,z),stone);
        if(stairs) {
            // Vanilla portal room, rotated so the stairs climb to the south.
            // The top middle stair is a spawner. Both outer lanes remain clear.
            var stair=Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.SOUTH);
            for(int x=-1;x<=1;x++)for(int d=3;d<=6;d++){
                int top=Math.min(0,4-d);
                for(int y=feet;y<top;y++)world.setBlockAndUpdate(center.offset(x,y,-d),stone);
                world.setBlockAndUpdate(center.offset(x,top,-d),d==3?stone:stair);
            }
            world.setBlockAndUpdate(center.north(4),Blocks.SPAWNER.defaultBlockState());
            for(int z=-9;z<=4;z++)for(int y=feet;y<=2;y++)world.setBlockAndUpdate(center.offset(5,y,z),stone);
        }
        for(var side:Direction.Plane.HORIZONTAL)for(int i=-1;i<=1;i++){
            var frame=center.relative(side,2).relative(side.getClockWise(),i);
            if(!tall)world.setBlockAndUpdate(frame.below(),stone);
            world.setBlockAndUpdate(frame,Blocks.END_PORTAL_FRAME.defaultBlockState()
                    .setValue(EndPortalFrameBlock.FACING,side.getOpposite()).setValue(EndPortalFrameBlock.HAS_EYE,true));
        }
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++){
            var p=center.offset(x,0,z);
            world.setBlockAndUpdate(p.below(poolDepth+1),stone);
            world.setBlockAndUpdate(p.below(poolDepth),Blocks.LAVA.defaultBlockState());
            world.setBlockAndUpdate(p,Blocks.END_PORTAL.defaultBlockState());
        }
        // Everyone learned the same far corner, but approached from the east.
        var target=center.offset(-1,0,-1);
        var start=center.offset(stairs?4:5,feet,room==EndRoom.CROWD?1:0);
        var runners=new java.util.ArrayList<Worker>();
        Runnable close=()->{
            for(var w:runners)((Avatar)w.bot).retire();
            runners.clear();
            // These blocks are too high for GameTest's template cleanup.
            for(var p:BlockPos.betweenClosed(center.offset(-4,-3,-9),center.offset(6,2,4)))
                if(!world.isEmptyBlock(p))world.setBlock(p.immutable(),Blocks.AIR.defaultBlockState(),18);
        };
        if(room==EndRoom.TEAM){runGateTeam(h,center,start,target,close);return;}
        try {
            for(int i=0;i<(room==EndRoom.CROWD?4:1);i++){
                var a=new Avatar(world,"Gate"+room+i,Vec3.atBottomCenterOf(start),false);
                a.join();a.setOnGround(true);a.keepInventoryOnClose();
                runners.add(new Worker(a));
                if(room==EndRoom.STEP)a.getInventory().setItem(0,new ItemStack(Items.COBBLESTONE,4));
                if(room==EndRoom.DEEPSLATE)a.getInventory().setItem(0,new ItemStack(Items.DEEPSLATE,6));
                if(room==EndRoom.CROWD)a.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SPEED,240,9));
            }
        }catch(RuntimeException|Error e){close.run();throw e;}
        h.onEachTick(()->{
            if(runners.isEmpty())return;
            try {
                boolean arrived=true;
                for(var w:runners) {
                    var a=w.bot;
                    if(!a.isAlive() || a.isInLava())h.fail("Lost a runner at "+a.position());
                    if(a.level().dimension()==net.minecraft.world.level.Level.END)continue;
                    arrived=false;
                    w.begin();
                    if(!EndEntry.approach(w,target) || h.getTick()>=200)
                        h.fail(room+" stalled at "+a.position().subtract(Vec3.atBottomCenterOf(center))+" "+w.action+
                                " with "+w.bag.count(Items.COBBLESTONE)+" cobblestone and "+w.bag.count(Items.DEEPSLATE)+" deepslate");
                }
                if(!arrived)return;
                if(room==EndRoom.STEP) {
                    int steps=0;
                    for(int z=-1;z<=1;z++)if(world.getBlockState(center.offset(3,-1,z)).is(Blocks.COBBLESTONE))steps++;
                    if(steps!=1 || runners.getFirst().bag.count(Items.COBBLESTONE)!=3)
                        h.fail("Expected a single Survival step outside the raised frame");
                }
                if(room==EndRoom.STAIRS && (!world.getBlockState(center.north(4)).is(Blocks.SPAWNER) ||
                        runners.getFirst().hands.mined!=0))h.fail("Damaged the portal room instead of using the stairs");
                if(room==EndRoom.DEEPSLATE) {
                    int placed=0;
                    for(var p:BlockPos.betweenClosed(center.offset(-4,feet,-9),center.offset(6,0,4)))
                        if(world.getBlockState(p).is(Blocks.DEEPSLATE))placed++;
                    if(placed<2 || placed>3 || runners.getFirst().bag.count(Items.DEEPSLATE)!=6-placed)
                        h.fail("Expected two or three real deepslate blocks, found "+placed);
                }
            }catch(RuntimeException|Error e){close.run();throw e;}
            close.run();
            System.out.println("END ENTRY PASS "+room+" entered the End in "+h.getTick()+" ticks");
            h.succeed();
        });
    }

    @GameTest(maxTicks=300,skyAccess=true)
    public void strongholdBridge(GameTestHelper h) {
        var world=h.getLevel();
        if(world.dimension()!=net.minecraft.world.level.Level.OVERWORLD)h.fail("Expected Overworld bridge test");
        var start=h.absolutePos(new BlockPos(1,178,1));
        var goal=start.east(4);
        world.setBlockAndUpdate(start.below(),Blocks.STONE.defaultBlockState());
        world.setBlockAndUpdate(goal.below(),Blocks.STONE.defaultBlockState());
        var bot=new Avatar(world,"GapRunner",Vec3.atBottomCenterOf(start),false);
        bot.join();bot.setOnGround(true);
        bot.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SPEED,320,9));
        bot.getInventory().setItem(0,new ItemStack(Items.NETHER_BRICKS,4));
        var w=new Worker(bot);
        int[] settled={0};
        h.onEachTick(()->{
            if(bot.isRemoved())return;
            // Let vanilla resolve ground contact after the spawn tick.
            if(h.getTick()<3)return;
            try {
                w.begin();
                if(!bot.isAlive() || bot.getY()<start.getY()-.1 || h.getTick()>280)
                    h.fail("Stronghold bridge fell or stalled at "+bot.position()+" with "+w.bag.count(Items.NETHER_BRICKS)+" bricks");
                if(settled[0]==0) {
                    if(!w.bridge.busy() && w.bridge.tryCross(goal))h.fail("Ordinary Overworld travel started a bridge");
                    if(!w.bridge.tryStronghold(goal))h.fail("Stronghold bridge refused the gap at "+bot.position()+
                            " grounded="+bot.onGround()+" bricks="+w.bag.count(Items.NETHER_BRICKS)+" action="+w.action);
                    if(w.bridge.busy())return;
                }
                if(!bot.onGround() || !bot.blockPosition().equals(goal))h.fail("Missed the far landing at "+bot.position());
                if(++settled[0]<8)return;
                for(int i=1;i<=3;i++)if(!world.getBlockState(start.east(i).below()).is(Blocks.NETHER_BRICKS))
                    h.fail("Missing bridge block "+i);
                if(w.bag.count(Items.NETHER_BRICKS)!=1)h.fail("Expected exactly three bricks spent in Survival");
            }catch(RuntimeException|Error e){bot.retire();throw e;}
            System.out.println("STRONGHOLD BRIDGE PASS Speed X placed three Nether bricks and landed after "+h.getTick()+" ticks");
            bot.retire();h.succeed();
        });
    }

    @GameTest(maxTicks=90,skyAccess=true)
    public void fortressLoot(GameTestHelper h) {
        var world=h.getLevel();
        var host=huntRunner(world,"RodHost",Vec3.atBottomCenterOf(pad(h,228).east(3)));
        try(var game=Session.start(98,host,Session.Mode.RUN,false,false,null)){
            if(!game.team.add(Crew.Job.SPEEDRUNNER))h.fail("Missing rod collector");
            game.supplies.set(SupplyLink.Mode.FULL);
            game.keepOnClose();
            var w=new Worker(game.team.avatars().getFirst());
            w.bag.link=game.supplies;
            var inv=game.first.bag.inv;
            // All 36 slots occupied, three stacks of fortress blocks, no
            // ordinary surplus cobble. Only one more rod needed after this one.
            for(int i=0;i<36;i++)inv.setItem(i,new ItemStack(Items.DIAMOND,64));
            inv.setItem(0,boostedIronPick(world));
            inv.setItem(1,new ItemStack(Items.STONE,64));
            inv.setItem(2,new ItemStack(Items.COBBLESTONE,15));
            inv.setItem(3,new ItemStack(Items.BLAZE_POWDER,10));
            for(int i=32;i<35;i++)inv.setItem(i,new ItemStack(Items.NETHER_BRICKS,64));
            var named=new ItemStack(Items.NETHER_BRICKS);
            named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("Keep"));
            inv.setItem(35,named);
            var pos=w.bot.position();
            var rod=new net.minecraft.world.entity.item.ItemEntity(world,pos.x+1.15,pos.y,pos.z,new ItemStack(Items.BLAZE_ROD));
            world.addFreshEntity(rod);
            rod.setPickUpDelay(15);
            w.collectTarget(rod);
            if(!rod.isAlive() || inv.getFreeSlot()>=0)h.fail("Spent inventory space during pickup delay");
            rod.setNoPickUpDelay();
            if(!w.collectTarget(rod) || rod.isAlive() || inv.countItem(Items.BLAZE_ROD)!=1)
                h.fail("Left an in-reach blaze rod beside a pack of fortress blocks");
            var drops=world.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    w.bot.getBoundingBox().inflate(4),PackSpace::left);
            if(drops.size()!=1 || !drops.getFirst().getItem().is(Items.NETHER_BRICKS) ||
                    drops.getFirst().getItem().getCount()!=64 || inv.countItem(Items.NETHER_BRICKS)!=129 ||
                    inv.getItem(35)!=named || inv.countItem(Items.DIAMOND)!=28*64 || !inv.getItem(0).isEnchanted() ||
                    !game.first.bag.craft(1,Items.BLAZE_ROD) || inv.countItem(Items.BLAZE_POWDER)!=12)
                h.fail("Wrong discard, lost protected item or failed to use the recovered rod");
            drops.forEach(e->e.discard());
            System.out.println("ROD PASS shared full pack dropped 64 surplus Nether bricks, collected a delayed rod and crafted powder");
        }finally{host.getTextFilter().leave();}
        h.succeed();
    }

    @GameTest(maxTicks=40,skyAccess=true)
    public void pearlPile(GameTestHelper h) {
        var world=h.getLevel();
        var host=huntRunner(world,"PearlHost",Vec3.atBottomCenterOf(pad(h,125).offset(3,0,3)));
        try(var game=Session.start(86,host,Session.Mode.RUN,false,false,null)){
            game.supplies.set(SupplyLink.Mode.FULL);
            game.keepOnClose();
            var bag=game.first.bag;
            var inv=bag.inv;
            for(int i=0;i<36;i++)inv.setItem(i,new ItemStack(Items.DIAMOND,64));
            inv.setItem(0,new ItemStack(Items.DIAMOND_PICKAXE));
            inv.setItem(1,new ItemStack(Items.BLAZE_POWDER,64));
            inv.setItem(2,new ItemStack(Items.BLAZE_POWDER,64));
            inv.setItem(3,new ItemStack(Items.BLAZE_ROD,58));
            inv.setItem(4,new ItemStack(Items.BLAZE_ROD,64));
            var pos=game.a.position();
            var piles=new java.util.ArrayList<net.minecraft.world.entity.item.ItemEntity>();
            for(int i=0;i<4;i++){
                var loose=new net.minecraft.world.entity.item.ItemEntity(world,pos.x,pos.y,pos.z,new ItemStack(Items.ENDER_PEARL,16));
                loose.setPickUpDelay(0);world.addFreshEntity(loose);piles.add(loose);
            }
            bag.space.checkNearby();
            if(inv.countItem(Items.ENDER_PEARL)!=16 || piles.stream().filter(e->e.isAlive()).count()!=3)
                h.fail("Did not take just one stack of pearls");
            for(int i=0;i<13;i++)if(!bag.craft(2,Items.BLAZE_POWDER,Items.ENDER_PEARL))
                h.fail("Could not craft eye "+i);
            if(inv.countItem(Items.ENDER_EYE)!=13 || inv.countItem(Items.ENDER_PEARL)!=3 ||
                    inv.countItem(Items.DIAMOND)!=31*64 || inv.countItem(Items.DIAMOND_PICKAXE)!=1 ||
                    inv.countItem(Items.BLAZE_ROD)<32 || inv.countItem(Items.BLAZE_POWDER)<32)
                h.fail("Lost a tool, a blaze reserve or a crafted eye");
            piles.forEach(e->e.discard());
            System.out.println("PEARLS PASS full pack made 13 eyes and retained tools and blaze reserves");
        }finally{host.getTextFilter().leave();}
        h.succeed();
    }

    private static ItemStack boostedIronPick(ServerLevel world) {
        var registry=world.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
        var pick=new ItemStack(Items.IRON_PICKAXE);
        pick.enchant(registry.getOrThrow(Enchantments.EFFICIENCY),5);
        pick.enchant(registry.getOrThrow(Enchantments.UNBREAKING),3);
        pick.enchant(registry.getOrThrow(Enchantments.MENDING),1);
        pick.enchant(registry.getOrThrow(Enchantments.FORTUNE),3);
        pick.enchant(registry.getOrThrow(Enchantments.SILK_TOUCH),1);
        return pick;
    }

    @GameTest(maxTicks=40,skyAccess=true)
    public void boostedPick(GameTestHelper h) {
        var world=h.getLevel();
        var bot=new Avatar(world,"BoostMiner",Vec3.atBottomCenterOf(pad(h,145).offset(3,0,3)),false);
        bot.join();
        try {
            var bag=new Bag(bot);
            var iron=boostedIronPick(world);
            var diamond=new ItemStack(Items.DIAMOND_PICKAXE);
            if(iron.getEnchantments().size()!=5)h.fail("Missing enchanted pick fixture");
            bag.inv.setItem(0,diamond);
            bag.inv.setItem(1,iron);
            for(var block:java.util.List.of(Blocks.ANDESITE,Blocks.NETHERRACK,Blocks.STONE,Blocks.DEEPSLATE,Blocks.IRON_ORE,Blocks.DEEPSLATE_IRON_ORE)){
                bag.inv.setSelectedSlot(0);
                bag.tool(block.defaultBlockState());
                if(bot.getMainHandItem()!=iron)h.fail("Skipped faster Efficiency pick on "+block);
            }
            for(var block:java.util.List.of(Blocks.DEEPSLATE_DIAMOND_ORE,Blocks.COAL_ORE,Blocks.OBSIDIAN)){
                bag.inv.setSelectedSlot(1);
                bag.tool(block.defaultBlockState());
                if(bot.getMainHandItem()!=diamond || !bot.hasCorrectToolForDrops(block.defaultBlockState()))
                    h.fail("Skipped suitable non-Silk pick for "+block);
            }
            bag.inv.setSelectedSlot(1);
            bag.tool(Blocks.STONE.defaultBlockState(),true);
            if(bot.getMainHandItem()!=diamond)h.fail("Used Silk Touch while gathering cobblestone");
            System.out.println("BOOSTED PICK PASS fast iron for digging and smeltable ore, diamond for coal, diamonds, cobblestone and obsidian");
        }finally{bot.getInventory().clearContent();bot.retire();}
        h.succeed();
    }

    @GameTest(maxTicks=290,skyAccess=true)
    public void silkSmelt(GameTestHelper h) {
        var world=h.getLevel();
        var camp=pad(h,158).offset(3,0,3);
        var ore=camp.west();
        var furnace=camp.east(2);
        world.setBlockAndUpdate(ore,Blocks.DEEPSLATE_IRON_ORE.defaultBlockState());
        world.setBlockAndUpdate(furnace,Blocks.FURNACE.defaultBlockState());
        var bot=new Avatar(world,"SilkSmelter",Vec3.atBottomCenterOf(camp),false);
        bot.join();
        var runner=new Runner(new Worker(bot));
        var inv=bot.getInventory();
        inv.setItem(0,boostedIronPick(world));inv.setSelectedSlot(0);
        inv.setItem(1,new ItemStack(Items.COAL));
        for(int i=2;i<36;i++)inv.setItem(i,new ItemStack(i<5?Items.STONE:Items.EMERALD,64));
        if(!bot.gameMode.destroyBlock(ore))h.fail("Could not mine Silk Touch ore");
        var drops=world.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new net.minecraft.world.phys.AABB(ore).inflate(1),e->e.isAlive() && e.getItem().is(Items.DEEPSLATE_IRON_ORE));
        if(drops.size()!=1 || drops.getFirst().getItem().getCount()!=1)h.fail("Expected one Silk Touch ore block");
        var drop=drops.getFirst();
        drop.setPickUpDelay(0);
        runner.bag.space.checkNearby();
        drop.playerTouch(bot);
        if(inv.countItem(Items.DEEPSLATE_IRON_ORE)!=1 || inv.countItem(Items.STONE)!=128)
            h.fail("Full backpack ignored dropped ore block");
        runner.fire.stations[0]=furnace;
        runner.fire.start(1);
        var tile=(net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity)world.getBlockEntity(furnace);
        if(tile==null || !tile.getItem(0).is(Items.DEEPSLATE_IRON_ORE) || !tile.getItem(1).is(Items.COAL))
            h.fail("Did not load the actual Silk Touch drop and fuel");
        h.runAfterDelay(225,()->{
            try {
                if(!tile.getItem(2).is(Items.IRON_INGOT) || !runner.fire.advance() || runner.fire.busy() ||
                        inv.countItem(Items.IRON_INGOT)!=1 || !tile.getItem(2).isEmpty() ||
                        inv.countItem(Items.DEEPSLATE_IRON_ORE)!=0 || inv.countItem(Items.COAL)!=0)
                    h.fail("Silk Touch ore did not yield exactly one real ingot");
                System.out.println("SILK SMELT PASS full pack, mined ore block, one furnace and one ingot");
            }finally{
                inv.clearContent();bot.retire();
                world.setBlockAndUpdate(furnace,Blocks.AIR.defaultBlockState());
            }
            h.succeed();
        });
    }

    @GameTest(maxTicks=290,skyAccess=true)
    public void saveSmelt(GameTestHelper h) {
        var level=h.getLevel();
        var camp=pad(h,119).offset(3,0,3);
        var furnace=camp.east(2);
        level.setBlockAndUpdate(furnace,Blocks.FURNACE.defaultBlockState());
        var host=huntRunner(level,"SaveHost",Vec3.atBottomCenterOf(camp.north(3)));
        var health=net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH;
        var speed=net.minecraft.world.effect.MobEffects.SPEED;
        net.minecraft.nbt.CompoundTag data;
        java.util.UUID id;
        try(var game=Session.start(83,host,Session.Mode.RUN,false,false,null)) {
            game.keepOnClose();
            var bot=game.a;
            id=bot.getUUID();
            bot.snapTo(Vec3.atBottomCenterOf(camp),0,0);bot.connection.resetPosition();
            bot.setOnGround(true);
            bot.getAttribute(health).setBaseValue(30);bot.setHealth(27);
            bot.addEffect(new net.minecraft.world.effect.MobEffectInstance(speed,460,1));
            game.first.combat.stance=Combat.Stance.COUNTER;
            game.runner.mark(5,"Raw iron");
            game.runner.goal(Runner.Goal.STOCK_WOOD,500);
            game.runner.fire.stations[0]=furnace;
            game.first.bag.give(new ItemStack(Items.RAW_IRON));
            game.first.bag.give(new ItemStack(Items.COAL));
            game.runner.fire.start(1);
            if(!game.runner.fire.busy() || game.first.bag.has(Items.RAW_IRON))h.fail("Smelt did not start");
            game.pause();
            data=game.saveSession().copy();
        }
        var loaded=Session.loadSession(host,data);
        loaded.keepOnClose();
        for(var actor:loaded.actors())((Avatar)actor).join();
        var bot=loaded.a;
        var effect=bot.getEffect(speed);
        if(!loaded.paused || loaded.mode!=Session.Mode.RUN || !id.equals(bot.getUUID()) ||
                bot.getMaxHealth()!=30 || bot.getHealth()!=27 || effect==null ||
                effect.getAmplifier()!=1 || effect.getDuration()!=460 ||
                loaded.first.combat.stance!=Combat.Stance.COUNTER || loaded.runner.best!=5 ||
                !loaded.runner.milestone.equals("Raw iron") || loaded.runner.goal()!=Runner.Goal.STOCK_WOOD ||
                !loaded.runner.fire.busy() || !furnace.equals(loaded.runner.fire.stations[0])) {
            loaded.close();host.getTextFilter().leave();
            h.fail("Lost saved attributes, effect, runner goal or smelting task");
        }
        // The real furnace cooks during the pause. Only the resumed job may collect its output.
        h.runAfterDelay(225,()->{
            try(loaded) {
                var tile=(net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity)level.getBlockEntity(furnace);
                if(tile==null || !tile.getItem(2).is(Items.IRON_INGOT) || tile.getItem(2).getCount()!=1 ||
                        loaded.first.bag.has(Items.IRON_INGOT) || loaded.first.bag.has(Items.RAW_IRON))
                    h.fail("Saved iron was lost or duplicated");
                loaded.pause();
                if(!loaded.tick() || loaded.runner.fire.busy() || loaded.first.bag.count(Items.IRON_INGOT)!=1 ||
                        !tile.getItem(2).isEmpty() || loaded.runner.fire.batches!=1)
                    h.fail("Restored runner did not finish the same furnace batch");
                System.out.println("SAVE SMELT PASS paused task, effect, attribute and one ingot");
            } finally {
                host.getTextFilter().leave();
                level.setBlockAndUpdate(furnace,Blocks.AIR.defaultBlockState());
            }
            h.succeed();
        });
    }

    @GameTest(maxTicks=1200,skyAccess=true)
    public void twin(GameTestHelper h) {
        var p=pad(h);
        Avatar bot=new Avatar(h.getLevel(),"Twin",Vec3.atBottomCenterOf(p.offset(2,0,2)),false);
        bot.join();Runner r=new Runner(new Worker(bot));
        for(var i:java.util.List.of(Items.STONE_PICKAXE,Items.STONE_SWORD,Items.CRAFTING_TABLE,Items.FLINT))
            r.bag.give(new ItemStack(i));
        r.bag.give(new ItemStack(Items.COBBLESTONE,16));
        r.bag.give(new ItemStack(Items.OAK_PLANKS,6));
        r.bag.give(new ItemStack(Items.COAL,2));
        r.bag.give(new ItemStack(Items.RAW_IRON,7));
        int[] concurrent={0};
        h.onEachTick(()->{
            if(bot.isRemoved())return;
            r.tick();
            int lit=0;int ores=0;
            for(var q:r.fire.stations)if(q!=null && h.getLevel().getBlockState(q).is(Blocks.FURNACE)){
               if(h.getLevel().getBlockState(q).getValue(net.minecraft.world.level.block.FurnaceBlock.LIT))lit++;
               var tile=(net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity)h.getLevel().getBlockEntity(q);
               ores+=tile.getItem(0).getCount();
            }
            if(lit==2 && ores==7)concurrent[0]++;

            if(r.best>=7){
                if(r.fire.parallel<1 || concurrent[0]<80 || r.fire.sideWork<1 || bot.tickCount>900 ||
                    !r.bag.has(Items.FLINT_AND_STEEL) || !r.bag.has(Items.BUCKET) || !r.bag.has(Items.IRON_PICKAXE) ||
                    r.bag.has(Items.IRON_INGOT) || r.bag.has(Items.RAW_IRON) || r.bag.has(Items.COAL) || r.bag.has(Items.COBBLESTONE))h.fail("incomplete parallel batch");
                System.out.println("TWIN PASS 7 raw to portal tools in "+bot.tickCount+" ticks with two real furnaces and "+r.fire.sideWork+" side tasks");
                bot.retire();h.succeed();
            }
        });
    }

    @GameTest(maxTicks=180,skyAccess=true)
    public void speedLedge(GameTestHelper h) {
        var world=h.getLevel();
        var start=h.absolutePos(new BlockPos(1,245,1));
        var bend=start.east(4);
        var goal=bend.south(3);
        for(int x=0;x<=4;x++)world.setBlockAndUpdate(start.east(x).below(),Blocks.DEEPSLATE.defaultBlockState());
        for(int z=1;z<=3;z++){
            world.setBlockAndUpdate(bend.south(z).below(),Blocks.DEEPSLATE.defaultBlockState());
            for(int y=0;y<3;y++)world.setBlockAndUpdate(bend.south(z).west().above(y),Blocks.DEEPSLATE.defaultBlockState());
        }
        var bot=new Avatar(world,"LedgeWalker",Vec3.atBottomCenterOf(start),false);
        bot.join();bot.setOnGround(true);
        var w=new Worker(bot);
        bot.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SPEED,240,9));
        int[] settled={0};
        h.onEachTick(()->{
            if(bot.isRemoved())return;
            if(h.getTick()%2==0){
                w.begin();
                w.nav.go(goal,.35);
            }
            if(bot.getY()<start.getY()-.1 || h.getTick()>160){
                bot.retire();h.fail("Speed X failed to round the ledge at "+bot.position()+" toward "+goal);return;
            }
            if(bot.onGround() && bot.position().distanceToSqr(Vec3.atBottomCenterOf(goal))<.16)settled[0]++;
            else settled[0]=0;
            if(settled[0]>=10){
                System.out.println("LEDGE PASS Speed X rounded a one-wide corner and settled after "+h.getTick()+" ticks");
                bot.retire();h.succeed();
            }
        });
    }

    @GameTest(maxTicks=150,skyAccess=true)
    public void sharedPackStall(GameTestHelper h) {
        var world=h.getLevel();
        var start=pad(h,196).offset(3,0,3);
        for(int y=0;y<3;y++)world.setBlockAndUpdate(start.east().above(y),Blocks.DEEPSLATE.defaultBlockState());
        var bot=new Avatar(world,"WallRunner",Vec3.atBottomCenterOf(start),false);
        var mate=new Avatar(world,"PackMate",Vec3.atBottomCenterOf(start.west(3)),false);
        bot.join();mate.join();
        bot.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SPEED,200,9));
        if(!new FullInventory().merge(java.util.List.of(bot,mate))) {
            bot.retire();mate.retire();h.fail("Could not link test inventories");return;
        }
        var worker=new Worker(bot);
        h.onEachTick(()->{
            if(bot.isRemoved())return;
            // Keep the controller pushing into the wall. Only the teammate makes progress.
            int count=1+(int)(h.getTick()%61);
            mate.getInventory().setItem(9,new ItemStack(Items.EMERALD,count));
            worker.begin();
            worker.action="Looking for obsidian";
            worker.recovery.check(null,true);
            boolean shared=bot.getInventory().countItem(Items.EMERALD)==count;
            if(!shared || worker.recovery.reroutes>0 || h.getTick()>=125) {
                bot.getInventory().clearContent();
                bot.retire();mate.retire();
                if(!shared)h.fail("Teammate's inventory change did not reach the runner");
                if(worker.recovery.reroutes==0)h.fail("Shared pickups kept resetting the blocked runner's watchdog");
                System.out.println("PACK STALL PASS rerouted through inventory churn after "+h.getTick()+" ticks");
                h.succeed();return;
            }
            Drive.look(bot,Vec3.atCenterOf(start.east()));
            Drive.steer(bot,new Vec3(1,0,0),1,false,false);
        });
    }

    @GameTest(maxTicks=240,skyAccess=true)
    public void uninterruptedObsidian(GameTestHelper h) {
        var world=h.getLevel();
        var pos=pad(h,207).offset(3,0,3);
        world.setBlockAndUpdate(pos,Blocks.OBSIDIAN.defaultBlockState());
        var bot=new Avatar(world,"SlowMiner",Vec3.atBottomCenterOf(pos.west(2)),false);
        bot.join();bot.setOnGround(true);
        var worker=new Worker(bot);
        worker.bag.inv.setItem(0,new ItemStack(Items.DIAMOND_PICKAXE));
        worker.bag.inv.setSelectedSlot(0);
        h.onEachTick(()->{
            if(bot.isRemoved())return;
            worker.begin();
            worker.action="Mining obsidian";
            boolean mining=!worker.recovery.check(null,true) && worker.hands.mine(pos);
            if(mining && worker.hands.mined==0 && h.getTick()<225)return;
            worker.hands.stop();
            bot.getInventory().clearContent();bot.retire();
            if(worker.recovery.reroutes!=0 || worker.hands.mined!=1 || !world.getBlockState(pos).isAir() || h.getTick()<100)
                h.fail("Slow obsidian break interrupted or skipped after "+h.getTick()+" ticks");
            System.out.println("SLOW MINING PASS uninterrupted obsidian break in "+h.getTick()+" ticks");
            h.succeed();
        });
    }

    @GameTest(maxTicks=350,skyAccess=true)
    public void strongholdWall(GameTestHelper h) {
        var world=h.getLevel();
        var camp=pad(h,240).offset(3,0,3);
        // Absolute depth matters. The far structure is outside loaded chunks.
        var start=camp.south(12).atY(Math.max(world.getMinY()+8,-36));
        var route=start.east(2200);
        // A sealed, one-wide passage. Only the two columns of deepslate can break.
        for(int x=-1;x<=16;x++)for(int z=-1;z<=1;z++)for(int y=-1;y<=3;y++){
            boolean shell=x==-1 || x==16 || z!=0 || y==-1 || y==3;
            var block=shell?Blocks.BEDROCK:x==3 || x==4?Blocks.DEEPSLATE:Blocks.AIR;
            world.setBlock(start.offset(x,y,z),block.defaultBlockState(),18);
        }
        var host=huntRunner(world,"RidgeHost",Vec3.atBottomCenterOf(camp.north(3)));
        var game=Session.start(99,host,Session.Mode.RUN,false,false,null);
        var runners=new java.util.ArrayList<Runner>();
        Runnable close=()->{
            for(var r:runners)r.w.hands.stop();
            game.close();host.getTextFilter().leave();
        };
        try {
            for(int i=0;i<3;i++)if(!game.team.add(Crew.Job.SPEEDRUNNER))h.fail("Could not assemble route team");
            game.supplies.set(SupplyLink.Mode.FULL);
            game.keepOnClose();
            game.first.bag.inv.setItem(0,boostedIronPick(world));
            game.first.bag.inv.setItem(1,new ItemStack(Items.BOW));
            game.first.bag.inv.setItem(2,new ItemStack(Items.ARROW,48));
            game.first.bag.inv.setItem(3,new ItemStack(Items.ENDER_EYE,12));
            var trip=new net.minecraft.nbt.CompoundTag();
            trip.putBoolean("Returned",true);
            TaskState.put(trip,"Route",route);
            for(var bot:game.actors()){
                bot.snapTo(Vec3.atBottomCenterOf(start),0,0);
                bot.connection.resetPosition();bot.setOnGround(true);
                bot.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SPEED,300,9));
                var r=bot==game.a?game.runner:new Runner(new Worker(bot));
                r.w.join(game.team);r.bag.link=game.supplies;
                r.bag.inv.setSelectedSlot(0);
                if(!bot.getMainHandItem().is(Items.IRON_PICKAXE))h.fail("Runner missing the shared enchanted pick");
                r.trip.loadTask(trip);runners.add(r);
            }
            if(runners.size()!=4)h.fail("Missing runners");
        }catch(RuntimeException|Error e){close.run();throw e;}
        int[] clear={0};
        h.onEachTick(()->{
            if(game.a.isRemoved())return;
            try {
                boolean beyond=true;
                for(var r:runners){
                    r.tick();
                    if(!r.bot.isAlive() || r.bot.getY()<start.getY()-.1)h.fail("Lost runner at "+r.bot.position());
                    if(r.bot.getX()<start.getX()+6 || r.best<14)beyond=false;
                }
                clear[0]=beyond?clear[0]+1:0;
                if(h.getTick()>=320)h.fail("Stronghold team stuck "+runners.stream().map(r->
                        r.bot.blockPosition().subtract(start).toShortString()+" "+r.w.action).toList());
                if(clear[0]<8)return;
                if(runners.stream().mapToInt(r->r.w.hands.mined).sum()<4)h.fail("Bypassed the sealed ridge");
            }catch(RuntimeException|Error e){close.run();throw e;}
            close.run();
            System.out.println("STRONGHOLD WALL PASS four stacked Speed X runners mined through deepslate in "+h.getTick()+" ticks");
            h.succeed();
        });
    }

    @GameTest(maxTicks=200,skyAccess=true)
    public void strongholdShelf(GameTestHelper h) {
        var world=h.getLevel();
        var start=h.absolutePos(new BlockPos(1,3,1)).atY(world.getMinY()+16);
        for(int x=-1;x<=35;x++)for(int y=-1;y<=3;y++)for(int z=-1;z<=1;z++)
            world.setBlock(start.offset(x,y,z),(y==-1?Blocks.DEEPSLATE:Blocks.AIR).defaultBlockState(),18);
        var bot=new Avatar(world,"ShelfRunner",Vec3.atBottomCenterOf(start),false);
        bot.join();
        var w=new Worker(bot);
        var journey=new StrongholdTravel();
        h.onEachTick(()->{
            if(bot.isRemoved())return;
            w.begin();journey.tick(w,start.east(2200));
            if(h.getTick()>=180 || bot.getY()<start.getY()-.1 || w.hands.mined>0){
                bot.retire();h.fail("Stopped on an open shelf or mined a safe floor");return;
            }
            if(bot.getX()<start.getX()+28)return;
            System.out.println("STRONGHOLD SHELF PASS advanced across three cave waypoints in "+h.getTick()+" ticks");
            bot.retire();h.succeed();
        });
    }
}
