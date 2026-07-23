package io.github.re1mz.screenshare;

import de.maxhenkel.voicechat.api.Group;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import io.github.re1mz.screenshare.net.RelayPolicy;
import java.util.UUID;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * The relay's rules, answered using Simple Voice Chat and the server config.
 *
 * <p>The voice chat API arrives only once its own server has started, which may be after ours,
 * so it is reached through a supplier rather than captured at construction. Before it exists,
 * group checks fail closed: refusing to show a group broadcast for a moment is a nuisance,
 * showing it to the wrong person is not.
 */
public class VoicechatRelayPolicy implements RelayPolicy {

	private final Supplier<@Nullable VoicechatServerApi> voicechat;
	private volatile ServerConfig config;

	public VoicechatRelayPolicy(Supplier<@Nullable VoicechatServerApi> voicechat, ServerConfig config) {
		this.voicechat = voicechat;
		this.config = config;
	}

	public void updateConfig(ServerConfig config) {
		this.config = config;
	}

	@Override
	public boolean isSameGroup(UUID a, UUID b) {
		VoicechatServerApi api = voicechat.get();
		if (api == null) {
			return false;
		}

		UUID groupA = groupOf(api, a);
		return groupA != null && groupA.equals(groupOf(api, b));
	}

	@Override
	public boolean mayBroadcast(UUID player, boolean groupOnly) {
		if (!config.enabled()) {
			return false;
		}
		if (config.groupBroadcastsOnly() && !groupOnly) {
			return false;
		}
		// A group broadcast with no group would silently reach nobody, which reads as the mod
		// being broken. Refusing says what actually needs fixing.
		return !groupOnly || groupOf(player) != null;
	}

	@Override
	public int maxSubscriptionsPerViewer() {
		return config.maxSubscriptionsPerViewer();
	}

	@Override
	public int maxBroadcastHeight() {
		return config.maxHeight();
	}

	@Nullable
	private UUID groupOf(UUID player) {
		VoicechatServerApi api = voicechat.get();
		return api == null ? null : groupOf(api, player);
	}

	@Nullable
	private static UUID groupOf(VoicechatServerApi api, UUID player) {
		VoicechatConnection connection = api.getConnectionOf(player);
		if (connection == null || !connection.isInGroup()) {
			return null;
		}
		Group group = connection.getGroup();
		return group == null ? null : group.getId();
	}
}
