package org.erisia.stasis.mixin;

import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The server refuses a client's move of a frozen vehicle (Grip.refusesMove): a rider's boat, horse or cart is moved by
 * the rider's client, and the server took the move whatever the stopped land said. The client doesn't move a frozen
 * vehicle (client.FrozenEntities), but a client that did, or one a tick late after the gloves ran out, could sail a
 * frozen boat through stopped water (which a boat already in it may pass, LiquidBlockMixin). Review of #160.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class FrozenVehicleMoveMixin {
    @Inject(method = "handleMoveVehicle", at = @At("HEAD"), cancellable = true)
    private void stasis$frozenVehicle(ServerboundMoveVehiclePacket packet, CallbackInfo ci) {
        ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
        // (on the network thread vanilla's first line hands the packet to the server thread; this runs again there)
        if (!self.player.level().getServer().isSameThread()) return;
        Entity vehicle = self.player.getRootVehicle();
        if (vehicle == self.player || vehicle.getControllingPassenger() != self.player) return;
        if (!org.erisia.stasis.Grip.refusesMove(vehicle, packet.movingTo().position())) return;
        self.send(ClientboundMoveVehiclePacket.fromEntity(vehicle));   // (puts the client's copy back where it stands)
        ci.cancel();
    }
}
