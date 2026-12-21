package com.starwings.swordnurture.component;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.util.Uuids;
import net.minecraft.util.math.MathHelper;

import java.util.List;
import java.util.UUID;

public record SwordNurtureData(
        UUID swordId,
        UUID ownerUuid,
        String ownerName,
        int realm,
        int cultivation,
        int spiritEnergy,
        String temperament,
        List<String> arts,
        boolean elementActive,
        long overdraftUntilMs
) {
    public SwordNurtureData(
            UUID swordId,
            UUID ownerUuid,
            String ownerName,
            int realm,
            int cultivation,
            int spiritEnergy,
            String temperament,
            List<String> arts
    ) {
        this(swordId, ownerUuid, ownerName, realm, cultivation, spiritEnergy, temperament, arts, false, 0L);
    }

    public SwordNurtureData(
            UUID swordId,
            UUID ownerUuid,
            String ownerName,
            int realm,
            int cultivation,
            int spiritEnergy,
            String temperament,
            List<String> arts,
            boolean elementActive
    ) {
        this(swordId, ownerUuid, ownerName, realm, cultivation, spiritEnergy, temperament, arts, elementActive, 0L);
    }

    public static final Codec<SwordNurtureData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Uuids.CODEC.fieldOf("sword_id").forGetter(SwordNurtureData::swordId),
            Uuids.CODEC.fieldOf("owner_uuid").forGetter(SwordNurtureData::ownerUuid),
            Codec.STRING.fieldOf("owner_name").forGetter(SwordNurtureData::ownerName),
            Codec.INT.fieldOf("realm").forGetter(SwordNurtureData::realm),
            Codec.INT.fieldOf("cultivation").forGetter(SwordNurtureData::cultivation),
            Codec.INT.fieldOf("spirit_energy").forGetter(SwordNurtureData::spiritEnergy),
            Codec.STRING.fieldOf("temperament").forGetter(SwordNurtureData::temperament),
            Codec.STRING.listOf().fieldOf("arts").forGetter(SwordNurtureData::arts),
            Codec.BOOL.optionalFieldOf("element_active", false).forGetter(SwordNurtureData::elementActive),
            Codec.LONG.optionalFieldOf("overdraft_until_ms", 0L).forGetter(SwordNurtureData::overdraftUntilMs)
    ).apply(instance, SwordNurtureData::new));

    public static final PacketCodec<RegistryByteBuf, SwordNurtureData> PACKET_CODEC = PacketCodec.of(
            (value, buf) -> {
                Uuids.PACKET_CODEC.encode(buf, value.swordId());
                Uuids.PACKET_CODEC.encode(buf, value.ownerUuid());
                PacketCodecs.STRING.encode(buf, value.ownerName());
                PacketCodecs.VAR_INT.encode(buf, value.realm());
                PacketCodecs.VAR_INT.encode(buf, value.cultivation());
                PacketCodecs.VAR_INT.encode(buf, value.spiritEnergy());
                PacketCodecs.STRING.encode(buf, value.temperament());
                PacketCodecs.STRING.collect(PacketCodecs.toList()).encode(buf, value.arts());
                PacketCodecs.BOOL.encode(buf, value.elementActive());
                PacketCodecs.VAR_LONG.encode(buf, value.overdraftUntilMs());
            },
            buf -> new SwordNurtureData(
                    Uuids.PACKET_CODEC.decode(buf),
                    Uuids.PACKET_CODEC.decode(buf),
                    PacketCodecs.STRING.decode(buf),
                    PacketCodecs.VAR_INT.decode(buf),
                    PacketCodecs.VAR_INT.decode(buf),
                    PacketCodecs.VAR_INT.decode(buf),
                    PacketCodecs.STRING.decode(buf),
                    PacketCodecs.STRING.collect(PacketCodecs.toList()).decode(buf),
                    PacketCodecs.BOOL.decode(buf),
                    PacketCodecs.VAR_LONG.decode(buf)
            )
    );

    public static SwordNurtureData createBloodBound(PlayerEntity owner) {
        return new SwordNurtureData(
                UUID.randomUUID(),
                owner.getUuid(),
                owner.getName().getString(),
                SwordRealm.MORTAL.getLevel(),
                0,
                0,
                "",
                List.of()
        );
    }

    public boolean isAwakened() {
        return this.realm >= SwordRealm.AWAKENED.getLevel();
    }

    public boolean isOwnedBy(PlayerEntity player) {
        return this.ownerUuid.equals(player.getUuid());
    }

    public int getEffectiveMaxSpiritEnergy() {
        int base = SwordRealm.byLevel(this.realm).getMaxSpiritEnergy();
        if (this.arts.contains(SwordArt.CLEAR_INTENT.getId())) {
            return Math.round(base * 1.35f);
        }
        return base;
    }

    public SwordNurtureData awaken(String randomTemperament, int initialQi) {
        SwordRealm awakened = SwordRealm.AWAKENED;
        int maxEnergy = awakened.getMaxSpiritEnergy();
        if (this.arts.contains(SwordArt.CLEAR_INTENT.getId())) {
            maxEnergy = Math.round(maxEnergy * 1.35f);
        }
        return new SwordNurtureData(
                this.swordId,
                this.ownerUuid,
                this.ownerName,
                awakened.getLevel(),
                Math.min(awakened.getMaxCultivation(), initialQi),
                Math.min(maxEnergy, initialQi),
                randomTemperament,
                this.arts
        );
    }

    public boolean isSpiritOverdrafted() {
        return this.overdraftUntilMs > System.currentTimeMillis();
    }

    public double getOverdraftRemainingSeconds() {
        long rem = this.overdraftUntilMs - System.currentTimeMillis();
        return rem > 0L ? rem / 1000.0 : 0.0;
    }

    public SwordNurtureData withSpiritOverdraft(long durationMs) {
        long until = durationMs > 0L ? System.currentTimeMillis() + durationMs : 0L;
        return new SwordNurtureData(
                this.swordId,
                this.ownerUuid,
                this.ownerName,
                this.realm,
                this.cultivation,
                0,
                this.temperament,
                this.arts,
                false,
                until
        );
    }

    public SwordNurtureData withAddedQi(int amount) {
        if (!isAwakened() || amount <= 0) {
            return this;
        }
        SwordRealm currentRealm = SwordRealm.byLevel(this.realm);
        int nextCultivation = Math.min(currentRealm.getMaxCultivation(), this.cultivation + amount);
        boolean overdraft = isSpiritOverdrafted();
        int nextEnergy = overdraft ? 0 : Math.min(getEffectiveMaxSpiritEnergy(), this.spiritEnergy + amount);
        long nextOverdraft = overdraft ? this.overdraftUntilMs : 0L;
        return new SwordNurtureData(
                this.swordId,
                this.ownerUuid,
                this.ownerName,
                this.realm,
                nextCultivation,
                nextEnergy,
                this.temperament,
                this.arts,
                overdraft ? false : this.elementActive,
                nextOverdraft
        );
    }

    public SwordNurtureData withAddedSpiritEnergy(int delta) {
        if (!isAwakened() || delta == 0) {
            return this;
        }
        if (isSpiritOverdrafted()) {
            if (this.spiritEnergy == 0 && !this.elementActive) {
                return this;
            }
            return new SwordNurtureData(
                    this.swordId,
                    this.ownerUuid,
                    this.ownerName,
                    this.realm,
                    this.cultivation,
                    0,
                    this.temperament,
                    this.arts,
                    false,
                    this.overdraftUntilMs
            );
        }
        int maxEnergy = getEffectiveMaxSpiritEnergy();
        int nextEnergy = MathHelper.clamp(this.spiritEnergy + delta, 0, maxEnergy);
        if (nextEnergy == this.spiritEnergy && this.overdraftUntilMs == 0L) {
            return this;
        }
        boolean nextActive = nextEnergy > 0 && this.elementActive;
        return new SwordNurtureData(
                this.swordId,
                this.ownerUuid,
                this.ownerName,
                this.realm,
                this.cultivation,
                nextEnergy,
                this.temperament,
                this.arts,
                nextActive,
                0L
        );
    }

    public SwordNurtureData withElementActive(boolean active) {
        boolean overdraft = isSpiritOverdrafted();
        boolean nextActive = !overdraft && active && isAwakened() && this.spiritEnergy > 0 && SwordArt.getSwordElement(this) != null;
        if (nextActive == this.elementActive) {
            return this;
        }
        return new SwordNurtureData(
                this.swordId,
                this.ownerUuid,
                this.ownerName,
                this.realm,
                this.cultivation,
                overdraft ? 0 : this.spiritEnergy,
                this.temperament,
                this.arts,
                nextActive,
                overdraft ? this.overdraftUntilMs : 0L
        );
    }

    public SwordNurtureData advanceRealmWithArt(String artId) {
        int nextLevel = Math.min(SwordRealm.SWORD_IMMORTAL.getLevel(), this.realm + 1);
        SwordRealm nextRealm = SwordRealm.byLevel(nextLevel);
        List<String> updatedArts = new java.util.ArrayList<>(this.arts);
        if (artId != null && !artId.isEmpty() && !updatedArts.contains(artId)) {
            updatedArts.add(artId);
        }
        int nextMaxEnergy = nextRealm.getMaxSpiritEnergy();
        if (updatedArts.contains(SwordArt.CLEAR_INTENT.getId())) {
            nextMaxEnergy = Math.round(nextMaxEnergy * 1.35f);
        }
        return new SwordNurtureData(
                this.swordId,
                this.ownerUuid,
                this.ownerName,
                nextLevel,
                this.cultivation,
                nextMaxEnergy, // 突破回满新境界灵力（含剑意通明扩容）并解除透支
                this.temperament,
                List.copyOf(updatedArts),
                false,
                0L
        );
    }

    public SwordNurtureData withAddedArt(String artId) {
        if (artId == null || artId.isEmpty() || this.arts.contains(artId)) {
            return this;
        }
        List<String> updatedArts = new java.util.ArrayList<>(this.arts);
        updatedArts.add(artId);
        int nextMaxEnergy = SwordRealm.byLevel(this.realm).getMaxSpiritEnergy();
        if (updatedArts.contains(SwordArt.CLEAR_INTENT.getId())) {
            nextMaxEnergy = Math.round(nextMaxEnergy * 1.35f);
        }
        return new SwordNurtureData(
                this.swordId,
                this.ownerUuid,
                this.ownerName,
                this.realm,
                this.cultivation,
                Math.min(nextMaxEnergy, this.spiritEnergy),
                this.temperament,
                List.copyOf(updatedArts),
                this.elementActive,
                this.overdraftUntilMs
        );
    }

    public SwordNurtureData withRemovedLastArt() {
        if (this.arts.isEmpty()) {
            return this;
        }
        List<String> updatedArts = new java.util.ArrayList<>(this.arts);
        String removed = updatedArts.remove(updatedArts.size() - 1);
        SwordArt removedArt = SwordArt.byId(removed);
        boolean nextElemActive = this.elementActive && (removedArt == null || !SwordArt.isFiveElement(removedArt.getCategory()));
        int nextMaxEnergy = SwordRealm.byLevel(this.realm).getMaxSpiritEnergy();
        if (updatedArts.contains(SwordArt.CLEAR_INTENT.getId())) {
            nextMaxEnergy = Math.round(nextMaxEnergy * 1.35f);
        }
        return new SwordNurtureData(
                this.swordId,
                this.ownerUuid,
                this.ownerName,
                this.realm,
                this.cultivation,
                Math.min(nextMaxEnergy, this.spiritEnergy),
                this.temperament,
                List.copyOf(updatedArts),
                nextElemActive,
                this.overdraftUntilMs
        );
    }
}