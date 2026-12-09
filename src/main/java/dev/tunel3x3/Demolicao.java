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
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public class Demolicao implements ClientModInitializer {

    private static BlockPos canto1 = null;
    private static KeyMapping tecla;

    private static final int MAX_LADO = 64;
    private static final int MAX_BLOCOS = 4096;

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
            canto1 = null;
            Tunel3x3Client.avisar(mc, "Quebra cancelada");
            return;
        }

        BlockPos alvo = mirado(mc);
        if (alvo == null) {
            Tunel3x3Client.avisar(mc, "Mire num bloco e aperte X");
            return;
        }

        if (canto1 == null) {
            canto1 = alvo;
            Tunel3x3Client.avisar(mc, "Canto 1 marcado. Mire no canto oposto e aperte X.");
            return;
        }

        BlockPos a = canto1;
        canto1 = null;

        int minX = Math.min(a.getX(), alvo.getX()), maxX = Math.max(a.getX(), alvo.getX());
        int minY = Math.min(a.getY(), alvo.getY()), maxY = Math.max(a.getY(), alvo.getY());
        int minZ = Math.min(a.getZ(), alvo.getZ()), maxZ = Math.max(a.getZ(), alvo.getZ());

        if (maxX - minX + 1 > MAX_LADO || maxY - minY + 1 > MAX_LADO || maxZ - minZ + 1 > MAX_LADO) {
            Tunel3x3Client.avisar(mc, "Grande demais! Máximo de " + MAX_LADO + " blocos por lado.");
            return;
        }
        long total = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        if (total > MAX_BLOCOS) {
            Tunel3x3Client.avisar(mc, "Grande demais! Máximo de " + MAX_BLOCOS + " blocos de uma vez.");
            return;
        }

        List<BlockPos> blocos = new ArrayList<>();
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (!level.getBlockState(p).isAir()) blocos.add(p);
                }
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
        Tunel3x3Client.avisar(mc, "Quebrando " + blocos.size() + " blocos... (X cancela)");
    }

    private static BlockPos mirado(Minecraft mc) {
        HitResult h = mc.hitResult;
        if (h instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK) {
            return b.getBlockPos();
        }
        return null;
    }
}
