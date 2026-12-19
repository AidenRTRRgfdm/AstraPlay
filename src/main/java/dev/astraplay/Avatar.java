package dev.astraplay;

import io.netty.channel.ChannelFutureListener;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** A server-simulated player. No real account, login, remote socket or client input. */
final class Avatar extends ServerPlayer {
    FullInventory shared;
    @Override public ItemStack getMainHandItem() {
        var held=super.getMainHandItem();
        return shared!=null && shared.broken(this,held)?ItemStack.EMPTY:held;
    }
    void bind(FullInventory pack,net.minecraft.core.NonNullList<net.minecraft.world.item.ItemStack> items,
              java.util.EnumMap<net.minecraft.world.entity.EquipmentSlot,net.minecraft.world.item.ItemStack> worn) {
        stopUsingItem();
        ((FullInventory.Storage)getInventory()).astraplay$storage(items);
        ((FullInventory.Equipment)equipment).astraplay$equipment(worn);
        shared=pack;
        getInventory().setChanged();
    }
    final boolean practice;
    final CreatorSkins.Appearance appearance;

    @Override public net.minecraft.network.chat.Component getTabListDisplayName() {
        return appearance==null || appearance.creator().isEmpty()?super.getTabListDisplayName():
                net.minecraft.network.chat.Component.literal("[BOT] "+appearance.creator());
    }
    boolean helper;
    // Short no-shove windows for crowded crossings and narrow passages.
    private int crossingUntil=-1;
    private boolean endQueue;
    void crossing(){crossingUntil=tickCount+6;}
    void leavingPlatform(){endQueue=true;crossing();}
    private void checkExit(){
        if(!endQueue || tickCount<crossingUntil-1)return;
        // Followers can catch the builder on the last tile. Restore collision
        // only after the local crowd actually thins, even on a narrow shore.
        if(level().dimension()!=Level.END ||
                level().getEntitiesOfClass(Avatar.class,getBoundingBox().inflate(1.2,.4,1.2),
                        other->other!=this && other.isAlive()).size()<6)endQueue=false;
        else crossing();
    }
    // Arrival can precede the first AI tick. Exclude both directions of
    // collision, including the server cramming pass, before it runs.
    private boolean inTransit(){return tickCount<=crossingUntil || EndLanding.arriving(this);}
    @Override public boolean isPushable(){return !inTransit() && super.isPushable();}
    @Override protected void pushEntities(){if(!inTransit())super.pushEntities();}
    private static final TicketType LOCAL = new TicketType(48L, TicketType.FLAG_LOADING |
            TicketType.FLAG_SIMULATION | TicketType.FLAG_KEEP_DIMENSION_ACTIVE | TicketType.FLAG_CAN_EXPIRE_IF_UNLOADED);
    static void loadCamp(ServerLevel world,net.minecraft.core.BlockPos camp) {
        world.getChunkSource().addTicketWithRadius(LOCAL,new net.minecraft.world.level.ChunkPos(camp),3);
    }
    private long lastChunk=Long.MIN_VALUE;
    private ServerLevel lastLevel;
    // Retain normal monster spawning in the Nether for the main runner.
    boolean limited(){return practice || helper || level().dimension()!=Level.NETHER;}
    @Override public int requestedViewDistance(){return 2;}
    // No locator UI exists on a synthetic connection. Keep bots out of the vanilla
    // waypoint graph, including during rapid movement and group replacement.
    @Override public boolean isTransmittingWaypoint(){return false;}
    @Override public boolean isReceivingWaypoints(){return false;}
    private void keepNear() {
        if(!limited())return;
        long chunk=chunkPosition().toLong();
        if(chunk!=lastChunk || lastLevel!=level() || tickCount%18==0) {
            lastChunk=chunk;lastLevel=level();
            level().getChunkSource().addTicketWithRadius(LOCAL,chunkPosition(),helper || practice?3:5);
        }
    }
    private boolean retired;
    // Record only items this avatar actually dropped on death or dismissal.
    // Its successor has to reach them before they burn or another player takes them.
    final java.util.Set<Integer> leftBehind=new java.util.HashSet<>();
    @Override public net.minecraft.world.entity.item.ItemEntity drop(net.minecraft.world.item.ItemStack item,
            boolean scatter, boolean trace) {
        var drop=super.drop(item,scatter,trace);
        if(drop!=null && !practice && (retired || !isAlive()))leftBehind.add(drop.getId());
        return drop;
    }
    int pickups;
    java.util.function.Consumer<net.minecraft.world.entity.item.ItemEntity> onCollect;
    @Override public void onItemPickup(net.minecraft.world.entity.item.ItemEntity item) {
        super.onItemPickup(item);
        pickups++;
        if(helper && onCollect!=null)onCollect.accept(item);
    }
    private Vec3 knockback;

