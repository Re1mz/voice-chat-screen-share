package io.github.re1mz.screenshare.client.audio;

import de.maxhenkel.voicechat.api.VoicechatClientApi;
import de.maxhenkel.voicechat.api.opus.OpusDecoder;
import io.github.re1mz.screenshare.ScreenSharePlugin;
import io.github.re1mz.screenshare.VoiceChatScreenShare;
import io.github.re1mz.screenshare.client.RemoteBroadcasts;
import io.github.re1mz.screenshare.client.net.ClientRelay;
import io.github.re1mz.screenshare.net.StreamPacket;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

/**
 * Plays the audio of broadcasts the player is watching.
 *
 * <p>One player per watched stream, each on its own sound line; the operating system mixes them,
 * so no mixing is done here. Decoded frames go through a short queue before the sound card, a
 * jitter buffer that trades a sliver of delay for playback that does not crackle when the
 * network stutters.
 */
public final class AudioPlayback {

	private static final Map<UUID, StreamAudio> players = new ConcurrentHashMap<>();

	private AudioPlayback() {
	}

	public static void register() {
		ClientRelay.addListener(new ClientRelay.Listener() {
			@Override
			public void onAudio(StreamPacket.Audio audio) {
				play(audio);
			}

			@Override
			public void onBroadcastsChanged() {
				// Stop audio for anything no longer being watched.
				for (UUID streamer : Map.copyOf(players).keySet()) {
					if (!RemoteBroadcasts.isWatching(streamer)) {
						stop(streamer);
					}
				}
			}
		});
	}

	private static void play(StreamPacket.Audio audio) {
		UUID streamer = audio.streamer();
		if (streamer == null || !RemoteBroadcasts.isWatching(streamer)) {
			return;
		}
		StreamAudio player = players.computeIfAbsent(streamer, s -> StreamAudio.open());
		if (player != null) {
			player.submit(audio.opus());
		}
	}

	public static void stop(UUID streamer) {
		StreamAudio player = players.remove(streamer);
		if (player != null) {
			player.close();
		}
	}

	public static void clear() {
		for (UUID streamer : Map.copyOf(players).keySet()) {
			stop(streamer);
		}
	}

	/** One stream's decoder, sound line, and the thread that drains frames into it. */
	private static final class StreamAudio {
		private static final int QUEUE = 8;

		private final OpusDecoder decoder;
		private final SourceDataLine line;
		private final BlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(QUEUE);
		private final Thread thread;
		private volatile boolean open = true;

		private StreamAudio(OpusDecoder decoder, SourceDataLine line) {
			this.decoder = decoder;
			this.line = line;
			this.thread = Thread.ofPlatform().name("screenshare-audio-play").daemon(true).start(this::drain);
		}

		static StreamAudio open() {
			VoicechatClientApi api = ScreenSharePlugin.clientApi();
			if (api == null) {
				return null;
			}
			try {
				AudioFormat format = new AudioFormat(48_000f, 16, 1, true, false);
				SourceDataLine line = AudioSystem.getSourceDataLine(format);
				line.open(format, 48_000 * 2 / 5); // ~200 ms of buffer
				line.start();
				return new StreamAudio(api.createDecoder(), line);
			} catch (Exception e) {
				VoiceChatScreenShare.LOGGER.warn("Cannot open audio playback: {}", e.getMessage());
				return null;
			}
		}

		void submit(byte[] opus) {
			short[] pcm = decoder.decode(opus);
			byte[] bytes = new byte[pcm.length * 2];
			for (int i = 0; i < pcm.length; i++) {
				bytes[i * 2] = (byte) (pcm[i] & 0xFF);
				bytes[i * 2 + 1] = (byte) (pcm[i] >> 8);
			}
			// Drop rather than block the network thread if playback is falling behind.
			queue.offer(bytes);
		}

		private void drain() {
			try {
				while (open) {
					byte[] frame = queue.take();
					line.write(frame, 0, frame.length);
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}

		void close() {
			open = false;
			thread.interrupt();
			line.stop();
			line.close();
			decoder.close();
		}
	}
}
