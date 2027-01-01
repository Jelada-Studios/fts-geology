// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.registry.ModEntities;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * A body's shape in ash, where a pyroclastic current caught it (AshCasts): the creature or player it was, lying as it
 * fell, all grey. At Pompeii and Herculaneum the surge's heat killed in moments and its ash buried the dead where they
 * lay; the bodies rotted away in the hardened ash and left their shapes hollow in it, which Giuseppe Fiorelli filled with
 * plaster from 1863. Here the shape stands on the ground at once.
 *
 * <p>The cast keeps only the kind of what it was and a little of its look (a villager's clothes, a baby's size, a
 * sheep's colour), never its inventory or mind; the client draws that kind's own model with the ash's grain and colour
 * (client.AshCastRenderer). It does not move once it lies still, never despawns, does not burn, and crumbles to ash when
 * struck.</p>
 */
public class AshCast extends Entity {

    private static final EntityDataAccessor<String> KIND = SynchedEntityData.defineId(AshCast.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<CompoundTag> LOOK = SynchedEntityData.defineId(AshCast.class, EntityDataSerializers.COMPOUND_TAG);

    /** The body the client draws, made there from the kind and look (client.AshCastRenderer); never set on a server. */
    public Object clientBody;

    public AshCast(EntityType<? extends AshCast> type, Level level) {
        super(type, level);
    }

    /** The cast of a body that has just died here. */
    public static AshCast of(ServerLevel level, LivingEntity dead) {
        AshCast cast = new AshCast(ModEntities.ASH_CAST.get(), level);
        cast.moveTo(dead.getX(), dead.getY(), dead.getZ(), dead.getYRot(), 0);
        cast.entityData.set(KIND, dead instanceof Player ? "minecraft:player"
                : EntityType.getKey(dead.getType()).toString());
        cast.entityData.set(LOOK, look(dead));
        cast.refreshDimensions();
        return cast;
    }

    /**
     * The keys of a body's saved data a cast keeps for its look: its size, age and colouring, a villager's clothes,
     * its armour's shape. Everything else (its mind, goods, other mods' data) stays behind: the look goes to every
     * client in sight.
     */
    private static final String[] LOOKS = {"Age", "IsBaby", "VillagerData", "Color", "Sheared", "Variant", "variant",
            "Type", "Size", "Saddle", "ArmorItems", "CollarColor", "RabbitType", "CatType", "Pattern", "Profession",
            "ChestedHorse", "Strength", "Sitting", "PuffState"};

    /** A little of a body's look (see {@link #LOOKS}); a player only its name. */
    static CompoundTag look(LivingEntity dead) {
        CompoundTag tag = new CompoundTag();
        if (dead instanceof Player p) {
            tag.putString("Name", p.getGameProfile().getName());
            return tag;
        }
        CompoundTag all = new CompoundTag();
        try {
            dead.saveWithoutId(all);
        } catch (RuntimeException e) {
            return tag;
        }
        for (String k : LOOKS) {
            if (all.contains(k)) tag.put(k, all.get(k));
        }
        return tag.sizeInBytes() > 2048 ? new CompoundTag() : tag;
    }

    /** What the cast was, as its entity type's name ("minecraft:villager", "minecraft:player"). */
    public String kind() {
        return entityData.get(KIND);
    }

    /** A little of its look, for the client's body. */
    public CompoundTag lookTag() {
        return entityData.get(LOOK);
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(KIND, "");
        entityData.define(LOOK, new CompoundTag());
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (KIND.equals(key)) {
            refreshDimensions();
            clientBody = null;
        } else if (LOOK.equals(key)) {
            clientBody = null;
        }
    }

    /** A box round the body lying down: as long as it was tall, as high as it was wide. */
    @Override
    public EntityDimensions getDimensions(Pose pose) {
        EntityType<?> type = EntityType.byString(kind()).orElse(null);
        if (type == null) return super.getDimensions(pose);
        EntityDimensions d = type.getDimensions();
        float w = Math.max(d.width, Math.min(2.5f, d.height * 0.9f));
        float h = Math.max(0.3f, Math.min(d.width, d.height) * 0.8f);
        return EntityDimensions.fixed(w, h);
    }

    @Override
    public void tick() {
        // It falls to the ground and then lies still: once down, nothing is asked of it a tick (not even the water and
        // fire every entity is looked over for), so a town of the dead costs the server next to nothing.
        if (onGround() && tickCount > 2) {
            // Now and then a look under it: ground that founders (the caldera's collapse) or a crater lets it fall.
            if (tickCount % 40 != 0 || !level().getBlockState(blockPosition().below()).canBeReplaced()) return;
            setOnGround(false);
        }
        super.tick();
        Vec3 v = getDeltaMovement().add(0, -0.04, 0);
        move(MoverType.SELF, v);
        setDeltaMovement(onGround() ? Vec3.ZERO : v.scale(0.98));
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean isPushedByFluid() {
        return false;
    }

    @Override
    public boolean displayFireAnimation() {
        return false;
    }

    /** Struck, it crumbles to the ash it is made of; fire and lava only bake it harder. */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (isInvulnerableTo(source) || source.is(DamageTypeTags.IS_FIRE)) return false;
        // Nor the eruption's own blasts and bombs, which have no one behind them; a player's TNT does.
        if (source.is(DamageTypeTags.IS_EXPLOSION) && source.getEntity() == null) return false;
        if (level() instanceof ServerLevel level && !isRemoved()) {
            var ash = ModBlocks.VOLCANIC_ASH.get().defaultBlockState();
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ash), getX(), getY() + getBbHeight() / 2, getZ(),
                    24, getBbWidth() / 3, getBbHeight() / 3, getBbWidth() / 3, 0.05);
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.SAND_BREAK, SoundSource.BLOCKS, 1.0f, 0.8f);
            int count = Math.max(1, Math.min(4, Math.round(getBbWidth() * getBbHeight() * 3)));
            spawnAtLocation(new ItemStack(com.jeladastudios.ftsgeology.registry.ModItems.VOLCANIC_ASH.get(), count));
            discard();
        }
        return true;
    }

    @Override
    public net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getAddEntityPacket() {
        return new net.minecraft.network.protocol.game.ClientboundAddEntityPacket(this);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(KIND, tag.getString("Of"));
        entityData.set(LOOK, tag.getCompound("Look"));
        refreshDimensions();
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putString("Of", kind());
        tag.put("Look", lookTag());
    }
}
