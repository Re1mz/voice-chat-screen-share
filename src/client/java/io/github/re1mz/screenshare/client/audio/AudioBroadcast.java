package io.github.re1mz.screenshare.client.audio;

import de.maxhenkel.voicechat.api.VoicechatClientApi;
import de.maxhenkel.voicechat.api.opus.OpusEncoder;
import de.maxhenkel.voicechat.api.opus.OpusEncoderMode;
import io.github.re1mz.screenshare.ScreenSharePlugin;
import io.github.re1mz.screenshare.VoiceChatScreenShare;
import io.github.re1mz.screenshare.client.net.ClientRelay;
import io.github.re1mz.screenshare.client.net.RelayClient;
import io.github.re1mz.screenshare.net.StreamPacket;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Captures the desktop audio, compresses it with Simple Voice Chat's Opus codec, and sends it
 * over the relay in step with the broadcast.
 *
 * <p>Runs on its own thread on a steady 20 ms cadence, independent of the video frame rate:
 * audio has to arrive evenly or it crackles, while video can be as jerky as the desktop is.
 *
 * <p>The codec is borrowed from voice chat rather than shipped: Opus wants 48 kHz mono, so the
 * captured stereo is downmixed and, if the device runs at another rate, resampled to 48 kHz.
 */
public final class AudioBroadcast {

	/** Opus frame: 20 ms of 48 kHz mono. */
	private static final int SAMPLE_RATE = 48_000;
	private static final int FRAME_SAMPLES = 960;

	private static final AtomicBoolean running = new AtomicBoolean();
	private static Thread worker;

	private AudioBroadcast() {
	}

	public static void start() {
		VoicechatClientApi api = ScreenSharePlugin.clientApi();
		if (api == null) {
			VoiceChatScreenShare.LOGGER.info("Voice chat client not ready; broadcasting without audio");
			return;
		}
		if (!running.compareAndSet(false, true)) {
			return;
		}
		worker = Thread.ofPlatform().name("screenshare-audio").daemon(true).start(() -> run(api));
	}

	public static void stop() {
		if (!running.compareAndSet(true, false)) {
			return;
		}
		Thread active = worker;
		worker = null;
		if (active != null) {
			active.interrupt();
		}
	}

	private static void run(VoicechatClientApi api) {
		AudioCapturer capturer = AudioCapture.create();
		if (capturer == null || !capturer.isSupported()) {
			running.set(false);
			return;
		}

		OpusEncoder encoder = api.createEncoder(OpusEncoderMode.AUDIO);
		try {
			capturer.start();
			int deviceRate = capturer.sampleRate();
			int channels = capturer.channels();

			short[] frame = new short[FRAME_SAMPLES];
			int filled = 0;
			double resamplePos = 0;
			int sequence = 0;
			double step = deviceRate / (double) SAMPLE_RATE;

			VoiceChatScreenShare.LOGGER.info("Sharing audio at {} Hz, {} channels", deviceRate, channels);

			while (running.get() && !Thread.currentThread().isInterrupted()) {
				float[] captured = capturer.read();
				if (captured == null) {
					Thread.sleep(5);
					continue;
				}

				int frames = captured.length / channels;
				// Walk the captured samples at the ratio between the device rate and 48 kHz,
				// downmixing to mono as we go, which resamples and mixes in one pass.
				while (resamplePos < frames) {
					int index = (int) resamplePos;
					float mono = channels >= 2
							? (captured[index * channels] + captured[index * channels + 1]) * 0.5f
							: captured[index * channels];
					frame[filled++] = (short) Math.max(-32768, Math.min(32767, Math.round(mono * 32767f)));

					if (filled == FRAME_SAMPLES) {
						sendFrame(encoder, frame, sequence++);
						filled = 0;
					}
					resamplePos += step;
				}
				resamplePos -= frames;
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (Exception e) {
			VoiceChatScreenShare.LOGGER.warn("Audio sharing stopped: {}", e.getMessage());
		} finally {
			capturer.close();
			encoder.close();
			running.set(false);
		}
	}

	private static void sendFrame(OpusEncoder encoder, short[] frame, int sequence) {
		byte[] opus = encoder.encode(frame);
		RelayClient relay = ClientRelay.client();
		if (relay != null) {
			relay.sendAudio(new StreamPacket.Audio(null, sequence, opus));
		}
	}
}
