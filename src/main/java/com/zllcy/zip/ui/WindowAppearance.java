package com.zllcy.zip.ui;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import javafx.stage.Stage;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 让 Windows 原生标题栏跟随应用的浅色 / 深色主题。
 * 通过 DWM 的标题栏、文字和边框颜色属性着色；旧版系统不支持时静默保留默认外观。
 */
public final class WindowAppearance {

    private static final String APP_NAME = "ZLLCY ZIP";
    private static final int DWMWA_USE_IMMERSIVE_DARK_MODE = 20;
    private static final int DWMWA_USE_IMMERSIVE_DARK_MODE_OLD = 19;
    private static final int DWMWA_BORDER_COLOR = 34;
    private static final int DWMWA_CAPTION_COLOR = 35;
    private static final int DWMWA_TEXT_COLOR = 36;

    private static final boolean WINDOWS = System.getProperty("os.name", "")
            .toLowerCase(Locale.ROOT).contains("win");

    private WindowAppearance() {
    }

    public static void apply(Stage stage, Theme theme) {
        if (!WINDOWS) {
            return;
        }
        try {
            Pointer window = findWindow(stage);
            if (window == null) {
                return;
            }
            // 颜色与 light.css / dark.css 中 -zz-surface、-zz-text、-zz-border 保持一致。
            boolean dark = theme == Theme.DARK;
            if (setInt(window, DWMWA_USE_IMMERSIVE_DARK_MODE, dark ? 1 : 0) != 0) {
                // Windows 10 早期版本使用属性 19。
                setInt(window, DWMWA_USE_IMMERSIVE_DARK_MODE_OLD, dark ? 1 : 0);
            }
            setColor(window, DWMWA_CAPTION_COLOR, dark ? 0x1e2127 : 0xffffff);
            setColor(window, DWMWA_TEXT_COLOR, dark ? 0xe6e9ef : 0x1f2328);
            setColor(window, DWMWA_BORDER_COLOR, dark ? 0x2c313a : 0xe6ebf3);
        } catch (Throwable error) {
            // 旧版 Windows 可能不支持这些 DWM 属性，保留系统默认标题栏即可。
            System.err.println("Cannot apply window appearance: " + error.getMessage());
        }
    }

    private static void setColor(Pointer window, int attribute, int rgb) {
        // DWM 的 COLORREF 是 0x00BBGGRR，而界面里习惯使用 0xRRGGBB。
        int colorRef = ((rgb & 0xFF) << 16) | (rgb & 0x00FF00) | ((rgb >> 16) & 0xFF);
        setInt(window, attribute, colorRef);
    }

    private static int setInt(Pointer window, int attribute, int value) {
        return DwmApi.INSTANCE.DwmSetWindowAttribute(window, attribute, new IntByReference(value), 4);
    }

    private static Pointer findWindow(Stage stage) {
        int processId = (int) ProcessHandle.current().pid();
        String expectedTitle = stage == null ? null : stage.getTitle();
        AtomicReference<Pointer> found = new AtomicReference<>();
        User32.INSTANCE.EnumWindows((window, data) -> {
            if (!User32.INSTANCE.IsWindowVisible(window)) {
                return true;
            }
            IntByReference windowProcessId = new IntByReference();
            User32.INSTANCE.GetWindowThreadProcessId(window, windowProcessId);
            if (windowProcessId.getValue() != processId) {
                return true;
            }
            String text = windowTitle(window);
            if (isMainWindowTitle(text, expectedTitle)) {
                found.set(window);
                return false;
            }
            return true;
        }, Pointer.NULL);
        return found.get();
    }

    private static String windowTitle(Pointer window) {
        Memory buffer = new Memory(512 * 2);
        int length = User32.INSTANCE.GetWindowTextW(window, buffer, 256);
        return length > 0 ? buffer.getWideString(0) : "";
    }

    private static boolean isMainWindowTitle(String title, String expectedTitle) {
        if (title == null || title.isEmpty()) {
            return false;
        }
        if (expectedTitle != null && !expectedTitle.isEmpty()) {
            return title.equals(expectedTitle);
        }
        return APP_NAME.equals(title);
    }

    private interface User32 extends StdCallLibrary {
        User32 INSTANCE = Native.load("user32", User32.class);

        boolean EnumWindows(EnumWindowsProc callback, Pointer data);

        int GetWindowThreadProcessId(Pointer window, IntByReference processId);

        boolean IsWindowVisible(Pointer window);

        int GetWindowTextW(Pointer window, Pointer buffer, int maxLength);
    }

    private interface DwmApi extends StdCallLibrary {
        DwmApi INSTANCE = Native.load("dwmapi", DwmApi.class);

        int DwmSetWindowAttribute(Pointer window, int attribute, IntByReference value, int size);
    }

    private interface EnumWindowsProc extends StdCallLibrary.StdCallCallback {
        boolean invoke(Pointer window, Pointer data);
    }
}
