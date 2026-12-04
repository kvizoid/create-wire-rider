package com.white.wirerider.client;

import com.white.wirerider.WireRiderConfig;
import com.white.wirerider.WireRiderUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;

public class WireHudOverlayRenderer {
    private static final String[] BADGE_SPRITE = {
        "...OOOOOOO...",
        "..OHHHHHBDO..",
        ".OHCCCCCCBDO.",
        ".OHCC!!CCBDO.",
        "OHCCC!!CCCBDO",
        "OHCCC!!CCCBDO",
        "OBCCC!!CCCBDO",
        "OBCCCCCCCCBDO",
        "OBCCC!!CCCBDO",
        ".OBCC!!CCBDO.",
        ".OBCCCCCCBDO.",
        "..ODDDDDDDO..",
        "...OOOOOOO..."
    };

    private static float smoothX = 0.0f;
    private static float smoothY = 0.0f;
    private static float smoothScale = 1.0f;
    private static boolean positionInitialized = false;
    private static long lastFrameNanos = 0L;

    private static float projectedWrenchX = 0.0f;
    private static float projectedWrenchY = 0.0f;
    private static boolean hasValidProjection = false;

    public static void updateWorldProjection(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        if (!WireZiplineClientManager.isRiding()) {
            hasValidProjection = false;
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.options.getCameraType().isFirstPerson()) {
            hasValidProjection = false;
            return;
        }

        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        Vec3 worldPos = WireZiplineClientManager.getInterpolatedWireAnchor(partialTick);
        Vec3 camPos = event.getCamera().getPosition();

        Vector4f clip = new Vector4f(
            (float) (worldPos.x - camPos.x),
            (float) (worldPos.y - camPos.y),
            (float) (worldPos.z - camPos.z),
            1.0f
        );

        Matrix4f mv = event.getModelViewMatrix();
        Matrix4f proj = event.getProjectionMatrix();
        clip.mul(mv);
        clip.mul(proj);

        if (clip.w <= 0.05f) {
            hasValidProjection = false;
            return;
        }

        float ndcX = clip.x / clip.w;
        float ndcY = clip.y / clip.w;

        int guiW = mc.getWindow().getGuiScaledWidth();
        int guiH = mc.getWindow().getGuiScaledHeight();

        projectedWrenchX = (ndcX * 0.5f + 0.5f) * guiW + 10.0f;
        projectedWrenchY = (0.5f - ndcY * 0.5f) * guiH - 6.0f;
        hasValidProjection = true;
    }

