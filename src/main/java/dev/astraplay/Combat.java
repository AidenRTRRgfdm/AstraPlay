package dev.astraplay;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** All hits use the game's normal reach, visibility and attack cooldown.
 * The session chooses the permitted opponent. No arbitrary player search. */
final class Combat {
    enum Stance { BALANCED, RUSH, COUNTER, FLANK, RETREAT }
    private final ServerPlayer bot;
    private final Bag bag;
    private final Navigator nav;
    private final int bias;
    private int side=1,turnAt,healAt,threatAt,blockUntil,shotAt,totemAt;
    private Vec3 arrowFrom;
    private EndCrystal hazard;
    private boolean bowDraw;
    private int critUntil;
    Gear gear;
    Hands hands;
    NetherBridge bridge;
    final Reads read=new Reads();
    int focusId=-1, contact, started;
    int hits, swings, lastSwing=-100, lastChange=-100;
    Stance stance=Stance.BALANCED;
    String action="Ready";
    Combat(ServerPlayer b,Bag items,Navigator path) {
        bot=b; bag=items; nav=path;
        bias=Math.floorMod(b.getUUID().hashCode(),53);
        if(bias%2==0)side=-1;
    }

    void release() {
        if (bot.isUsingItem() && (bot.getUseItem().is(Items.SHIELD) || bowDraw && bot.getUseItem().is(Items.BOW)))bot.stopUsingItem();
        bowDraw=false;
    }
    private void face(LivingEntity target) {
        Drive.look(bot,read.predict(target,1.1).add(0,target.getBbHeight()*0.65,0));
    }
    private boolean safe(Vec3 move) {
        var ahead=bot.position().add(move.normalize().scale(1.03));
        return Terrain.landing(bot.level(),BlockPos.containing(ahead.x,bot.getY()+.12,ahead.z),2)!=null;
    }

    private void threats(boolean shield) {
        if(bot.tickCount<threatAt)return;
        threatAt=bot.tickCount+4;
        if(shield)for(var arrow:bot.level().getEntitiesOfClass(AbstractArrow.class,bot.getBoundingBox().inflate(16),
                e->e.isAlive() && e.getOwner()!=bot && e.getDeltaMovement().lengthSqr()>.04)) {
            Vec3 v=arrow.getDeltaMovement(),d=bot.getBoundingBox().getCenter().subtract(arrow.position());
            double ticks=v.dot(d)/v.lengthSqr();
            if(ticks>0 && ticks<11 && d.subtract(v.scale(ticks)).lengthSqr()<3.4) {
                arrowFrom=arrow.position();blockUntil=bot.tickCount+Math.min(12,(int)Math.ceil(ticks)+1);break;
            }
        }
        hazard=null;double near=49;
        for(var c:bot.level().getEntitiesOfClass(EndCrystal.class,bot.getBoundingBox().inflate(7),e->e.isAlive())){
            double d=bot.distanceToSqr(c);
            if(d<near){near=d;hazard=c;}
        }
    }
    private void totem(boolean critical) {
        if(!critical || gear==null || gear.mode==Gear.Mode.MANUAL || bot.isUsingItem() || bot.tickCount<totemAt)return;
        var old=bot.getOffhandItem();
        if(!old.isEmpty() && (!(bot instanceof Avatar) || !old.is(Items.SHIELD) || Gear.locked(old)))return;
        totemAt=bot.tickCount+Reads.RETOTEM_TICKS;
        int i=bag.find(stack->stack.is(Items.TOTEM_OF_UNDYING) && !Gear.locked(stack) && stack.getCount()==1);
        if(i<0)return;
        bot.setItemSlot(EquipmentSlot.OFFHAND,bag.inv.removeItem(i,1));
        if(!old.isEmpty())bag.inv.setItem(i,old);
        bag.inv.setChanged();
    }

    private boolean recovery(double range,Vec3 toward,LivingEntity target) {
        boolean eating=bot.isUsingItem() && Bag.edible(bot.getUseItem());
        if(!eating && bot.getHealth()<=Reads.HEAL_AT && bot.tickCount>=healAt &&
            (range>4.7 || bot.getHealth()<Reads.EAT_ANYWAY) && !bot.hasEffect(MobEffects.REGENERATION)){
            healAt=bot.tickCount+15;
            release();
            if(!bot.isUsingItem() && (bag.equip(Items.GOLDEN_APPLE) ||
                    bot.getHealth()<Reads.FAST_HEAL && bag.equip(Items.ENCHANTED_GOLDEN_APPLE))) {
                bot.gameMode.useItem(bot,bot.level(),bot.getMainHandItem(),InteractionHand.MAIN_HAND);
                eating=bot.isUsingItem();
            } else if(range>6 && bot.getFoodData().getFoodLevel()<18)eating=bag.eat();
        }
        if(!eating)return false;
        face(target);
        Vec3 away=toward.reverse();
        if(safe(away))Drive.steer(bot,away,.8,false,false);
        action="Healing";return true;
    }

