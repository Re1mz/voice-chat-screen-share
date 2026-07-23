package io.github.re1mz.screenshare.client.capture;

import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Stand-in used where no capture backend exists yet, currently everything except Windows.
 *
 * <p>It deliberately does not throw on construction. Players on Linux and macOS must still
 * be able to watch other people's broadcasts; only sharing their own screen is unavailable,
 * and that is reported when they try rather than by breaking the mod at startup.
 */
public class UnsupportedScreenCapturer implements ScreenCapturer {

	private final String reason;

	public UnsupportedScreenCapturer(String reason) {
		this.reason = reason;
	}

	@Override
	public boolean isSupported() {
		return false;
	}

	@Override
	public List<CaptureSource> listSources() {
		return List.of();
	}

	@Override
	public void start(CaptureSource source) throws CaptureException {
		throw new CaptureException(reason);
	}

	@Nullable
	@Override
	public CapturedFrame grabFrame() {
		return null;
	}

	@Override
	public void stop() {
	}

	@Override
	public void close() {
	}
}
