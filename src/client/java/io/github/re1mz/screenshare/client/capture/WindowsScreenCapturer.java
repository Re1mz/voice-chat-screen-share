package io.github.re1mz.screenshare.client.capture;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinGDI;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.ptr.PointerByReference;
import io.github.re1mz.screenshare.VoiceChatScreenShare;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Windows screen capture built on GDI: copy the monitor into an off-screen bitmap we own,
 * then read the pixels straight out of it.
 *
 * <p>The bitmap is a DIB section, which means Windows hands us a pointer to its pixel memory.
 * Blitting writes directly into that memory, so grabbing a frame is one system call plus one
 * bulk read — no intermediate copy per frame.
 *
 * <p>GDI rather than the Desktop Duplication API: duplication is faster and catches damage
 * regions for free, but reaching it from Java means hand-rolling a pile of COM and DXGI
 * plumbing that JNA does not ship. GDI is a few milliseconds slower per frame and entirely
 * boring, which at 30 fps is the better trade.
 */
public class WindowsScreenCapturer implements ScreenCapturer {

	/** Plain copy, no raster op. */
	private static final int SRCCOPY = 0x00CC0020;
	private static final int MONITORINFOF_PRIMARY = 0x1;

	@Nullable
	private WinDef.HDC screenDc;
	@Nullable
	private WinDef.HDC memoryDc;
	@Nullable
	private WinDef.HBITMAP bitmap;
	@Nullable
	private WinNT.HANDLE previousBitmap;
	/** Windows-owned pixel memory of the DIB section. */
	@Nullable
	private Pointer pixels;

	private int captureX;
	private int captureY;
	private int width;
	private int height;
	private int[] buffer = new int[0];

	@Override
	public boolean isSupported() {
		return true;
	}

	@Override
	public List<CaptureSource> listSources() {
		List<CaptureSource> sources = new ArrayList<>();
		WinUser.MONITORENUMPROC callback = (monitor, hdc, rect, data) -> {
			WinUser.MONITORINFOEX info = new WinUser.MONITORINFOEX();
			info.cbSize = info.size();
			if (!User32.INSTANCE.GetMonitorInfo(monitor, info).booleanValue()) {
				// Monitor vanished mid-enumeration. Skip it; the list is a snapshot anyway.
				return 1;
			}

			int monitorWidth = info.rcMonitor.right - info.rcMonitor.left;
			int monitorHeight = info.rcMonitor.bottom - info.rcMonitor.top;
			boolean primary = (info.dwFlags & MONITORINFOF_PRIMARY) != 0;

			String title = "Screen %d (%d×%d)".formatted(sources.size() + 1, monitorWidth, monitorHeight);
			if (primary) {
				title += " — main";
			}

			// The screen position is packed into the handle: monitor handles are not stable
			// across unplug and replug, but coordinates are what capturing actually needs.
			long packed = packBounds(info.rcMonitor.left, info.rcMonitor.top);
			sources.add(new CaptureSource(CaptureSource.Kind.MONITOR, packed, title, monitorWidth, monitorHeight));
			return 1;
		};

		if (!User32.INSTANCE.EnumDisplayMonitors(null, null, callback, new WinDef.LPARAM(0)).booleanValue()) {
			VoiceChatScreenShare.LOGGER.warn("Could not enumerate monitors: {}", Native.getLastError());
			return List.of();
		}
		return sources;
	}

	@Override
	public void start(CaptureSource source) throws CaptureException {
		if (!source.isMonitor()) {
			throw new CaptureException("Only whole screens can be shared");
		}
		stop();

		captureX = unpackX(source.handle());
		captureY = unpackY(source.handle());
		width = source.width();
		height = source.height();
		if (width <= 0 || height <= 0) {
			throw new CaptureException("That screen reports an empty size (" + width + "×" + height + ")");
		}

		try {
			screenDc = User32.INSTANCE.GetDC(null);
			if (screenDc == null) {
				throw new CaptureException("Windows refused access to the screen");
			}

			memoryDc = GDI32.INSTANCE.CreateCompatibleDC(screenDc);
			if (memoryDc == null) {
				throw new CaptureException("Could not create an off-screen drawing surface");
			}

			WinGDI.BITMAPINFO info = new WinGDI.BITMAPINFO();
			info.bmiHeader.biSize = info.bmiHeader.size();
			info.bmiHeader.biWidth = width;
			// Negative height asks for a top-down bitmap, so row 0 is the top of the screen.
			// Windows defaults to bottom-up, which would hand us every frame upside down.
			info.bmiHeader.biHeight = -height;
			info.bmiHeader.biPlanes = 1;
			info.bmiHeader.biBitCount = 32;
			info.bmiHeader.biCompression = WinGDI.BI_RGB;

			PointerByReference pixelMemory = new PointerByReference();
			bitmap = GDI32.INSTANCE.CreateDIBSection(
					screenDc, info, WinGDI.DIB_RGB_COLORS, pixelMemory, null, 0);
			if (bitmap == null) {
				throw new CaptureException("Could not allocate a " + width + "×" + height + " capture buffer");
			}
			pixels = pixelMemory.getValue();

			previousBitmap = GDI32.INSTANCE.SelectObject(memoryDc, bitmap);
			buffer = new int[width * height];
		} catch (CaptureException e) {
			// Never leave half-built GDI objects behind; they leak system handles, and Windows
			// gives every process a hard cap on those.
			stop();
			throw e;
		}
	}

	@Nullable
	@Override
	public CapturedFrame grabFrame() throws CaptureException {
		WinDef.HDC memory = memoryDc;
		WinDef.HDC screen = screenDc;
		Pointer pixelMemory = pixels;
		if (memory == null || screen == null || pixelMemory == null) {
			return null;
		}

		if (!GDI32.INSTANCE.BitBlt(memory, 0, 0, width, height, screen, captureX, captureY, SRCCOPY)) {
			// Expected during a screen lock, a UAC prompt, or a fullscreen game taking the
			// display. Treat it as the broadcast stopping, not as a crash.
			throw new CaptureException("Windows blocked the screen copy, the screen may be locked or protected");
		}

		pixelMemory.read(0, buffer, 0, buffer.length);

		// GDI leaves the top byte of each pixel undefined. Force it opaque so downstream code
		// never has to guess whether alpha means anything here.
		for (int i = 0; i < buffer.length; i++) {
			buffer[i] |= 0xFF000000;
		}

		return new CapturedFrame(width, height, buffer);
	}

	@Override
	public void stop() {
		if (memoryDc != null && previousBitmap != null) {
			GDI32.INSTANCE.SelectObject(memoryDc, previousBitmap);
		}
		previousBitmap = null;

		if (bitmap != null) {
			GDI32.INSTANCE.DeleteObject(bitmap);
			bitmap = null;
		}
		if (memoryDc != null) {
			GDI32.INSTANCE.DeleteDC(memoryDc);
			memoryDc = null;
		}
		if (screenDc != null) {
			User32.INSTANCE.ReleaseDC(null, screenDc);
			screenDc = null;
		}

		pixels = null;
		buffer = new int[0];
		width = 0;
		height = 0;
	}

	@Override
	public void close() {
		stop();
	}

	private static long packBounds(int x, int y) {
		return ((long) x << 32) | (y & 0xFFFFFFFFL);
	}

	private static int unpackX(long packed) {
		return (int) (packed >> 32);
	}

	private static int unpackY(long packed) {
		return (int) packed;
	}
}