    // Long-range survival attacks are reserved for hostile mobs. This avoids stray
    // player projectiles in a shared world or a duel that has just ended.
    private boolean archery(LivingEntity target,double range) {
        if(!(target instanceof Mob && target instanceof net.minecraft.world.entity.monster.Enemy) ||
                range<(bowDraw?6.5:Reads.BOW_MIN) || range>31 || !bag.has(Items.BOW) || !bag.has(Items.ARROW))return false;
        Vec3 point=read.predict(target,range/2.8).add(0,target.getBbHeight()*.6+.025*Math.pow(range/2.87,2),0);
        if(!Terrain.clear(bot,point))return false;
        if(!bot.level().getEntitiesOfClass(Player.class,bot.getBoundingBox().expandTowards(point.subtract(bot.getEyePosition())).inflate(.7),
                p->p!=bot && p.isAlive() && !p.isSpectator()).isEmpty())return false;
        Drive.look(bot,point);
        if(bot.tickCount<shotAt)return true;
        if(!bowDraw) {
            release();
            if(bot.isUsingItem() || !bag.equip(Items.BOW))return false;
            bot.gameMode.useItem(bot,bot.level(),bot.getMainHandItem(),InteractionHand.MAIN_HAND);
            bowDraw=bot.isUsingItem();
        } else if(!bot.isUsingItem())bowDraw=false;
        else if(bot.getTicksUsingItem()>=20) {
            bot.releaseUsingItem();bowDraw=false;shotAt=bot.tickCount+5;
        }
        action="Bow • tracking";return true;
    }