    public static void render(GuiGraphics guiGraphics, DeltaTracker deltaTracker) {
        if (!WireZiplineClientManager.isRiding() || !WireRiderConfig.CLIENT.showHudOverlay.get()) {
            positionInitialized = false;
            hasValidProjection = false;
            lastFrameNanos = 0L;
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null) return;

        boolean energized = WireZiplineClientManager.isEnergized();
        boolean groundWarn = WireZiplineClientManager.hasGroundArcWarning();
        boolean hot = WireZiplineClientManager.getWireTemp() >= WireRiderUtils.getWireBurnTemp();
        boolean showHazard = energized || hot || groundWarn;

        float cooldownProgress = WireZiplineClientManager.getDashCooldownProgress();
        float readyFlash = WireZiplineClientManager.getDashReadyFlash();
        boolean dashing = WireZiplineClientManager.isDashing();
        boolean showDashBar = cooldownProgress > 0.0f || dashing || readyFlash > 0.0f;

        if (!showHazard && !showDashBar) {
            positionInitialized = false;
            return;
        }

        int guiW = guiGraphics.guiWidth();
        int guiH = guiGraphics.guiHeight();
        boolean firstPerson = mc.options.getCameraType().isFirstPerson();

        float targetX = guiW / 2.0f - 24.0f;
        float targetY = guiH / 2.0f - 6.5f;
        float targetScale = 1.0f;

        if (!firstPerson && hasValidProjection) {
            targetX = Mth.clamp(projectedWrenchX, 6.0f, guiW - 20.0f);
            targetY = Mth.clamp(projectedWrenchY, 6.0f, guiH - 22.0f);
            targetScale = 0.92f;
        }

        long now = System.nanoTime();
        double dt = (lastFrameNanos == 0L) ? 0.016 : Math.min(0.1, (now - lastFrameNanos) / 1_000_000_000.0);
        lastFrameNanos = now;

        if (!positionInitialized) {
            smoothX = targetX;
            smoothY = targetY;
            smoothScale = targetScale;
            positionInitialized = true;
        } else {
            float alpha = 1.0f - (float) Math.exp(-15.0 * dt);
            smoothX = Mth.lerp(alpha, smoothX, targetX);
            smoothY = Mth.lerp(alpha, smoothY, targetY);
            smoothScale = Mth.lerp(alpha, smoothScale, targetScale);
        }

        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(true);
        float time = mc.player.tickCount + partialTick;

        boolean critical = groundWarn || hot;
        float pulseSpeed = critical ? 0.85f : 0.30f;
        float pulse = 0.5f + 0.5f * Mth.sin(time * pulseSpeed);

        int outlineCol = critical && pulse > 0.55f ? 0xFF5A0A06 : 0xEE181310;
        int brassHi = critical ? lerpColor(0xFFE8BA68, 0xFFFFE58A, pulse) : 0xFFE6B968;
        int brassMid = critical ? lerpColor(0xFFC78B38, 0xFFE86A24, pulse) : 0xFFC78E3B;
        int brassDark = critical ? lerpColor(0xFF8A541C, 0xFFA62814, pulse) : 0xFF8A5822;

        int coreCol;
        int markCol;
        if (critical) {
            coreCol = lerpColor(0xFF2B110E, 0xFFE62B1E, pulse);
            markCol = lerpColor(0xFFFFD8A8, 0xFFFFFFFF, pulse);
        } else {
            coreCol = lerpColor(0xFF211B16, 0xFF523212, pulse * 0.7f);
            markCol = lerpColor(0xFFFFB830, 0xFFFFF0A8, pulse);
        }

        float shakeX = (critical && pulse > 0.6f) ? Mth.sin(time * 2.3f) * 0.6f : 0.0f;
        float shakeY = (critical && pulse > 0.6f) ? Mth.cos(time * 2.9f) * 0.6f : 0.0f;

        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(smoothX + shakeX, smoothY + shakeY, 0.0f);
        guiGraphics.pose().scale(smoothScale, smoothScale, 1.0f);

        if (showHazard) {
            if (critical && pulse > 0.45f) {
                int glowAlpha = (int) ((pulse - 0.45f) / 0.55f * 130.0f);
                int glowCol = (glowAlpha << 24) | 0xFF3B1E;
                guiGraphics.fill(2, -1, 11, 14, glowCol);
                guiGraphics.fill(-1, 2, 14, 11, glowCol);
            }

            for (int row = 0; row < BADGE_SPRITE.length; row++) {
                String line = BADGE_SPRITE[row];
                for (int col = 0; col < line.length(); col++) {
                    char c = line.charAt(col);
                    if (c == '.') continue;
                    int color = switch (c) {
                        case 'O' -> outlineCol;
                        case 'H' -> brassHi;
                        case 'B' -> brassMid;
                        case 'D' -> brassDark;
                        case 'C' -> coreCol;
                        case '!' -> markCol;
                        default -> 0;
                    };
                    guiGraphics.fill(col, row, col + 1, row + 1, color);
                }
            }
        }

        if (showDashBar) {
            int barX = -1;
            int barY = showHazard ? 15 : 5;
            boolean powered = WireZiplineClientManager.hasLinePower();
            float alphaFactor = (cooldownProgress <= 0.0f && !dashing) ? readyFlash : 1.0f;
            int barAlpha = Math.round(alphaFactor * 240.0f);
            int frameCol = (Math.round(alphaFactor * 230.0f) << 24) | 0x181310;
            int troughCol = (Math.round(alphaFactor * 205.0f) << 24) | 0x211B16;
            int topBrass = (barAlpha << 24) | 0xC78E3B;
            int botBrass = (barAlpha << 24) | 0x8A5822;

            guiGraphics.fill(barX, barY, barX + 15, barY + 4, frameCol);
            guiGraphics.fill(barX + 1, barY, barX + 14, barY + 1, topBrass);
            guiGraphics.fill(barX + 1, barY + 3, barX + 14, barY + 4, botBrass);
            guiGraphics.fill(barX + 1, barY + 1, barX + 14, barY + 3, troughCol);

            float fillRatio = (dashing || cooldownProgress <= 0.0f) ? 1.0f : (1.0f - cooldownProgress);
            int fillWidth = Mth.clamp(Math.round(fillRatio * 13.0f), 0, 13);
            if (fillWidth > 0) {
                int baseRgb = powered ? 0x3FA9F5 : 0xC78E3B;
                int brightRgb = powered ? 0x9EE8FF : 0xFFE38E;
                int fillColor;
                if (dashing) {
                    fillColor = (barAlpha << 24) | (lerpColor(0xFF000000 | baseRgb, 0xFFFFFFFF, pulse) & 0x00FFFFFF);
                } else if (cooldownProgress <= 0.0f) {
                    fillColor = (barAlpha << 24) | (lerpColor(0xFF000000 | brightRgb, 0xFFFFFFFF, readyFlash) & 0x00FFFFFF);
                } else {
                    fillColor = (barAlpha << 24) | lerpColor(0xFF000000 | baseRgb, 0xFF000000 | brightRgb, fillRatio) & 0x00FFFFFF;
                }
                guiGraphics.fill(barX + 1, barY + 1, barX + 1 + fillWidth, barY + 3, fillColor);
            }
        }

        guiGraphics.pose().popPose();
    }

    private static int lerpColor(int a, int b, float t) {
        t = Mth.clamp(t, 0.0f, 1.0f);
        int aA = (a >>> 24) & 0xFF, aR = (a >>> 16) & 0xFF, aG = (a >>> 8) & 0xFF, aB = a & 0xFF;
        int bA = (b >>> 24) & 0xFF, bR = (b >>> 16) & 0xFF, bG = (b >>> 8) & 0xFF, bB = b & 0xFF;
        int rA = Math.round(Mth.lerp(t, aA, bA));
        int rR = Math.round(Mth.lerp(t, aR, bR));
        int rG = Math.round(Mth.lerp(t, aG, bG));
        int rB = Math.round(Mth.lerp(t, aB, bB));
        return (rA << 24) | (rR << 16) | (rG << 8) | rB;
    }
}
