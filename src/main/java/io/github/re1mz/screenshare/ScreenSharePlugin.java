package io.github.re1mz.screenshare;

import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatClientApi;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.ClientVoicechatInitializationEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.JoinGroupEvent;
import de.maxhenkel.voicechat.api.events.LeaveGroupEvent;
import de.maxhenkel.voicechat.api.events.RemoveGroupEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Simple Voice Chat plugin entrypoint, registered via the "voicechat" entrypoint in
 * fabric.mod.json.
 *
 * <p>Voice chat is not used to carry video. It is the source of truth for who is grouped
 * with whom, so a broadcast can follow the group the streamer is already talking in.
 */
public class ScreenSharePlugin implements VoicechatPlugin {

	/**
	 * Handed over when the voice chat server starts, which can be after ours. Volatile because
	 * the relay's connection threads read it while the server thread writes it.
	 */
	@Nullable
	private static volatile VoicechatServerApi serverApi;

	/** The voice chat server, or null if it has not started yet. */
	@Nullable
	public static VoicechatServerApi serverApi() {
		return serverApi;
	}

	/** The client-side voice chat, used to borrow its Opus codec for desktop audio. */
	@Nullable
	private static volatile VoicechatClientApi clientApi;

	@Nullable
	public static VoicechatClientApi clientApi() {
		return clientApi;
	}

	@Override
	public String getPluginId() {
		return VoiceChatScreenShare.MOD_ID;
	}

	@Override
	public void initialize(VoicechatApi api) {
		VoiceChatScreenShare.LOGGER.info("Simple Voice Chat API detected, screen sharing available");
	}

	@Override
	public void registerEvents(EventRegistration registration) {
		registration.registerEvent(VoicechatServerStartedEvent.class, this::onServerStarted);

		// Any group change can move who may see a group broadcast, so all three re-sync the
		// relay. Leaving a group is the one that matters most — the viewer and streamer both
		// need to stop seeing each other — but joining and group removal shift visibility too.
		registration.registerEvent(JoinGroupEvent.class, event -> ScreenShareServer.onGroupChanged());
		registration.registerEvent(LeaveGroupEvent.class, event -> ScreenShareServer.onGroupChanged());
		registration.registerEvent(RemoveGroupEvent.class, event -> ScreenShareServer.onGroupChanged());

		// Fires on the client, handing us the client voice chat whose Opus codec we reuse for
		// desktop audio rather than shipping our own.
		registration.registerEvent(ClientVoicechatInitializationEvent.class,
				event -> clientApi = event.getVoicechat());
	}

	private void onServerStarted(VoicechatServerStartedEvent event) {
		serverApi = event.getVoicechat();
		VoiceChatScreenShare.LOGGER.info("Voice chat server started, broadcasts can follow voice groups");
	}
}
