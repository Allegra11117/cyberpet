package com.cyberpet.lipsync;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;
import java.io.ByteArrayInputStream;
import java.io.IOException;

/**
 * 音频播放 + 口型同步绑定。
 *
 * 用 javax.sound.sampled 把后端返回的 mp3/wav 解码成 16bit PCM 流，
 * 起一个播放线程：边写 SourceDataLine 边每 512 样本调一次 lipSync.feedPcm(String)。
 *
 * mp3 解码依赖 mp3spi（org.mp3spi / com.googlecode.soundlibs:mp3spi），
 * 它通过 JDK 的 AudioSystem SPI 机制自动注册，wav 走标准 AudioInputStream。
 */
public class VoicePlayer {

    /** 每多少样本触发一次 feedPcm（按单声道计）。 */
    private static final int FRAME_SAMPLES = 512;

    private final Live2DLipSync lipSync;

    public VoicePlayer(Live2DLipSync lipSync) {
        this.lipSync = lipSync;
    }

    /**
     * 解码并播放音频，过程中驱动 lipSync，结束回调 onEnd。
     *
     * @param audio   后端返回的原始音频字节（mp3 或 wav）
     * @param onStart 开始播放时回调（如设置 running=true 之外的 UI 动作）
     * @param onEnd   播放结束（无论成败）时回调
     */
    public void playVoiceWithLipSync(byte[] audio, Runnable onStart, Runnable onEnd) {
        new Thread(() -> doPlay(audio, onStart, onEnd), "voice-player").start();
    }

    private void doPlay(byte[] audio, Runnable onStart, Runnable onEnd) {
        AudioInputStream ais = null;
        SourceDataLine line = null;
        try {
            ais = decode(new ByteArrayInputStream(audio));

            // 统一转换为 16bit PCM_SIGNED little-endian，便于 short 解析与播放
            AudioFormat base = ais.getFormat();
            float sampleRate = base.getSampleRate() > 0 ? base.getSampleRate() : 44100f;
            int channels = base.getChannels() > 0 ? base.getChannels() : 1;

            AudioFormat pcm = new AudioFormat(
                    AudioFormat.Encoding.PCM_SIGNED,
                    sampleRate,
                    16,
                    channels,
                    channels * 2,
                    sampleRate,
                    false // little-endian
            );
            if (!ais.getFormat().matches(pcm)) {
                AudioInputStream converted = AudioSystem.getAudioInputStream(pcm, ais);
                ais = converted;
            }

            DataLine.Info info = new DataLine.Info(SourceDataLine.class, pcm);
            line = (SourceDataLine) AudioSystem.getLine(info);
            line.open(pcm);
            line.start();

            // 绑定口型同步
            lipSync.start();
            if (onStart != null) onStart.run();

            byte[] buf = new byte[1024];
            short[] pcmBuf = new short[FRAME_SAMPLES];
            int pcmIdx = 0;
            int read;
            while ((read = ais.read(buf, 0, buf.length)) != -1) {
                // 累积单声道样本，每 FRAME_SAMPLES 调一次 feedPcm
                for (int i = 0; i + 1 < read; i += 2) {
                    short s = (short) ((buf[i] & 0xff) | (buf[i + 1] << 8));
                    pcmBuf[pcmIdx++] = s;
                    if (pcmIdx == FRAME_SAMPLES) {
                        lipSync.feedPcm(pcmBuf);
                        pcmIdx = 0;
                    }
                }
                // 同时把 PCM 写入声卡播放
                line.write(buf, 0, read);
            }
            // 尾部不足一帧的样本也喂一次
            if (pcmIdx > 0) {
                short[] tail = new short[pcmIdx];
                System.arraycopy(pcmBuf, 0, tail, 0, pcmIdx);
                lipSync.feedPcm(tail);
            }
            line.drain();

        } catch (Exception e) {
            e.printStackTrace();
        } finally {
            if (line != null) {
                try { line.drain(); } catch (Exception ignored) {}
                try { line.stop(); } catch (Exception ignored) {}
                try { line.close(); } catch (Exception ignored) {}
            }
            try { if (ais != null) ais.close(); } catch (IOException ignored) {}

            // 归零并停止
            lipSync.stop();
            if (onEnd != null) onEnd.run();
        }
    }

    /**
     * 解码音频字节为 AudioInputStream。
     * mp3 由 mp3spi 的 SPI 自动处理，wav 由 JDK 标准支持。
     */
    private AudioInputStream decode(java.io.InputStream in) throws Exception {
        AudioInputStream ais = AudioSystem.getAudioInputStream(in);
        // 若 mp3spi 未自动注册（极少数环境），可取消下一行注释手动触发 SPI：
        // Class.forName("javazoom.spi.mpeg.sampled.file.MpegAudioFileReader");
        return ais;
    }
}