    Avatar(ServerLevel world, String label, Vec3 location, boolean practice) {
        this(world,CreatorSkins.appearance(label,1,CreatorSkins.OFF,0),location,practice);
    }
    Avatar(ServerLevel world, CreatorSkins.Appearance look, Vec3 location, boolean practice) {
        super(world.getServer(),world,look.profile(),ClientInformation.createDefault());
        this.appearance=look;
        this.practice = practice;
        addTag("astraplay");
        new ServerGamePacketListenerImpl(world.getServer(), new net.minecraft.network.Connection(PacketFlow.SERVERBOUND), this,
                CommonListenerCookie.createInitial(getGameProfile(), false)) {
            @Override public void send(Packet<?> packet, ChannelFutureListener listener) {
                // Vanilla hands player knockback to the client and then rolls its own copy back.
                if (packet instanceof ClientboundSetEntityMotionPacket p && p.getId() == Avatar.this.getId())
                    knockback = p.getMovement();
            }
            @Override public boolean hasClientLoaded() { return true; }
        };
        getAttribute(Attributes.WAYPOINT_RECEIVE_RANGE).setBaseValue(0);
        getAttribute(Attributes.WAYPOINT_TRANSMIT_RANGE).setBaseValue(0);
        snapTo(location, 0, 0);
        gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        setHealth(getMaxHealth());
        setSpeed(0.1f);
        setDeltaMovement(Vec3.ZERO);
    }

    private boolean landing;
    void creative(boolean enable) {
        if(!setGameMode(enable?GameType.CREATIVE:GameType.SURVIVAL))return;
        // Turning flight off during a build must not kill the builder on its first landing.
        landing=!enable && !onGround();
        resetFallDistance();
    }

    // Preserve vanilla item components, armor, XP, effects, attributes and movement.
    // Vehicles remain world entities and are never spawned from a player snapshot.
    CompoundTag saveBot(boolean packSaved) {
        var problems=new ProblemReporter.Collector();
        var out=TagValueOutput.createWithContext(problems,level().registryAccess());
        saveWithoutId(out);
        var state=out.buildResult();
        if(!problems.isEmpty())throw new IllegalStateException("Saving bot: "+problems.getReport());
        if(packSaved){
            state.put("Inventory",new net.minecraft.nbt.ListTag());
            state.remove("equipment");
        }
        state.remove("RootVehicle");
        state.remove("Passengers");
        var tag=new CompoundTag();
        tag.put("player",state);
        if(landing)tag.putBoolean("landing",true);
        tag.put("look",CreatorSkins.saveAppearance(appearance));
        tag.store("world",Level.RESOURCE_KEY_CODEC,level().dimension());
        tag.store("position",Vec3.CODEC,position());
        return tag;
    }

    static Avatar loadBot(MinecraftServer server,CompoundTag tag,boolean practice) {
        var level=tag.read("world",Level.RESOURCE_KEY_CODEC).map(server::getLevel).orElseThrow();
        var pos=tag.read("position",Vec3.CODEC).orElseThrow();
        if(!Double.isFinite(pos.lengthSqr()) || Math.abs(pos.x)>30000000 || Math.abs(pos.z)>30000000 ||
                Math.abs(pos.y)>20000000)throw new IllegalArgumentException("Invalid bot position");
        var look=CreatorSkins.loadAppearance(server,tag.getCompoundOrEmpty("look"));
        var bot=new Avatar(level,look,pos,practice);
        var state=tag.getCompound("player").orElseThrow();
        var problems=new ProblemReporter.Collector();
        bot.load(TagValueInput.create(problems,level.registryAccess(),state));
        if(!problems.isEmpty())throw new IllegalStateException("Loading bot: "+problems.getReport());
        if(!look.profile().id().equals(bot.getUUID()) || !bot.isAlive() || !Float.isFinite(bot.getHealth()))
            throw new IllegalArgumentException("Invalid bot player data");
        bot.addTag("astraplay");
        bot.landing=tag.getBooleanOr("landing",false) && !bot.isCreative();
        bot.snapTo(pos,bot.getYRot(),bot.getXRot());
        bot.connection.resetPosition();
        return bot;
    }

