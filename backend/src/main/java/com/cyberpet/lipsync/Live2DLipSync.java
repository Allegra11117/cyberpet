package com.cyberpet.lipsync;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Live2D 口型同步（实时音量驱动 ParamMouthOpenY）。
 *
 * 设计要点：
 *  - 内部用归一化后的 RMS（0~1）作为音量度量，避免 16bit 峰值(32768)带来的大数。
 *  - 指数平滑 alpha=0.3，抑制帧间抖动。
 *  - 归一化公式 (rms-0.02)/0.12 夹到 0~1，再乘可配幅度系数（默认 1.3）。
 *  - 不依赖音素对齐，纯实时音量。
 *
 * 用法（在你的 Swing/JPanel 渲染循环里，model.update() 之前）：
 * <pre>
 *   for (int i = 0; i < lipSyncIds.length; i++) {
 *       model.addParameterValue(lipSyncIds[i], lipSync.getCurrentValue(), 0.8f);
 *   }
 * </pre>
 */
public class Live2DLipSync {

    /** Java 标准库没有 AtomicFloat，这里用 AtomicInteger 存 float 的 raw bits 实现。 */
    private static final class AtomicFloat {
        private final AtomicInteger bits = new AtomicInteger(0);
        void set(float v) { bits.set(Float.floatToRawIntBits(v)); }
        float get() { return Float.intBitsToFloat(bits.get()); }
    }

    private final AtomicFloat currentRms = new AtomicFloat();

    /** 平滑后的 RMS（归一化 0~1）。 */
    private volatile float smoothed = 0f;

    private volatile boolean running = false;

    /** 幅度系数（可配），默认 1.3。 */
    private volatile float amplitude = 1.3f;

    /** 平滑系数。 */
    private static final float ALPHA = 0.3f;
    /** 归一化下限（低于此视为静音）。 */
    private static final float NOISE_FLOOR = 0.02f;
    /** 归一化斜率。 */
    private static final float SCALE = 0.12f;

    public Live2DLipSync() {}

    public Live2DLipSync(float amplitude) {
        this.amplitude = amplitude;
    }

    /**
     * 喂入一帧 16bit PCM 样本（单声道或多声道中的一路均可，仅取首声道计算）。
     * 由播放线程每 512 样本调用一次。
     */
    public void feedPcm(short[] samples) {
        if (samples == null || samples.length == 0) return;

        // 1) 计算 RMS，并归一化到 0~1（除以 16bit 满量程 32768）
        long sumSq = 0;
        for (short s : samples) {
            long v = s; // 提升为 int，避免 short*short 溢出
            sumSq += v * v;
        }
        double rms = Math.sqrt((double) sumSq / samples.length) / 32768.0;

        // 2) 指数平滑 alpha=0.3
        smoothed = (float) (ALPHA * rms + (1.0 - ALPHA) * smoothed);

        // 3) 归一化 (rms-0.02)/0.12 夹到 0~1，再乘幅度系数，最后夹回 0~1
        float norm = (smoothed - NOISE_FLOOR) / SCALE;
        norm = Math.max(0f, Math.min(1f, norm));
        float value = norm * amplitude;
        value = Math.max(0f, Math.min(1f, value));

        currentRms.set(value);
    }

    /** 渲染循环每帧读取当前口型开合值。 */
    public float getCurrentValue() {
        return currentRms.get();
    }

    public boolean isRunning() {
        return running;
    }

    /** 语音开始：置 running=true（播放线程在开始播放时调用）。 */
    public void start() {
        running = true;
    }

    /** 语音结束：归零并 running=false。 */
    public void stop() {
        running = false;
        currentRms.set(0f);
    }

    public void setAmplitude(float amplitude) {
        this.amplitude = amplitude;
    }

    public float getAmplitude() {
        return amplitude;
    }
}
