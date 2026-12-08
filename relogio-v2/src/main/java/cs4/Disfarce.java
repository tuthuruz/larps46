package cs4;

// Atualizacao do jogador baseada no SkinRestorer (MIT, ver LICENSE-SkinRestorer.txt)
import com.google.common.collect.LinkedHashMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.PropertyMap;
import cs4.mixin.ChunkMapAccessor;
import cs4.mixin.PlayerAccessor;
import java.util.*;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;

public final class Disfarce {
    private static final Map<UUID, GameProfile> ORIGINAIS = new HashMap<>();

    public static GameProfile original(ServerPlayer p) {
        return ORIGINAIS.getOrDefault(p.getUUID(), p.getGameProfile());
    }

    public static String nome(ServerPlayer p) {
        return original(p).name();
    }

    public static String copiando(ServerPlayer p) {
        return ORIGINAIS.containsKey(p.getUUID()) ? p.getGameProfile().name() : null;
    }

    // Mantem o seu UUID (inventario continua seu) e troca nick + skin
    public static void virar(ServerPlayer p, ServerPlayer alvo) {
        GameProfile meu = original(p);
        GameProfile dele = original(alvo);
        ORIGINAIS.put(p.getUUID(), meu);
        var props = LinkedHashMultimap.create(dele.properties());
        aplicar(p, new GameProfile(meu.id(), dele.name(), new PropertyMap(props)));
    }

    public static void voltar(ServerPlayer p) {
        GameProfile meu = ORIGINAIS.remove(p.getUUID());
        if (meu != null) aplicar(p, meu);
    }

    // Ao sair do servidor: restaura sem enviar pacotes
    public static void esquecer(ServerPlayer p) {
        GameProfile meu = ORIGINAIS.remove(p.getUUID());
        if (meu != null) ((PlayerAccessor) p).cs4$setProfile(meu);
    }

    private static void aplicar(ServerPlayer player, GameProfile perfil) {
        ((PlayerAccessor) player).cs4$setProfile(perfil);

        ServerLevel level = player.level();
        PlayerList lista = level.getServer().getPlayerList();
        var mapa = ((ChunkMapAccessor) level.getChunkSource().chunkMap).cs4$entities();

        // atualiza o Tab
        lista.broadcastAll(new ClientboundPlayerInfoRemovePacket(List.of(player.getUUID())));
        lista.broadcastAll(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(Collections.singleton(player)));

        // faz os outros recarregarem o seu personagem
        var eu = mapa.get(player.getId());
        if (eu != null) {
            for (var conexao : Set.copyOf(eu.cs4$seenBy())) {
                ServerPlayer outro = conexao.getPlayer();
                eu.cs4$remove(outro);
                var dele = mapa.get(outro.getId());
                if (dele != null) {
                    dele.cs4$remove(player);
                    dele.cs4$update(player);
                }
                eu.cs4$update(outro);
            }
        }

        // atualiza a sua propria skin
        if (!player.isDeadOrDying()) {
            player.connection.send(new ClientboundBundlePacket(List.of(
                new ClientboundRespawnPacket(player.createCommonSpawnInfo(level), ClientboundRespawnPacket.KEEP_ALL_DATA),
                new ClientboundGameEventPacket(ClientboundGameEventPacket.LEVEL_CHUNKS_LOAD_START, 0))));
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
            player.connection.send(new ClientboundSetEntityMotionPacket(player));
            player.onUpdateAbilities();
            player.giveExperiencePoints(0);
            lista.sendPlayerPermissionLevel(player);
            lista.sendLevelInfo(player, level);
            lista.sendAllPlayerInfo(player);
            lista.sendActivePlayerEffects(player);
        }
    }
}
