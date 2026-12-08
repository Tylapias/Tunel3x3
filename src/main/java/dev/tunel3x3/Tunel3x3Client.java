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
    private static Direction faceAtual = Direction.UP;
    private static boolean quebrandoPeloMod = false;
    private static int ticksNoAlvo = 0;
    private static KeyMapping tecla;

    /** Tempo máximo (em ticks) tentando quebrar um bloco antes de pular: 30 s. */
    private static final int LIMITE_TICKS = 20 * 30;

    public static boolean estaMinerando() {
        return alvoAtual != null || !fila.isEmpty();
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
        faceAtual = olhar.getOpposite();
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
            avisar(mc, "Túnel 3x3: parei pra sua ferramenta não quebrar");
            return;
        }

        if (alvoAtual == null) {
            while (!fila.isEmpty()) {
                BlockPos p = fila.poll();
                if (podeQuebrar(player, level, p)) {
                    alvoAtual = p;
                    ticksNoAlvo = 0;
                    break;
                }
            }
            if (alvoAtual == null) return;
        }

        if (level.getBlockState(alvoAtual).isAir() || ++ticksNoAlvo > LIMITE_TICKS
                || !dentroDoAlcance(player, alvoAtual)) {
            alvoAtual = null; // quebrou (ou desisti); o próximo começa no tick seguinte
            return;
        }

        quebrandoPeloMod = true;
        try {
            mc.gameMode.continueDestroyBlock(alvoAtual, faceAtual);
        } finally {
            quebrandoPeloMod = false;
        }
    }

    private static boolean podeQuebrar(LocalPlayer player, Level level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        if (s.isAir()) return false;
        if (s.getBlock() instanceof LiquidBlock) return false;
        if (s.getDestroySpeed(level, p) < 0) return false; // bedrock e afins
        return dentroDoAlcance(player, p);
    }

    private static boolean dentroDoAlcance(LocalPlayer player, BlockPos p) {
        double alcance = player.blockInteractionRange() + 0.5;
        return player.getEyePosition().distanceToSqr(Vec3.atCenterOf(p)) <= alcance * alcance;
    }

    private static void limpar() {
        fila.clear();
        alvoAtual = null;
        ticksNoAlvo = 0;
    }

    private static void avisar(Minecraft mc, String texto) {
        mc.gui.setOverlayMessage(Component.literal(texto), false);
    }
}
    private static void avisar(Minecraft mc, String texto) {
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
