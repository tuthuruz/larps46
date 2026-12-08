package cs4;

import java.util.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.LodestoneTracker;

public class ItensLendarios implements ModInitializer {
    private final Map<UUID, UUID> alvos = new HashMap<>();      // bussola: dono -> alvo
    private int ticks;

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> dispatcher.register(
            Commands.literal("cs4")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("itens").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    p.getInventory().add(criar(Items.COMPASS, "bussola", "Bússola Lendária"));
                    p.getInventory().add(criar(Items.CLOCK, "relogio", "Relógio Lendário"));
                    return 1;
                }))
                .then(Commands.literal("disfarce")
                    .then(Commands.argument("nick", StringArgumentType.word()).executes(c -> {
                        ServerPlayer p = c.getSource().getPlayerOrException();
                        String nick = StringArgumentType.getString(c, "nick");
                        for (ServerPlayer o : outros(c.getSource().getServer(), p))
                            if (Disfarce.nome(o).equalsIgnoreCase(nick)) {
                                Disfarce.virar(p, o);
                                return 1;
                            }
                        p.sendSystemMessage(Component.literal("Esse jogador não está online."));
                        return 0;
                    })))
        ));

        UseItemCallback.EVENT.register((player, world, hand) -> {
            String tipo = tipo(player.getItemInHand(hand));
            if (tipo.isEmpty()) return InteractionResult.PASS;
            if (!world.isClientSide() && player instanceof ServerPlayer p) {
                MinecraftServer server = c(p);
                if (tipo.equals("bussola")) trocarAlvo(server, p);
                else trocarDisfarce(server, p);
            }
            return InteractionResult.SUCCESS;
        });

        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
            Disfarce.esquecer(handler.getPlayer()));
        // remove o time criado pela versao anterior, que escondia o nick
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
            server.getCommands().performPrefixedCommand(
                server.createCommandSourceStack().withSuppressedOutput(), "team remove cs4_oculto"));
    }

    private static MinecraftServer c(ServerPlayer p) {
        return p.level().getServer();
    }

    private static ItemStack criar(Item item, String tipo, String nome) {
        ItemStack s = new ItemStack(item);
        CompoundTag tag = new CompoundTag();
        tag.putString("cs4", tipo);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        s.set(DataComponents.CUSTOM_NAME, Component.literal("§6§l" + nome));
        s.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return s;
    }

    private static String tipo(ItemStack s) {
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        return d == null ? "" : d.copyTag().getStringOr("cs4", "");
    }

    private static List<ServerPlayer> outros(MinecraftServer server, ServerPlayer p) {
        return server.getPlayerList().getPlayers().stream()
            .filter(o -> !o.getUUID().equals(p.getUUID()))
            .sorted(Comparator.comparing(ServerPlayer::getScoreboardName)).toList();
    }

    private void trocarAlvo(MinecraftServer server, ServerPlayer p) {
        List<ServerPlayer> lista = outros(server, p);
        if (lista.isEmpty()) {
            p.sendSystemMessage(Component.literal("Não há outro jogador para rastrear."));
            return;
        }
        int i = 0;
        for (int n = 0; n < lista.size(); n++)
            if (lista.get(n).getUUID().equals(alvos.get(p.getUUID()))) i = (n + 1) % lista.size();
        alvos.put(p.getUUID(), lista.get(i).getUUID());
        p.sendSystemMessage(Component.literal("Rastreando: " + lista.get(i).getScoreboardName()));
    }

    // Clique: passa pelos jogadores online e, no fim, volta ao normal
    private void trocarDisfarce(MinecraftServer server, ServerPlayer p) {
        List<ServerPlayer> lista = outros(server, p);
        String atual = Disfarce.copiando(p);
        int prox = 0;
        for (int n = 0; n < lista.size(); n++)
            if (Disfarce.nome(lista.get(n)).equals(atual)) prox = n + 1;
        if (atual != null && (prox == 0 || prox >= lista.size())) {
            Disfarce.voltar(p);
            p.sendSystemMessage(Component.literal("Disfarce removido."));
        } else if (lista.isEmpty()) {
            p.sendSystemMessage(Component.literal("Não há outro jogador para copiar."));
        } else {
            Disfarce.virar(p, lista.get(prox));
            p.sendSystemMessage(Component.literal("Disfarçado de " + Disfarce.nome(lista.get(prox))));
        }
    }

    private void tick(MinecraftServer server) {
        ticks++;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            UUID id = alvos.get(p.getUUID());
            if (id == null || ticks % 10 != 0) continue;
            ServerPlayer alvo = server.getPlayerList().getPlayer(id);
            if (alvo == null) continue;
            LodestoneTracker rumo = new LodestoneTracker(
                Optional.of(GlobalPos.of(alvo.level().dimension(), alvo.blockPosition())), false);
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                ItemStack s = p.getInventory().getItem(i);
                if (tipo(s).equals("bussola")) s.set(DataComponents.LODESTONE_TRACKER, rumo);
            }
        }
    }
}