    void join() {
        ServerLevel w = level();
        if (w.getEntity(getUUID()) != null || w.getServer().getPlayerList().getPlayer(getUUID()) != null)
            throw new IllegalStateException("Player ID already present");
        w.getServer().getPlayerList().broadcastAll(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(this)));
        keepNear();
        w.addNewPlayer(this);
        initInventoryMenu();
    }

    private boolean saved;
    void keepInventoryOnClose(){saved=true;}

    void retire() {
        if (retired) return;
        retired = true;onCollect=null;
        if(shared!=null)shared.leave(this);
        stopUsingItem();
        stopRiding();
        if (practice) {
            for(int i=0;i<getInventory().getContainerSize();i++)
                if (Bag.isPractice(getInventory().getItem(i))) getInventory().removeItemNoUpdate(i);
        }
        if (!saved && !isRemoved()) getInventory().dropAll();
        if (!isRemoved()) level().removePlayerImmediately(this, Entity.RemovalReason.DISCARDED);
        level().getServer().getPlayerList().broadcastAll(new ClientboundPlayerInfoRemovePacket(List.of(getUUID())));
        getTextFilter().leave();
    }

    @Override public boolean isClientAuthoritative() { return false; }
    @Override public void tick() {
        checkExit();
        if(landing){
            resetFallDistance();
            if(onGround() || isInWater() || isPassenger() || isCreative())landing=false;
        }
        if (knockback != null) {
            setDeltaMovement(knockback);
            knockback = null;
        }
        super.tick();
        Vec3 start = position();
        ServerLevel before = level();
        doTick();
        if (isRemoved()) return;
        if (isChangingDimension()) hasChangedDimension();
        Vec3 move = before == level() ? position().subtract(start) : Vec3.ZERO;
        setKnownMovement(move);
        if (move.lengthSqr() < 16) checkMovementStatistics(move.x, move.y, move.z);
        keepNear();
        // move() traverses the entire tracking list. The chunk map only needs a refresh
        // on a section crossing, on arrival, and occasionally for tracking changes.
        if (tickCount<2 || before!=level() || !SectionPos.of(this).equals(getLastSectionPos()) || tickCount%24==getId()%24)
            level().getChunkSource().move(this);
        connection.resetPosition();
    }

    @Override protected void dropAllDeathLoot(ServerLevel level, DamageSource source) {
        if(shared!=null)shared.leave(this);
        if (!practice) super.dropAllDeathLoot(level, source);
    }

    void idle() {
        xxa = zza = 0;
        setJumping(isInWater() || isInLava());
        setSprinting(false);
        setShiftKeyDown(false);
    }

    void look(Vec3 target) {
        Vec3 delta = target.subtract(getEyePosition());
        if (delta.horizontalDistanceSqr() > 1e-6) {
            float yaw = (float)Math.toDegrees(Math.atan2(-delta.x, delta.z));
            setYRot(yaw);
            setYHeadRot(yaw);
        }
        setXRot((float)-Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance())));
    }

    void steer(Vec3 direction, double power, boolean sprint, boolean jump) {
        double length = direction.horizontalDistance();
        if (length < 0.0001) return;
        double yaw = Math.toRadians(getYRot());
        double scale = power / length;
        xxa = (float)((direction.x * Math.cos(yaw) + direction.z * Math.sin(yaw)) * scale);
        zza = (float)((direction.z * Math.cos(yaw) - direction.x * Math.sin(yaw)) * scale);
        setSprinting(sprint && zza > 0.72 && getFoodData().getFoodLevel() > 6 && !isUsingItem());
        setJumping(jump || isInWater() || isInLava());
    }
}
