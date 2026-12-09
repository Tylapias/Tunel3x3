package dev.tunel3x3;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public class Demolicao implements ClientModInitializer {

    private static KeyMapping tecla;

    /** Metade do lado: 2 = quadrado 5x5. */
    private static final int RAIO = 2;

    @Override
    public void onInitializeClient() {
        KeyMapping.Category categoria =
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath("tunel3x3", "demolicao"));
        tecla = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.tunel3x3.demolir", InputConstants.KEY_X, categoria));
        ClientTickEvents.END_CLIENT_TICK.register(Demolicao::aCadaTick);
    }

    private static void aCadaTick(Minecraft mc) {
        while (tecla.consumeClick()) {
            acao(mc);
        }
    }

    private static void acao(Minecraft mc) {
        LocalPlayer player = mc.player;
        Level level = mc.level;
        if (player == null || level == null) return;

        // Apertar X enquanto está quebrando cancela.
        if (Tunel3x3Client.estaMinerando()) {
            Tunel3x3Client.cancelar();
            Tunel3x3Client.avisar(mc, "Quebra cancelada");
            return;
        }

        BlockPos centro = mirado(mc);
        if (centro == null) {
            Tunel3x3Client.avisar(mc, "Mire num bloco e aperte X");
            return;
        }

        // O plano do 5x5 fica de frente pra onde você está olhando.
        Direction olhar = Direction.orderedByNearest(player)[0];
        Direction.Axis eixo = olhar.getAxis();

        List<BlockPos> blocos = new ArrayList<>();
        for (int a = -RAIO; a <= RAIO; a++) {
            for (int b = -RAIO; b <= RAIO; b++) {
                BlockPos p = switch (eixo) {
                    case Y -> centro.offset(a, 0, b);
                    case X -> centro.offset(0, a, b);
                    case Z -> centro.offset(a, b, 0);
                };
                if (!level.getBlockState(p).isAir()) blocos.add(p);
            }
        }
        if (blocos.isEmpty()) {
            Tunel3x3Client.avisar(mc, "Não tem nada pra quebrar aí.");
            return;
        }

        // De cima pra baixo; dentro da mesma altura, do mais perto pro mais longe.
        Vec3 olho = player.getEyePosition();
        blocos.sort((p1, p2) -> {
            int c = Integer.compare(p2.getY(), p1.getY());
            if (c != 0) return c;
            return Double.compare(Vec3.atCenterOf(p1).distanceToSqr(olho),
                    Vec3.atCenterOf(p2).distanceToSqr(olho));
        });

        Tunel3x3Client.quebrar(blocos);
        Tunel3x3Client.avisar(mc, "Quebrando 5x5... (X cancela)");
    }

    private static BlockPos mirado(Minecraft mc) {
        HitResult h = mc.hitResult;
        if (h instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK) {
            return b.getBlockPos();
        }
        return null;
    }
}
