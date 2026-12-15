package com.timeron.appupdater;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Ciemny lub jasny pasek tytułu okna na Windows 10/11.
 * <p>
 * Pasek tytułu rysuje system, a nie JavaFX, więc CSS go nie zmieni. Wywołujemy
 * {@code DwmSetWindowAttribute(DWMWA_USE_IMMERSIVE_DARK_MODE)} przez Foreign Function API
 * (Java 22+). Okno znajdujemy po tytule, sprawdzając, czy należy do naszego procesu.
 * Na innych systemach lub przy błędzie nic się nie dzieje.
 * <p>
 * Windows 10 nie przerysowuje paska od razu po zmianie atrybutu (nowy kolor pojawiał się dopiero
 * po przełączeniu okien), więc tam dodatkowo przełączamy stan aktywności ramki ({@code WM_NCACTIVATE}).
 */
final class WindowsTitleBar {

    private static final int DWMWA_USE_IMMERSIVE_DARK_MODE = 20;
    /** Starsze wersje Windows 10 (przed 20H1) używały wartości 19. */
    private static final int DWMWA_USE_IMMERSIVE_DARK_MODE_OLD = 19;

    /** SWP_NOSIZE | SWP_NOMOVE | SWP_NOZORDER | SWP_NOACTIVATE | SWP_FRAMECHANGED - tylko przerysowanie ramki. */
    private static final int SWP_REFRESH_FRAME = 0x0001 | 0x0002 | 0x0004 | 0x0010 | 0x0020;
    private static final int WM_NCACTIVATE = 0x0086;
    /** Windows 11 przerysowuje pasek sam; Java 23 zgłasza go jako "Windows 11". */
    private static final boolean WINDOWS_10 = "Windows 10".equals(System.getProperty("os.name"));

    private static final MethodHandle FIND_WINDOW_EX;
    private static final MethodHandle GET_WINDOW_THREAD_PROCESS_ID;
    private static final MethodHandle DWM_SET_WINDOW_ATTRIBUTE;
    private static final MethodHandle SET_WINDOW_POS;
    private static final MethodHandle SEND_MESSAGE;
    private static final MethodHandle GET_FOREGROUND_WINDOW;

    static {
        MethodHandle findWindowEx = null;
        MethodHandle getWindowThreadProcessId = null;
        MethodHandle dwmSetWindowAttribute = null;
        MethodHandle setWindowPos = null;
        MethodHandle sendMessage = null;
        MethodHandle getForegroundWindow = null;
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")) {
            try {
                Linker linker = Linker.nativeLinker();
                SymbolLookup user32 = SymbolLookup.libraryLookup("user32", Arena.global());
                SymbolLookup dwmapi = SymbolLookup.libraryLookup("dwmapi", Arena.global());
                findWindowEx = linker.downcallHandle(user32.find("FindWindowExW").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.ADDRESS,
                                ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
                getWindowThreadProcessId = linker.downcallHandle(user32.find("GetWindowThreadProcessId").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
                dwmSetWindowAttribute = linker.downcallHandle(dwmapi.find("DwmSetWindowAttribute").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_INT,
                                ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
                setWindowPos = linker.downcallHandle(user32.find("SetWindowPos").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_INT,
                                ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
                                ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
                sendMessage = linker.downcallHandle(user32.find("SendMessageW").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_LONG,
                                ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG));
                getForegroundWindow = linker.downcallHandle(user32.find("GetForegroundWindow").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.ADDRESS));
            } catch (Throwable e) {
                findWindowEx = null;
            }
        }
        FIND_WINDOW_EX = findWindowEx;
        GET_WINDOW_THREAD_PROCESS_ID = getWindowThreadProcessId;
        DWM_SET_WINDOW_ATTRIBUTE = dwmSetWindowAttribute;
        SET_WINDOW_POS = setWindowPos;
        SEND_MESSAGE = sendMessage;
        GET_FOREGROUND_WINDOW = getForegroundWindow;
    }

    private WindowsTitleBar() {
    }

    /** Ustawia kolor paska tytułu wszystkich okien naszego procesu o podanym tytule. */
    static void apply(String title, boolean dark) {
        if (FIND_WINDOW_EX == null || title == null || title.isEmpty()) {
            return;
        }
        long pid = ProcessHandle.current().pid();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment windowTitle = arena.allocateFrom(title, StandardCharsets.UTF_16LE);
            MemorySegment ownerPid = arena.allocate(ValueLayout.JAVA_INT);
            MemorySegment value = arena.allocateFrom(ValueLayout.JAVA_INT, dark ? 1 : 0);
            MemorySegment hwnd = MemorySegment.NULL;
            for (int i = 0; i < 100; i++) {
                hwnd = (MemorySegment) FIND_WINDOW_EX.invokeExact(
                        MemorySegment.NULL, hwnd, MemorySegment.NULL, windowTitle);
                if (hwnd.address() == 0) {
                    break;
                }
                int threadId = (int) GET_WINDOW_THREAD_PROCESS_ID.invokeExact(hwnd, ownerPid);
                if (threadId != 0 && ownerPid.get(ValueLayout.JAVA_INT, 0) == pid) {
                    int result = (int) DWM_SET_WINDOW_ATTRIBUTE.invokeExact(
                            hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, value, 4);
                    if (result != 0) {
                        int ignored = (int) DWM_SET_WINDOW_ATTRIBUTE.invokeExact(
                                hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE_OLD, value, 4);
                    }
                    // bez tego nowy kolor pojawia się dopiero po ponownej aktywacji okna
                    int ignored = (int) SET_WINDOW_POS.invokeExact(
                            hwnd, MemorySegment.NULL, 0, 0, 0, 0, SWP_REFRESH_FRAME);
                    if (WINDOWS_10) {
                        repaintCaption(hwnd);
                    }
                }
            }
        } catch (Throwable ignored) {
            // kosmetyka - brak ciemnego paska tytułu nie jest błędem
        }
    }

    /**
     * Wymusza przerysowanie paska tytułu na Windows 10: ramka na chwilę dostaje przeciwny stan
     * aktywności i wraca do właściwego (aktywne okno - aktywna ramka, pozostałe - nieaktywna).
     */
    private static void repaintCaption(MemorySegment hwnd) throws Throwable {
        MemorySegment foreground = (MemorySegment) GET_FOREGROUND_WINDOW.invokeExact();
        long active = foreground.address() == hwnd.address() ? 1 : 0;
        long ignored = (long) SEND_MESSAGE.invokeExact(hwnd, WM_NCACTIVATE, 1 - active, 0L);
        ignored = (long) SEND_MESSAGE.invokeExact(hwnd, WM_NCACTIVATE, active, 0L);
    }
}
