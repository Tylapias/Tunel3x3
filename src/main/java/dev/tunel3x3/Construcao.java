package dev.tunel3x3;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public class Construcao implements ClientModInitializer {

    private enum Modo {
        DESLIGADO("desligado"), LINHA("Linha"), PAREDE("Parede"), CHAO("Chão");
        final String nome;
        Modo(String nome) { this.nome = nome; }
        Modo proximo() { return values()[(ordinal() + 1) % values().length]; }
    }

    private static Modo modo = Modo.DESLIGADO;
    private static BlockPos inicio = null;
    private static final ArrayDeque<BlockPos> fila = new ArrayDeque<>();
    private static final Set<BlockPos> forma = new HashSet<>();
    private static boolean colocandoPeloMod = false;
    private static int ticksSemProgresso = 0;
    private static KeyMapping tecla;

    private static final int MAX_LADO = 64;
    private static final int MAX_BLOCOS = 2048;
    private static final int LIMITE_ESPERA = 20 * 15; // 15 s sem conseguir colocar nada

    @Override
    public void onInitializeClient() {
        KeyMapping.Category categoria =
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath("tunel3x3", "construcao"));
        tecla = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.tunel3x3.modo", InputConstants.KEY_B, categoria));

        ClientTickEvents.END_CLIENT_TICK.register(Construcao::aCadaTick);
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> aoUsarBloco(player, level, hand, hit));
    }

    private static InteractionResult aoUsarBloco(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
        if (!level.isClientSide() || colocandoPeloMod || modo == Modo.DESLIGADO) return InteractionResult.PASS;
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (!(player.getItemInHand(hand).getItem() instanceof BlockItem)) return InteractionResult.PASS;
        if (!fila.isEmpty()) return InteractionResult.PASS; // ainda construindo a forma anterior

        BlockPos clicado = hit.getBlockPos();
        BlockPos alvo = level.getBlockState(clicado).canBeReplaced()
                ? clicado : clicado.relative(hit.getDirection());

        if (inicio == null) {
            inicio = alvo;
            avisar("Início marcado. Agora clique no ponto final.");
        } else {
            montarForma(inicio, alvo);
            inicio = null;
        }
        return InteractionResult.PASS; // deixa o jogo colocar este bloco normalmente
    }

    private static void montarForma(BlockPos a, BlockPos b) {
        int dx = b.getX() - a.getX(), dy = b.getY() - a.getY(), dz = b.getZ() - a.getZ();
        if (Math.abs(dx) > MAX_LADO || Math.abs(dy) > MAX_LADO || Math.abs(dz) > MAX_LADO) {
            avisar("Grande demais! Máximo de " + MAX_LADO + " blocos por lado.");
            return;
        }

        List<BlockPos> pontos = new ArrayList<>();
        switch (modo) {
            case LINHA -> {
                int ax = Math.abs(dx), ay = Math.abs(dy), az = Math.abs(dz);
                if (ax >= ay && ax >= az) {
                    for (int i = 0; i <= ax; i++) pontos.add(a.offset(Integer.signum(dx) * i, 0, 0));
                } else if (ay >= az) {
                    for (int i = 0; i <= ay; i++) pontos.add(a.offset(0, Integer.signum(dy) * i, 0));
                } else {
                    for (int i = 0; i <= az; i++) pontos.add(a.offset(0, 0, Integer.signum(dz) * i));
                }
            }
            case PAREDE -> {
                boolean emX = Math.abs(dx) >= Math.abs(dz);
                int de = emX ? Math.min(a.getX(), b.getX()) : Math.min(a.getZ(), b.getZ());
                int ate = emX ? Math.max(a.getX(), b.getX()) : Math.max(a.getZ(), b.getZ());
                for (int h = de; h <= ate; h++) {
                    for (int y = Math.min(a.getY(), b.getY()); y <= Math.max(a.getY(), b.getY()); y++) {
                        pontos.add(emX ? new BlockPos(h, y, a.getZ()) : new BlockPos(a.getX(), y, h));
                    }
                }
            }
            case CHAO -> {
                for (int x = Math.min(a.getX(), b.getX()); x <= Math.max(a.getX(), b.getX()); x++) {
                    for (int z = Math.min(a.getZ(), b.getZ()); z <= Math.max(a.getZ(), b.getZ()); z++) {
                        pontos.add(new BlockPos(x, a.getY(), z));
                    }
                }
            }
            default -> { return; }
        }

        if (pontos.size() > MAX_BLOCOS) {
            avisar("Grande demais! Máximo de " + MAX_BLOCOS + " blocos de uma vez.");
            return;
        }

        forma.clear();
        forma.addAll(pontos);

        // Ordena a partir do início, sempre grudado no que já foi colocado.
        List<BlockPos> ordem = new ArrayList<>();
        Set<BlockPos> visitados = new HashSet<>();
        ArrayDeque<BlockPos> aVisitar = new ArrayDeque<>();
        aVisitar.add(a);
        visitados.add(a);
        while (!aVisitar.isEmpty()) {
            BlockPos atual = aVisitar.poll();
            ordem.add(atual);
            for (Direction d : Direction.values()) {
                BlockPos viz = atual.relative(d);
                if (forma.contains(viz) && visitados.add(viz)) aVisitar.add(viz);
            }
        }
        for (BlockPos p : pontos) if (visitados.add(p)) ordem.add(p);

        ordem.remove(a);
        ordem.remove(b);
        fila.clear();
        fila.addAll(ordem);
        ticksSemProgresso = 0;
        avisar(modo.nome + ": colocando " + fila.size() + " blocos...");
    }

    private static void aCadaTick(Minecraft mc) {
        while (tecla.consumeClick()) {
            modo = modo.proximo();
            inicio = null;
            fila.clear();
            avisar("Construção: " + modo.nome);
        }

        if (fila.isEmpty()) return;
        LocalPlayer player = mc.player;
        Level level = mc.level;
        if (player == null || level == null || mc.gameMode == null) {
            fila.clear();
            return;
        }

        ItemStack mao = player.getMainHandItem();
        if (mao.isEmpty() || !(mao.getItem() instanceof BlockItem)) {
            fila.clear();
            avisar("Parei: acabaram os blocos na sua mão.");
            return;
        }

        int n = fila.size();
        for (int i = 0; i < n; i++) {
            BlockPos alvo = fila.poll();
            if (!level.getBlockState(alvo).canBeReplaced()) continue; // já tem bloco ali
            if (!dentroDoAlcance(player, alvo)) { fila.addLast(alvo); continue; }
            BlockHitResult apoio = acharApoio(level, alvo);
            if (apoio == null) { fila.addLast(alvo); continue; }

            colocandoPeloMod = true;
            try {
                mc.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, apoio);
            } finally {
                colocandoPeloMod = false;
            }
            ticksSemProgresso = 0;
            if (fila.isEmpty()) avisar(modo.nome + ": pronto!");
            return; // um bloco por tick
        }

        if (++ticksSemProgresso > LIMITE_ESPERA) {
            fila.clear();
            avisar("Parei: blocos fora do alcance ou sem onde apoiar.");
        }
    }

    /** Acha um bloco vizinho (da própria forma) onde dá pra "clicar" pra colocar o alvo. */
    private static BlockHitResult acharApoio(Level level, BlockPos alvo) {
        for (Direction d : Direction.values()) {
            BlockPos viz = alvo.relative(d);
            if (!forma.contains(viz)) continue;
            BlockState s = level.getBlockState(viz);
            if (s.canBeReplaced() || level.getBlockEntity(viz) != null) continue;
            Vec3 ponto = Vec3.atCenterOf(alvo).add(d.getStepX() * 0.5, d.getStepY() * 0.5, d.getStepZ() * 0.5);
            return new BlockHitResult(ponto, d.getOpposite(), viz, false);
        }
        return null;
    }

    private static boolean dentroDoAlcance(LocalPlayer player, BlockPos p) {
        double alcance = player.blockInteractionRange() + 0.5;
        return player.getEyePosition().distanceToSqr(Vec3.atCenterOf(p)) <= alcance * alcance;
    }

    private static void avisar(String texto) {
        Minecraft mc = Minecraft.getInstance();
        Component msg = Component.literal(texto);
        if (tentar(mc.player, "displayClientMessage", msg, true)) return;
        if (tentar(mc.player, "sendOverlayMessage", msg)) return;
        if (tentar(mc.gui, "setOverlayMessage", msg, false)) return;
        if (tentar(mc.player, "sendSystemMessage", msg)) return;
        System.out.println("[Tunel3x3] " + texto);
    }

    private static boolean tentar(Object alvo, String nome, Object... args) {
        if (alvo == null) return false;
        for (java.lang.reflect.Method m : alvo.getClass().getMethods()) {
            if (!m.getName().equals(nome) || m.getParameterCount() != args.length) continue;
            Class<?>[] tipos = m.getParameterTypes();
            boolean ok = true;
            for (int i = 0; i < args.length; i++) {
                Class<?> t = tipos[i] == boolean.class ? Boolean.class : tipos[i];
                if (!t.isInstance(args[i])) { ok = false; break; }
            }
            if (!ok) continue;
            try {
                m.invoke(alvo, args);
                return true;
            } catch (Exception e) {
                return false;
            }
        }
        return false;
    }
}
