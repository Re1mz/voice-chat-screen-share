package io.github.re1mz.screenshare.client.audio;

/** An audio capture step failed. Usually means the device changed or access was denied. */
public class AudioException extends Exception {

	public AudioException(String message) {
		super(message);
	}
}
