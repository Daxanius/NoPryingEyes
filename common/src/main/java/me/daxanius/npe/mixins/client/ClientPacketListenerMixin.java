package me.daxanius.npe.mixins.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import me.daxanius.npe.NoPryingEyesCommon;
import me.daxanius.npe.config.NoPryingEyesConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.chat.ChatListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.world.entity.player.ProfileKeyPair;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static me.daxanius.npe.gui.NoPryingEyesWarningScreens.REQUIRED_MESSAGE_AND_COMMAND_SIGNING;
import static me.daxanius.npe.gui.NoPryingEyesWarningScreens.REQUIRED_MESSAGE_SIGNING;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    @Final
    @Shadow
    private static final Component UNSECURE_SERVER_TOAST_TITLE = Component.translatable("npe.title");

    @Final
    @Shadow
    private static final Component UNSERURE_SERVER_TOAST = Component.translatable("npe.modified_chat.toast");

    @Shadow
    private boolean serverEnforcesSecureChat;

    @Shadow
    private CompletableFuture<Optional<ProfileKeyPair>> keyPairFuture;

    @Unique
    private static final Component SECURE_SERVER_TOAST_TEXT = Component.translatable("npe.unmodified_chat.toast");

    @Unique
    private final Minecraft npe$client = ((ClientCommonPacketListenerImplAccessor) this).getMinecraft();

    @WrapOperation(
            method = "handleLogin(Lnet/minecraft/network/protocol/game/ClientboundLoginPacket;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;prepareKeyPair()V")
    )
    private void npe$prepareKeyPairOnLogin(
            ClientPacketListener instance,
            Operation<Void> original,
            @Local(argsOnly = true) ClientboundLoginPacket packet
    ) {
        if (!NoPryingEyesConfig.getInstance().shouldSendKey(packet.enforcesSecureChat())) {
            NoPryingEyesCommon.logVerbose("Skipping key pair preparation on join");
            this.keyPairFuture = null;
            return;
        }
        original.call(instance);
    }

    @Inject(method = "setKeyPair(Lnet/minecraft/world/entity/player/ProfileKeyPair;)V", at = @At("HEAD"), cancellable = true)
    private void npe$cancelKeyPairUpdate(ProfileKeyPair keyPair, CallbackInfo info) {
        if (!NoPryingEyesConfig.getInstance().shouldSendKey(this.serverEnforcesSecureChat)) {
            NoPryingEyesCommon.logVerbose("Blocking profile public key session update");
            info.cancel();
        }
    }

    /**
     * @reason Add a warning message
     * @author Daxanius
     */
    @Inject(method = "handleLogin(Lnet/minecraft/network/protocol/game/ClientboundLoginPacket;)V", at = @At("TAIL"))
    private void onGameJoin(ClientboundLoginPacket packet, CallbackInfo info) {
        NoPryingEyesConfig.getInstance().setTempSign(false);
        NoPryingEyesConfig.getInstance().setToastHasBeenSent(false);

        if (packet.enforcesSecureChat()) {
            NoPryingEyesCommon.logVerbose("Opening warning toast.");
            SystemToast systemToast = new SystemToast(SystemToast.SystemToastId.UNSECURE_SERVER_WARNING, UNSECURE_SERVER_TOAST_TITLE, SECURE_SERVER_TOAST_TEXT);
            this.npe$client.gui.toastManager().addToast(systemToast);
            NoPryingEyesConfig.getInstance().setToastHasBeenSent(true);
        }
    }

    @WrapOperation(method = "handleSystemChat(Lnet/minecraft/network/protocol/game/ClientboundSystemChatPacket;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/chat/ChatListener;handleSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"))
    private void showWarning(ChatListener instance, Component message, boolean remote, Operation<Void> original) {
        // Yep, this is how we check it
        if (NoPryingEyesConfig.getInstance().noSign()) {
            if (npe$isThisASignatureExceptionMessage(message)) {
                Minecraft.getInstance().gui.setScreen(REQUIRED_MESSAGE_AND_COMMAND_SIGNING);
            } else if (npe$messageCompareException(message, "chat.disabled.invalid_command_signature")) {
                Minecraft.getInstance().gui.setScreen(REQUIRED_MESSAGE_SIGNING);
            }
        }
        original.call(instance, message, remote);
    }

    @Unique
    private boolean npe$isThisASignatureExceptionMessage(Component message) {
        return npe$messageCompareException(message, "chat.disabled.missingProfileKey") ||
                npe$messageCompareException(message, "chat.disabled.expiredProfileKey") ||
                npe$messageCompareException(message, "chat.disabled.invalid_signature");
    }

    @Unique
    private boolean npe$messageCompareException(Component message, String key) {
        return message.equals(Component.translatable(key).withStyle(ChatFormatting.DARK_RED));
    }
}