    void fight(LivingEntity target) {
        int t=bot.tickCount;
        if(focusId!=target.getId()) {focusId=target.getId();started=contact=t;critUntil=0;}
        Vec3 toward=target.position().subtract(bot.position());
        double range=toward.horizontalDistance();
        boolean sight=bot.hasLineOfSight(target);
        boolean reach=sight && bot.isWithinEntityInteractionRange(target,0.0);
        boolean mobile=target instanceof Mob;
        boolean stale=t-contact>70;
        boolean close=mobile && t-contact>42 || !mobile && stale && ((t+bias)/47)%2==0;
        read.update(bot,target,range,this);
        Stance plan=stance==Stance.BALANCED?read.selected:stance;
        boolean shield=bot.getOffhandItem().is(Items.SHIELD) && !bot.getCooldowns().isOnCooldown(bot.getOffhandItem());
        threats(shield);
        boolean danger=hazard!=null && hazard.isAlive() && hazard.level()==bot.level() && bot.distanceToSqr(hazard)<36;
        totem(danger || bot.getHealth()<Reads.FAST_HEAL);
        shield=shield && bot.getOffhandItem().is(Items.SHIELD);
        if(danger) {
            Vec3 away=bot.position().subtract(hazard.position());
            Drive.look(bot,hazard.getBoundingBox().getCenter());
            if(safe(away))Drive.steer(bot,away,1,false,false);
            if(shield && !bot.isUsingItem())bot.startUsingItem(InteractionHand.OFF_HAND);
            action="Crystal • making space";return;
        }
        if(recovery(range,toward,target))return;
        if(shield && blockUntil>t && arrowFrom!=null) {
            if(bowDraw)release();
            Drive.look(bot,arrowFrom);
            if(!bot.isUsingItem())bot.startUsingItem(InteractionHand.OFF_HAND);
            action="Blocking an arrow";return;
        }
        if(hands!=null && range>3.2 && bot.level().getBlockState(bot.blockPosition()).is(Blocks.COBWEB)) {
            release();
            if(hands.mine(bot.blockPosition())){action="Clearing cobweb";return;}
        }
        if(sight && archery(target,range))return;
        if(bowDraw)release();
        if(read.smash && range<4) {
            release();face(target);
            Vec3 dodge=new Vec3(toward.z*side,0,-toward.x*side);
            if(!safe(dodge))dodge=dodge.reverse();
            if(safe(dodge))Drive.steer(bot,dodge,1,false,false);
            action="Mace • sidestepping";return;
        }
        if(!reach && target instanceof net.minecraft.world.entity.monster.Enemy &&
                bot.level().dimension()==net.minecraft.world.level.Level.NETHER) {
            // Spotting a blaze above a fence does not make the direct line
            // walkable. Keep the detour even when contact is overdue.
            release();
            if(bridge!=null && bridge.busy() && bridge.tryCross(target.blockPosition()) ||
                    !nav.approach(target.blockPosition(),1.9,target.getEyePosition(),hands) &&
                    bridge!=null && bridge.tryCross(target.blockPosition())) {
                action="Bridging to attack position";return;
            }
            action=hands!=null && hands.digging!=null?"Opening fortress passage":"Finding an attack position";
            return;
        }
        if (!sight || range>4.2 || !reach && (Math.abs(toward.y)>1.25 || close)) {
            release();
            action="Closing distance";
            Vec3 prediction=read.predict(target,Math.min(6,range*.65));
            BlockPos next=BlockPos.containing(prediction);
            boolean ok=nav.go(Terrain.stand(bot.level(),next)?next:target.blockPosition(),close?0.25:1.1);
            if((!ok || stale && range<6.5) && sight) {
                face(target);
                if(safe(toward))Drive.steer(bot,toward,0.87,true,bot.onGround() && (bot.horizontalCollision || toward.y>0.4));
                if(t%32==0)nav.reset();
            }
            return;
        }
        boolean guarding=target.isBlocking();
        boolean rushed=plan==Stance.RUSH || close || stale && t-contact>125 || read.punish() || target.getHealth()<Reads.FINISH;
        boolean counter=plan==Stance.COUNTER;
        boolean retreat=plan==Stance.RETREAT && !stale || target instanceof Creeper c && c.getSwellDir()>0 ||
                bot.getHealth()<Reads.FAST_HEAL && bot.hurtTime>6 && !rushed;
        boolean falling=!bot.onGround() && bot.fallDistance>1.5 && !bot.isInWater();
        boolean mace=falling && bag.has(Items.MACE) && !guarding;
        if(!bot.isUsingItem() && (mace || t-lastChange>28 || lastSwing>=lastChange && t-lastChange>=6)) {
            var prev=bot.getMainHandItem().getItem();
            if(mace)bag.equip(Items.MACE);
            else bag.combatItem(guarding || read.favorsAxe());
            if(prev!=bot.getMainHandItem().getItem())lastChange=t;
        }
        float charge=bot.getAttackStrengthScale(.5f);
        boolean prepared=charge>=(rushed?Reads.ATTACK:critUntil>=t?Reads.CRIT_CHARGE:.975) && t-lastChange>=2;
        boolean cover=shield && !prepared && !rushed && t-lastSwing>=1 && (counter || charge<.79f) && range<3.9;
        if(cover && !bot.isUsingItem())bot.startUsingItem(InteractionHand.OFF_HAND);
        if(!cover)release();
        if(t>=turnAt) {
            if(!read.weave() || bot.hurtTime>0 || t%3!=0)side=-side;
            turnAt=t+(int)Math.ceil(1/Reads.SIDE_SWITCH)+(plan==Stance.FLANK?14:6)+bias%5;
        }
        boolean reset=t-lastSwing<=Reads.RESET_TICKS && !rushed && range<Reads.ENGAGE;
        double desired=retreat?5.6:reset?Reads.RETREAT_UNTIL:counter?2.75:rushed?1.64:prepared?2.28:Reads.SPACING-.43;
        double advance=Math.clamp((range-desired)*1.75,-.9,1);
        double strafe=(plan==Stance.FLANK?.92:rushed?.23:.54)*side;
        if(range>3.2 && !retreat)strafe*=.28;
        Vec3 steer=new Vec3(toward.x*advance+toward.z*strafe,0,toward.z*advance-toward.x*strafe);
        if(!safe(steer)){side=-side;steer=toward;}
        face(target);
        boolean jump=bot.onGround() && !cover && !retreat && range<Reads.CRIT_RANGE+.95 && charge>.32 && charge<Reads.CRIT_WINDOW
            && Math.floorMod(swings+bias,4)<4*Reads.CRIT_CHANCE && !guarding && !bot.isInWater();
        if(jump)critUntil=t+8;
        if(safe(steer))Drive.steer(bot,steer,cover?.22:Math.min(1,Math.hypot(advance,strafe)),
            range>3.05 && !retreat && !reset && critUntil<t,jump || bot.horizontalCollision);
        action=retreat?"Disengaging":cover?"Blocking":reset?"Resetting spacing":plan==Stance.FLANK?"Flanking":"Strafing";
        boolean rising=t<critUntil && !bot.onGround() && bot.fallDistance<=0;
        if(reach && prepared && !rising && !bot.isUsingItem() && (!retreat || target instanceof Creeper)) {
            float hp=target.getHealth();
            bot.attack(target);bot.swing(InteractionHand.MAIN_HAND,!(bot instanceof Avatar));
            bot.resetAttackStrengthTicker();
            if(target.getHealth()<hp){hits++;contact=t;}
            swings++;lastSwing=t;
            action=mace?"Mace • falling hit":guarding?"Countering shield":bot.fallDistance>0?"Falling hit":"Attacking";
        }
    }
}
