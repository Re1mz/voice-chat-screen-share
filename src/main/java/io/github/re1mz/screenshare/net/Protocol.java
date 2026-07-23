package io.github.re1mz.screenshare.net;

/** Shared constants for the relay wire format. */
public final class Protocol {

	/** Bumped whenever the format changes shape. Mismatched peers are refused, not guessed at. */
	public static final int VERSION = 1;

	/** Default relay port, one above Simple Voice Chat's, and configurable by the operator. */
	public static final int DEFAULT_PORT = 24455;

	/**
	 * Hard ceiling on one packet.
	 *
	 * <p>Every length in an incoming packet is attacker-controlled: a hostile client can claim
	 * a frame is two gigabytes and watch the server allocate it. Sizes are checked against
	 * this before a single byte is reserved. The largest real frame measured was around
	 * 113 KB, so 4 MB is generous even for a full-screen keyframe at maximum quality.
	 */
	public static final int MAX_PACKET_BYTES = 4 * 1024 * 1024;

	/** Ceiling on tiles per frame, comfortably above a 1080p keyframe's 510. */
	public static final int MAX_TILES = 4096;

	private Protocol() {
	}
}
