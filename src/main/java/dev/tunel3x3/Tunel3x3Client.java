package dev.tunel3x3;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.event.client.player.ClientPlayerBlockBreakEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

public class Tunel3x3Client implements ClientModInitializer {

    private static boolean ativo = false;
    private static final ArrayDeque<BlockPos> fila = new ArrayDeque<>();
    private static BlockPos alvoAtual = null;
    private static boolean quebrandoPeloMod = false;
    private static boolean avisarFim = false;
    private static int ticksNoAlvo = 0;
    private static int ticksSemAlcance = 0;
    private static KeyMapping tecla;

    /** Tempo máximo tentando quebrar um bloco antes de pular: 30 s. */
    private static final int LIMITE_TICKS = 20 * 30;
    /** Tempo máximo esperando você chegar perto dos blocos restantes: 15 s. */
    private static final int LIMITE_ESPERA = 20 * 15;

    public static boolean estaMinerando() {
        return alvoAtual != null || !fila.isEmpty();
    }

    /** Usado pela demolição: manda quebrar uma lista de blocos. */
    public static void quebrar(List<BlockPos> blocos) {
        limpar();
        fila.addAll(blocos);
        avisarFim = true;
    }

    public static void cancelar() {
        limpar();
    }

    @Override
    public void onInitializeClient() {
        KeyMapping.Category categoria =
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath("tunel3x3", "main"));
        tecla = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.tunel3x3.alternar", InputConstants.KEY_G, categoria));

        ClientTickEvents.END_CLIENT_TICK.register(Tunel3x3Client::aCadaTick);
        ClientPlayerBlockBreakEvents.AFTER.register((level, player, pos, state) -> aoQuebrarBloco(pos));
    }

    private static void aoQuebrarBloco(BlockPos centro) {
        // Só dispara quando VOCÊ quebra um bloco (não os que o próprio mod quebra).
        if (!ativo || quebrandoPeloMod || estaMinerando()) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;

        // Direção para onde você está olhando define o "plano" do 3x3.
        Direction olhar = Direction.orderedByNearest(player)[0];
        Direction.Axis eixo = olhar.getAxis();

        List<BlockPos> blocos = new ArrayList<>();
        for (int a = -1; a <= 1; a++) {
            for (int b = -1; b <= 1; b++) {
                if (a == 0 && b == 0) continue;
                BlockPos p = switch (eixo) {
                    case Y -> centro.offset(a, 0, b); // olhando pra cima/baixo: 3x3 no chão
                    case X -> centro.offset(0, a, b); // olhando leste/oeste
                    case Z -> centro.offset(a, b, 0); // olhando norte/sul
                };
                blocos.add(p);
            }
        }
        // Quebra de cima pra baixo.
        blocos.sort((p1, p2) -> Long.compare(p2.getY(), p1.getY()));
        fila.addAll(blocos);
    }

    private static void aCadaTick(Minecraft mc) {
        while (tecla.consumeClick()) {
            ativo = !ativo;
            limpar();
            avisar(mc, ativo ? "Túnel 3x3: LIGADO" : "Túnel 3x3: DESLIGADO");
        }

        LocalPlayer player = mc.player;
        Level level = mc.level;
        if (player == null || level == null || mc.gameMode == null) {
            limpar();
            return;
        }
        if (!estaMinerando()) return;

        ItemStack ferramenta = player.getMainHandItem();
        if (ferramenta.isDamageableItem()
                && ferramenta.getMaxDamage() - ferramenta.getDamageValue() <= 2) {
            limpar();
            avisar(mc, "Parei pra sua ferramenta não quebrar");
            return;
        }

        if (alvoAtual == null) {
            int n = fila.size();
            for (int i = 0; i < n; i++) {
                BlockPos p = fila.poll();
                if (!quebravel(level, p)) continue;
                if (!dentroDoAlcance(player, p)) {
                    fila.addLast(p);
                    continue;
                }
                alvoAtual = p;
                ticksNoAlvo = 0;
                ticksSemAlcance = 0;
                break;
            }
            if (alvoAtual == null) {
                if (fila.isEmpty()) {
                    terminar(mc);
                } else if (++ticksSemAlcance > LIMITE_ESPERA) {
                    limpar();
                    avisar(mc, "Parei: os blocos que faltam estão longe. Chegue mais perto.");
                }
                return;
            }
        }

        if (!quebravel(level, alvoAtual)) { // já quebrou
            alvoAtual = null;
            if (fila.isEmpty()) terminar(mc);
            return;
        }
        if (++ticksNoAlvo > LIMITE_TICKS) { // travou, pula este
            alvoAtual = null;
            return;
        }
        if (!dentroDoAlcance(player, alvoAtual)) { // você se afastou
            fila.addLast(alvoAtual);
            alvoAtual = null;
            return;
        }

        // Face do bloco virada pra você.
        Vec3 v = player.getEyePosition().subtract(Vec3.atCenterOf(alvoAtual));
        Direction face = Direction.getApproximateNearest(v.x, v.y, v.z);

        quebrandoPeloMod = true;
        try {
            mc.gameMode.continueDestroyBlock(alvoAtual, face);
        } finally {
            quebrandoPeloMod = false;
        }
    }

    private static void terminar(Minecraft mc) {
        if (avisarFim) avisar(mc, "Quebra concluída!");
        avisarFim = false;
    }

    /** Dá pra quebrar? (não é ar, líquido, bedrock nem bloco com inventário) */
    private static boolean quebravel(Level level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        if (s.isAir()) return false;
        if (s.getBlock() instanceof LiquidBlock) return false;
        if (s.getDestroySpeed(level, p) < 0) return false;
        if (level.getBlockEntity(p) != null) return false; // baús, fornalhas, etc.
        return true;
    }

    private static boolean dentroDoAlcance(LocalPlayer player, BlockPos p) {
        double alcance = player.blockInteractionRange() + 0.5;
        return player.getEyePosition().distanceToSqr(Vec3.atCenterOf(p)) <= alcance * alcance;
    }

    private static void limpar() {
        fila.clear();
        alvoAtual = null;
        ticksNoAlvo = 0;
        ticksSemAlcance = 0;
        avisarFim = false;
    }

    public static void avisar(Minecraft mc, String texto) {
        Component msg = Component.literal(texto);
        // Tenta os nomes possíveis do método de mensagem, já que ele mudou na 26.3.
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
