package com.wehavephones.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.opengl.EGL14;
import android.os.SystemClock;
import android.util.Log;

import androidx.preference.PreferenceManager;

import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLContext;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.opengles.GL10;

public abstract class GPUInformation {
    private static final String TAG = "GPUInformation";

    /** How long a caller waits for the OpenGL probe before it goes on with an unknown GPU. */
    private static final long PROBE_TIMEOUT_MS = 5000;

    private static final long PROBE_RETRY_DELAY_MS = 30_000;
    private static final Object PROBE_LOCK = new Object();
    private static Probe activeProbe;
    private static long nextProbeAt;

    private static final class Probe {
        final CountDownLatch done = new CountDownLatch(1);
        final long deadline = SystemClock.elapsedRealtime() + PROBE_TIMEOUT_MS;
        final AtomicBoolean loggedTimeout = new AtomicBoolean();
    }

    private static String getProbeValue(Context context, String key) {
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        String cached = preferences.getString(key, "");
        if (!cached.isEmpty()) return cached;

        Probe probe;
        synchronized (PROBE_LOCK) {
            // A probe may have saved the answer since the first read.
            cached = preferences.getString(key, "");
            if (!cached.isEmpty()) return cached;
            if (activeProbe == null) {
                if (SystemClock.elapsedRealtime() < nextProbeAt) return "";
                Probe started = new Probe();
                activeProbe = started;
                Thread worker = new Thread(() -> runProbe(started, preferences), "WeHavePhonesGpuProbe");
                worker.setDaemon(true);
                worker.start();
            }
            probe = activeProbe;
        }

        // Callers share the original deadline. A stuck driver keeps its one worker,
        // and lookups after its deadline return immediately until it finishes.
        try {
            long remaining = Math.max(0, probe.deadline - SystemClock.elapsedRealtime());
            if (!probe.done.await(remaining, TimeUnit.MILLISECONDS) && probe.loggedTimeout.compareAndSet(false, true)) {
                Log.w(TAG, "GPU probe timed out");
            }
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return preferences.getString(key, "");
    }

    private static void runProbe(Probe probe, SharedPreferences preferences) {
        try {
            String[] strings = probeStrings();
            if (strings == null) return;
            preferences.edit()
                .putString("gpu_renderer", strings[0])
                .putString("gpu_vendor", strings[1])
                .putString("gpu_version", strings[2])
                .apply();
        }
        catch (Throwable e) {
            Log.w(TAG, "GPU probe failed: " + e);
        }
        finally {
            synchronized (PROBE_LOCK) {
                nextProbeAt = SystemClock.elapsedRealtime() + PROBE_RETRY_DELAY_MS;
                activeProbe = null;
                probe.done.countDown();
            }
        }
    }

    /** Renderer, vendor and version from a throwaway surfaceless ES 2 context. Null when none can be made. */
    private static String[] probeStrings() {
        int[] attribList = new int[] {
            EGL10.EGL_SURFACE_TYPE, EGL10.EGL_PBUFFER_BIT,
            EGL10.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL10.EGL_RED_SIZE, 8,
            EGL10.EGL_GREEN_SIZE, 8,
            EGL10.EGL_BLUE_SIZE, 8,
            EGL10.EGL_ALPHA_SIZE, 0,
            EGL10.EGL_NONE
        };
        EGLConfig[] configs = new EGLConfig[1];
        int[] configCounts = new int[1];

        EGL10 egl = (EGL10)EGLContext.getEGL();
        EGLDisplay eglDisplay = egl.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY);
        if (eglDisplay == EGL10.EGL_NO_DISPLAY) return null;

        int[] version = new int[2];
        if (!egl.eglInitialize(eglDisplay, version)) return null;
        if (!egl.eglChooseConfig(eglDisplay, attribList, configs, 1, configCounts) || configCounts[0] < 1) return null;

        attribList = new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL10.EGL_NONE};
        EGLContext eglContext = egl.eglCreateContext(eglDisplay, configs[0], EGL10.EGL_NO_CONTEXT, attribList);
        if (eglContext == null || eglContext == EGL10.EGL_NO_CONTEXT) return null;
        try {
            if (!egl.eglMakeCurrent(eglDisplay, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, eglContext)) return null;
            GL10 gl = (GL10)eglContext.getGL();
            return new String[] {
                Objects.toString(gl.glGetString(GL10.GL_RENDERER), ""),
                Objects.toString(gl.glGetString(GL10.GL_VENDOR), ""),
                Objects.toString(gl.glGetString(GL10.GL_VERSION), "")
            };
        }
        finally {
            egl.eglMakeCurrent(eglDisplay, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT);
            egl.eglDestroyContext(eglDisplay, eglContext);
        }
    }

    public static String getRenderer(Context context) {
        return getProbeValue(context, "gpu_renderer");
    }

    public static String getVendor(Context context) {
        return getProbeValue(context, "gpu_vendor");
    }

    public static String getVersion(Context context) {
        return getProbeValue(context, "gpu_version");
    }

    /** False only when the renderer is known and is not an Adreno (e.g. Mali, Xclipse). */
    public static boolean mayBeAdreno(Context context) {
        String renderer = getRenderer(context);
        return renderer == null || renderer.isEmpty() || renderer.toLowerCase(Locale.ENGLISH).contains("adreno");
    }

    public static boolean isAdreno6xx(Context context) {
        return getRenderer(context).toLowerCase(Locale.ENGLISH).matches(".*adreno[^6]+6[0-9]{2}.*");
    }
}
